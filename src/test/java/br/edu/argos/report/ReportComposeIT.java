package br.edu.argos.report;

import static br.edu.argos.report.ReportComposeWorker.ENV;
import static br.edu.argos.report.ReportComposeWorker.WAIT;
import static br.edu.argos.report.ReportComposeWorker.await;
import static br.edu.argos.report.ReportComposeWorker.credentials;
import static br.edu.argos.report.ReportComposeWorker.rabbitPort;
import static br.edu.argos.report.ReportComposeWorker.s3Settings;
import static br.edu.argos.report.ReportComposeWorker.setting;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.edu.argos.report.backend.ReportApiConfiguration;
import br.edu.argos.report.backend.ReportDataClient;
import br.edu.argos.report.backend.ReportReservationClient;
import br.edu.argos.report.messaging.RabbitStatusPublisher;
import br.edu.argos.report.messaging.ReportProcessor.StoredReport;
import br.edu.argos.report.messaging.ReportRabbitTransport;
import br.edu.argos.report.messaging.ReportRequest;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

/** Executado explicitamente com o Compose isolado, fora da seleção padrão do Surefire. */
class ReportComposeIT {
  private static final String INPUT = ReportRabbitTransport.REQUEST_QUEUE;
  private static final String OUTPUT = RabbitStatusPublisher.ROUTING_KEY;
  private static final JsonMapper JSON =
      JsonMapper.builder()
          .addModule(new JavaTimeModule())
          .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
          .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
          .build();

  @Test
  void validatesCa03AndMq013AgainstIntegratedCompose() throws Exception {
    String project = setting("T48_POSTGRES_CONTAINER");
    assertTrue(project.startsWith("argos-t48-integrated-") && project.endsWith("-postgres-1"));
    Path root =
        Files.createTempDirectory(Files.createDirectories(Path.of("target/compose-t48")), "run-");
    var settings = s3Settings();
    var apiSettings =
        new ReportApiConfiguration(
            URI.create(setting("T48_BACKEND")), Duration.ofSeconds(4), Duration.ofSeconds(15));
    try (var observe =
            settings.createClient(credentials("MINIO_ROOT_USER", "MINIO_ROOT_PASSWORD"));
        var evidence =
            settings.createClient(
                credentials("MINIO_EVIDENCIAS_ACCESS_KEY", "MINIO_EVIDENCIAS_SECRET_KEY"));
        var api = new ReportReservationClient(apiSettings, ENV);
        var mq = rabbit("RABBITMQ_DEFAULT_USER", "RABBITMQ_DEFAULT_PASS").newConnection();
        var senderMq = rabbit("RABBITMQ_API_USER", "RABBITMQ_API_PASSWORD").newConnection();
        var observer = mq.createChannel();
        var sender = senderMq.createChannel()) {
      sender.confirmSelect();
      assertEquals(0, observer.consumerCount(INPUT));
      assertEmpty(observer);
      var requests = seed(evidence, 31, false);
      race(root, requests.getFirst(), api, observe, observer, sender);
      scale(root, requests.subList(1, requests.size()), api, observe, observer, sender);
    }
    System.out.println("Evidências T48 Compose: " + root);
  }

  @Test
  void validatesPackagedStartupAndRpt009() throws Exception {
    assertEquals("argos-t48-integrated-startup-postgres-1", setting("T48_POSTGRES_CONTAINER"));
    System.setProperty("javax.net.ssl.trustStore", setting("T48_TRUSTSTORE"));
    System.setProperty("javax.net.ssl.trustStorePassword", "changeit");
    Path root =
        Files.createTempDirectory(
            Files.createDirectories(Path.of("target/compose-t48")), "startup-");
    var settings = s3Settings();
    var apiSettings =
        new ReportApiConfiguration(
            URI.create(setting("T48_BACKEND")), Duration.ofSeconds(4), Duration.ofSeconds(15));
    try (var s3 = settings.createClient(credentials("MINIO_ROOT_USER", "MINIO_ROOT_PASSWORD"));
        var evidence =
            settings.createClient(
                credentials("MINIO_EVIDENCIAS_ACCESS_KEY", "MINIO_EVIDENCIAS_SECRET_KEY"));
        var api = new ReportReservationClient(apiSettings, ENV);
        var data = new ReportDataClient(apiSettings, setting("ARGOS_REPORT_DATA_API_KEY"));
        var mq = rabbit("RABBITMQ_DEFAULT_USER", "RABBITMQ_DEFAULT_PASS").newConnection();
        var senderMq = rabbit("RABBITMQ_API_USER", "RABBITMQ_API_PASSWORD").newConnection();
        var observer = mq.createChannel();
        var sender = senderMq.createChannel()) {
      sender.confirmSelect();
      assertEmpty(observer);
      var initial = seed(evidence, 1, true).getFirst();
      UUID session = initial.sessionId();
      var original = data.sessionReport(session);
      assertNull(original.session().endedAt());
      assertFalse(original.participants().isEmpty());

      composeReport("start");
      waitConsumers(observer, 1, WAIT);
      verifyPrefetch(1);
      send(sender, initial);
      validateGeneration(initial, api, s3, observer, root);

      composeReport("stop");
      waitConsumers(observer, 0);
      var backlog = List.of(addRequest(initial, false), addRequest(initial, true));
      for (var request : backlog) {
        send(sender, request);
      }
      assertEquals(backlog.size(), observer.queueDeclarePassive(INPUT).getMessageCount());
      assertNull(observer.basicGet(OUTPUT, true));
      for (var request : backlog) {
        assertEquals("not_started", api.inspect(request.reportId()).state());
      }

      UUID event = appendActiveSessionEvent(session);
      var during = data.sessionReport(session);
      assertNull(during.session().endedAt());
      assertTrue(during.alerts().stream().anyMatch(alert -> alert.eventId().equals(event)));
      assertEquals("em_andamento", sessionState(session));
      assertEquals(0, observer.consumerCount(INPUT));
      assertEquals(backlog.size(), observer.queueDeclarePassive(INPUT).getMessageCount());
      assertNull(observer.basicGet(OUTPUT, true));

      composeReport("start");
      waitConsumers(observer, 1, WAIT);
      verifyPrefetch(1);
      for (var request : backlog) {
        validateGeneration(request, api, s3, observer, root);
      }
      composeReport("stop");
      waitConsumers(observer, 0);
      assertEmpty(observer);
      assertEquals("em_andamento", sessionState(session));
      Files.writeString(
          root.resolve("rpt009.txt"),
          "session_id="
              + session
              + "\nstartup_ready=1\n"
              + "consumers_during_stop=0\nqueued_during_stop=2\n"
              + "session_during_stop=em_andamento\nt51_new_fixture_event="
              + event
              + "\n"
              + "consumers_after_restart=1\nprefetch=1\nmanual_ack=true\n"
              + "backlog_ready=2\nqueue_after_restart=0\nfailed=0\n");
    }
    System.out.println("Evidências de inicialização e RPT-009: " + root);
  }

  private static void validateGeneration(
      ReportRequest request, ReportReservationClient api, S3Client s3, Channel observer, Path root)
      throws Exception {
    status(receive(observer, OUTPUT, true), "processing", request.reportId());
    validateReady(receive(observer, OUTPUT, true), request, api, s3, root);
  }

  private static ReportRequest addRequest(ReportRequest initial, boolean general) throws Exception {
    UUID id = UUID.randomUUID();
    UUID session = initial.sessionId();
    UUID participant =
        general
            ? null
            : UUID.fromString(
                database("SELECT id FROM participacoes WHERE sessao_id='" + session + "';"));
    database(
        """
        INSERT INTO relatorios (id,sessao_id,participacao_id,tipo_relatorio,solicitado_por_id,status_geracao,solicitado_em)
        VALUES ('%s','%s',%s,'%s','%s','pendente',now());
        """
            .formatted(
                id,
                session,
                general ? "NULL" : "'" + participant + "'",
                general ? "geral" : "individual",
                initial.requestedBy()));
    return new ReportRequest(
        id,
        session,
        participant,
        general ? "general" : "individual",
        initial.requestedBy(),
        Instant.now());
  }

  private static UUID appendActiveSessionEvent(UUID session) throws Exception {
    UUID event = UUID.randomUUID();
    database(
        """
        INSERT INTO eventos (id,conexao_id,numero_sequencia,origem,tipo_evento,classificacao,
          dados_evento,ocorrido_em,recebido_em,assinatura,divergencia_classificacao)
        SELECT '%s',c.id,2,'cliente','process_started','alerta','{"name":"t48-durante-parada.exe"}',
          now(),now(),repeat('a',64),false
        FROM conexoes c JOIN participacoes p ON c.participacao_id=p.id WHERE p.sessao_id='%s';
        """
            .formatted(event, session));
    return event;
  }

  private static String sessionState(UUID session) throws Exception {
    return database("SELECT status FROM sessoes_avaliacao WHERE id='" + session + "';");
  }

  private static void composeReport(String command) throws Exception {
    var control =
        new ProcessBuilder(
                "docker",
                "compose",
                "-p",
                "argos-t48-integrated-startup",
                "--env-file",
                ".env.t48",
                "-f",
                "compose.yaml",
                "-f",
                "startup.yaml",
                command,
                "report")
            .directory(Path.of(setting("T48_COMPOSE_DIRECTORY")).toFile())
            .inheritIO()
            .start();
    assertTrue(control.waitFor(30, TimeUnit.SECONDS));
    assertEquals(0, control.exitValue());
  }

  private static List<ReportRequest> seed(S3Client evidence, int count, boolean active)
      throws Exception {
    UUID teacher = UUID.randomUUID();
    UUID student = UUID.randomUUID();
    UUID preset = UUID.randomUUID();
    UUID computer = UUID.randomUUID();
    byte[] jpeg;
    try (var stream = Files.walk(Path.of("src/test/resources/fixtures/general/evidence"))) {
      jpeg =
          Files.readAllBytes(
              stream.filter(path -> path.toString().endsWith(".jpg")).findFirst().orElseThrow());
    }
    String digest = sha256(jpeg);
    StringBuilder sql =
        new StringBuilder(
            """
        BEGIN;
        INSERT INTO usuarios (id,identity_subject,matricula,nome_completo,criado_em) VALUES
        ('%1$s','%1$s','%3$s','Docente T48',now()), ('%2$s','%2$s','%4$s','Participante T48',now());
        INSERT INTO presets_blacklist (id,nome,autor_tipo,criado_em)
        VALUES ('%5$s','Preset T48','sistema',now());
        INSERT INTO computadores (id,identificador_hash,nome_host,criado_em)
        VALUES ('%6$s','%6$s','host-t48',now());
        """
                .formatted(
                    teacher,
                    student,
                    teacher.toString().substring(0, 20),
                    student.toString().substring(0, 20),
                    preset,
                    computer));
    var requests = new ArrayList<ReportRequest>();
    for (int index = 0; index < count; index++) {
      UUID session = UUID.randomUUID();
      UUID participant = UUID.randomUUID();
      UUID connection = UUID.randomUUID();
      UUID event = UUID.randomUUID();
      UUID image = UUID.randomUUID();
      UUID report = UUID.randomUUID();
      boolean general = index % 2 == 0;
      String key = "sessoes/" + session + "/" + participant + "/" + image + ".jpg";
      evidence.putObject(
          request ->
              request.bucket(setting("MINIO_EVIDENCE_BUCKET")).key(key).contentType("image/jpeg"),
          RequestBody.fromBytes(jpeg));
      sql.append(
          """
          INSERT INTO sessoes_avaliacao (id,professor_id,preset_id,titulo_avaliacao,turma,status,horario_limite,
            tipo_encerramento,codigo_acesso_hash,codigo_acesso_gerado_em,blacklist_versao_atual,criado_em,iniciado_em,finalizado_em)
          VALUES ('%1$s','%2$s','%3$s','T48 Compose %4$s','Turma sintetica',%17$s,%18$s,
            %19$s,'%1$s',now()-interval '2h',1,now()-interval '2h',now()-interval '90min',%20$s);
          INSERT INTO participacoes (id,sessao_id,participante_id,status_participacao,aviso_aceito_em,ingresso_tardio,criado_em,encerrado_em)
          VALUES ('%5$s','%1$s','%6$s','confirmado',now()-interval '80min',false,now()-interval '80min',%20$s);
          INSERT INTO conexoes (id,participacao_id,computador_id,sistema_operacional,conta_so,conta_so_divergente,
            status_conexao,ingressado_em,ultimo_numero_sequencia)
          VALUES ('%7$s','%5$s','%8$s','Linux','conta-t48',false,'online',now()-interval '80min',1);
          INSERT INTO eventos (id,conexao_id,numero_sequencia,origem,tipo_evento,classificacao,item_blacklist,
            dados_evento,ocorrido_em,recebido_em,assinatura,divergencia_classificacao,evidencia_id,evidencia_sha256)
          VALUES ('%9$s','%7$s',1,'cliente','process_started','alerta','Editor sintetico',
           '{"name":"sintetico.exe"}',now()-interval '70min',now()-interval '69min','%10$s',false,'%11$s','%10$s');
          INSERT INTO evidencias (id,evento_id,sha256,storage_key,status_evidencia,tamanho_bytes,recebida_em,criado_em)
          VALUES ('%11$s','%9$s','%10$s','%12$s','recebida',%13$s,now()-interval '68min',now()-interval '69min');
          INSERT INTO relatorios (id,sessao_id,participacao_id,tipo_relatorio,solicitado_por_id,status_geracao,solicitado_em)
          VALUES ('%14$s','%1$s',%15$s,'%16$s','%2$s','pendente',now());
          """
              .formatted(
                  session,
                  teacher,
                  preset,
                  index,
                  participant,
                  student,
                  connection,
                  computer,
                  event,
                  digest,
                  image,
                  key,
                  jpeg.length,
                  report,
                  general ? "NULL" : "'" + participant + "'",
                  general ? "geral" : "individual",
                  active ? "'em_andamento'" : "'finalizada'",
                  active ? "now()+interval '2h'" : "now()",
                  active ? "NULL" : "'professor'",
                  active ? "NULL" : "now()-interval '30min'"));
      requests.add(
          new ReportRequest(
              report,
              session,
              general ? null : participant,
              general ? "general" : "individual",
              teacher,
              Instant.now()));
    }
    sql.append("COMMIT;\n");
    database(sql.toString());
    return requests;
  }

  private static void race(
      Path root,
      ReportRequest request,
      ReportReservationClient api,
      S3Client s3,
      Channel observer,
      Channel sender)
      throws Exception {
    try (var old = new Worker(root, "ca03-old", "race");
        var next = new Worker(root, "ca03-next", "race")) {
      old.start();
      waitConsumers(observer, 1);
      send(sender, request);
      status(receive(observer, OUTPUT, true), "processing", request.reportId());
      await(old.dir.resolve("entered"), WAIT);
      var pending = api.inspect(request.reportId()).finalization();
      assertNotNull(pending);
      assertEquals(
          "1",
          database(
                  "UPDATE reservas_geracao_relatorio SET expira_em=clock_timestamp()"
                      + "-interval '1 second' WHERE report_id='"
                      + request.reportId()
                      + "' AND finalizacao_id IS NOT NULL AND recibo IS NULL RETURNING 1;")
              .lines()
              .findFirst()
              .orElseThrow());
      send(sender, request);
      requeue(observer, 2);
      next.start();
      await(next.dir.resolve("entered"), Duration.ofSeconds(8));
      var missing = Files.readAllLines(next.dir.resolve("head-404"));
      assertTrue(missing.size() >= 2);
      long lastMissing = Long.parseLong(missing.getLast());
      assertFalse(Files.exists(old.dir.resolve("commit-http")));
      old.signal("release");
      await(old.dir.resolve("commit-http"), Duration.ofSeconds(5));
      String[] commit = Files.readString(old.dir.resolve("commit-http")).split(",");
      assertEquals("200", commit[0]);
      assertTrue(Long.parseLong(commit[1]) >= lastMissing);
      next.signal("release");
      var first = receive(observer, OUTPUT, true);
      UUID receipt = validateReady(first, request, api, s3, root);
      assertEquals(receipt, validateReady(receive(observer, OUTPUT, true), request, api, s3, root));
      assertTrue(Files.readString(next.dir.resolve("commit-http")).startsWith("412,"));
      assertEquals(List.of(request.reportId().toString()), old.generated());
      assertTrue(next.generated().isEmpty());
      old.stop();
      next.stop();
      waitConsumers(observer, 0);
      assertEmpty(observer);
      send(sender, request);
      requeue(observer, 1);
      try (var replay = new Worker(root, "ca03-replay", "normal")) {
        replay.start();
        assertEquals(
            receipt, validateReady(receive(observer, OUTPUT, true), request, api, s3, root));
        replay.stop();
        assertTrue(replay.generated().isEmpty());
      }
      assertEmpty(observer);
      Files.writeString(
          root.resolve("ca03.txt"),
          "report_id="
              + request.reportId()
              + "\n"
              + "HEAD_404_ms="
              + lastMissing
              + "\ncommit_ms="
              + commit[1]
              + "\n"
              + "old_commit=200\nnext_commit=412\nversions=1\nfailed=0\nready=3\nreceipt="
              + receipt
              + "\n");
    }
  }

  private static void scale(
      Path root,
      List<ReportRequest> requests,
      ReportReservationClient api,
      S3Client s3,
      Channel observer,
      Channel sender)
      throws Exception {
    var byId = new HashMap<UUID, ReportRequest>();
    requests.forEach(request -> byId.put(request.reportId(), request));
    try (var a = new Worker(root, "mq013-a", "normal");
        var b = new Worker(root, "mq013-b", "normal");
        var c = new Worker(root, "mq013-c", "normal")) {
      var workers = List.of(a, b, c);
      for (var worker : workers) {
        worker.start();
      }
      waitConsumers(observer, 3);
      verifyPrefetch(3);
      for (var request : requests) {
        send(sender, request);
      }
      var receipts = new HashMap<UUID, UUID>();
      var processing = new java.util.HashSet<UUID>();
      while (receipts.size() < 30) {
        var message = receive(observer, OUTPUT, true);
        var body = JSON.readTree(message.getBody());
        var id = UUID.fromString(body.path("report_id").asText());
        assertNotNull(byId.get(id));
        if ("processing".equals(body.path("status").asText())) {
          assertTrue(processing.add(id));
        } else {
          var receipt = validateReady(message, byId.get(id), api, s3, root);
          assertNull(receipts.put(id, receipt));
        }
      }
      assertEquals(byId.keySet(), processing);
      assertEquals(30, new java.util.HashSet<>(receipts.values()).size());
      var generated = new java.util.HashSet<UUID>();
      var distribution = new ArrayList<String>();
      for (var worker : workers) {
        worker.stop();
        var ids = worker.generated();
        assertFalse(ids.isEmpty());
        for (String id : ids) {
          assertTrue(generated.add(UUID.fromString(id)));
        }
        distribution.add(worker.dir.getFileName() + "=" + ids.size());
      }
      assertEquals(byId.keySet(), generated);
      assertEmpty(observer);
      Files.writeString(
          root.resolve("mq013.txt"),
          String.join("\n", distribution)
              + "\nready=30\n"
              + "general=15\nindividual=15\nfailed=0\nreceipts=30\n");
      System.out.println("MQ-013: " + distribution);
    }
  }

  private static UUID validateReady(
      GetResponse message,
      ReportRequest request,
      ReportReservationClient api,
      S3Client s3,
      Path directory)
      throws Exception {
    var ready = status(message, "ready", request.reportId());
    String key = StoredReport.keyFor(request.sessionId(), request.reportId());
    assertEquals(key, ready.path("storage_key").asText());
    var result = api.inspect(request.reportId());
    var completion = result.completion();
    assertEquals("concluded", result.state());
    assertEquals("ready", completion.status());
    var receipt =
        UUID.fromString(
            message.getProps().getHeaders().get(RabbitStatusPublisher.RECEIPT_HEADER).toString());
    assertEquals(completion.receipt(), receipt);
    String bucket = setting("MINIO_REPORTS_BUCKET");
    var versions = s3.listObjectVersions(query -> query.bucket(bucket).prefix(key)).versions();
    assertEquals(
        List.of(completion.definitiveVersion()),
        versions.stream().map(version -> version.versionId()).toList());
    var object = s3.getObjectAsBytes(query -> query.bucket(bucket).key(key));
    var stage =
        s3.getObjectAsBytes(
            query ->
                query
                    .bucket(setting("MINIO_REPORTS_TEMP_BUCKET"))
                    .key(result.finalization().temporaryKey())
                    .versionId(result.finalization().temporaryVersion()));
    byte[] pdf = object.asByteArray();
    assertArrayEquals(stage.asByteArray(), pdf);
    assertEquals(ready.path("sha256").asText(), sha256(pdf));
    assertEquals(completion.pdf().sha256(), sha256(pdf));
    assertEquals(completion.pdf().size(), pdf.length);
    assertEquals("GOVERNANCE", object.response().objectLockModeAsString());
    try (var document = Loader.loadPDF(pdf)) {
      assertEquals(document.getNumberOfPages(), ready.path("pages").asInt());
      assertEquals(document.getNumberOfPages(), completion.pdf().pages());
      assertTrue(new PDFTextStripper().getText(document).contains("Participante T48"));
      boolean imageFound = false;
      for (var page : document.getPages()) {
        if (page.getResources() != null) {
          for (var name : page.getResources().getXObjectNames()) {
            imageFound |=
                page.getResources().getXObject(name) instanceof PDImageXObject image
                    && ReportFixture.isCapture(image);
          }
        }
      }
      assertTrue(imageFound);
    }
    Files.write(directory.resolve(request.reportId() + ".pdf"), pdf);
    var artifact = JSON.createObjectNode();
    artifact.put("receipt", receipt.toString());
    artifact.put("version_id", completion.definitiveVersion());
    artifact.put("type", request.type());
    artifact.set("ready", ready);
    Files.writeString(directory.resolve(request.reportId() + ".json"), artifact.toPrettyString());
    return receipt;
  }

  private static com.fasterxml.jackson.databind.JsonNode status(
      GetResponse message, String expected, UUID report) throws Exception {
    var body = JSON.readTree(message.getBody());
    assertEquals(report.toString(), body.path("report_id").asText());
    assertEquals(expected, body.path("status").asText(), body::toString);
    assertEquals(2, message.getProps().getDeliveryMode());
    return body;
  }

  private static String sha256(byte[] bytes) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  }

  private static String database(String sql) throws Exception {
    var process =
        new ProcessBuilder(
                "docker",
                "exec",
                "-i",
                setting("T48_POSTGRES_CONTAINER"),
                "psql",
                "-U",
                setting("POSTGRES_USER"),
                "-d",
                setting("POSTGRES_DB"),
                "-qAt",
                "-v",
                "ON_ERROR_STOP=1")
            .redirectErrorStream(true)
            .start();
    try (var input = process.getOutputStream()) {
      input.write(sql.getBytes(StandardCharsets.UTF_8));
    }
    String result = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertTrue(process.waitFor(15, TimeUnit.SECONDS));
    assertEquals(0, process.exitValue(), result);
    return result.strip();
  }

  private static ConnectionFactory rabbit(String user, String password) {
    var factory = new ConnectionFactory();
    factory.setHost("127.0.0.1");
    factory.setPort(rabbitPort());
    factory.setUsername(setting(user));
    factory.setPassword(setting(password));
    return factory;
  }

  private static void send(Channel channel, ReportRequest request) throws Exception {
    channel.basicPublish(
        "argos.api",
        INPUT,
        true,
        new AMQP.BasicProperties.Builder()
            .deliveryMode(2)
            .contentType("application/json")
            .messageId(request.reportId().toString())
            .build(),
        JSON.writeValueAsBytes(request));
    channel.waitForConfirmsOrDie(5000);
  }

  private static void requeue(Channel channel, int attempts) throws Exception {
    for (int attempt = 0; attempt < attempts; attempt++) {
      var delivery = receive(channel, INPUT, false);
      assertEquals(attempt > 0, delivery.getEnvelope().isRedeliver());
      channel.basicNack(delivery.getEnvelope().getDeliveryTag(), false, true);
    }
  }

  private static GetResponse receive(Channel channel, String queue, boolean ack) throws Exception {
    long end = System.nanoTime() + WAIT.toNanos();
    do {
      var delivery = channel.basicGet(queue, ack);
      if (delivery != null) {
        return delivery;
      }
      Thread.sleep(25);
    } while (System.nanoTime() < end);
    throw new AssertionError("Mensagem não recebida em " + queue);
  }

  private static void waitConsumers(Channel channel, long count) throws Exception {
    waitConsumers(channel, count, Duration.ofSeconds(12));
  }

  private static void waitConsumers(Channel channel, long count, Duration timeout)
      throws Exception {
    long end = System.nanoTime() + timeout.toNanos();
    while (channel.consumerCount(INPUT) != count) {
      assertTrue(System.nanoTime() < end, "Consumidores esperados: " + count);
      Thread.sleep(25);
    }
  }

  private static void verifyPrefetch(int expected) throws Exception {
    String container = setting("T48_POSTGRES_CONTAINER").replace("-postgres-1", "-rabbitmq-1");
    var query =
        new ProcessBuilder(
                "docker",
                "exec",
                container,
                "rabbitmqctl",
                "list_consumers",
                "--quiet",
                "--formatter",
                "json")
            .start();
    var listing = JSON.readTree(query.getInputStream());
    assertTrue(query.waitFor(10, TimeUnit.SECONDS));
    assertEquals(0, query.exitValue());
    int count = 0;
    for (var consumer : listing) {
      if (INPUT.equals(consumer.path("queue_name").asText())) {
        assertEquals(1, consumer.path("prefetch_count").asInt());
        assertTrue(consumer.path("ack_required").asBoolean());
        count++;
      }
    }
    assertEquals(expected, count);
  }

  private static void assertEmpty(Channel observer) throws Exception {
    for (String queue : List.of(INPUT, OUTPUT, INPUT + ".dlq")) {
      assertNull(observer.basicGet(queue, true), queue);
    }
  }

  private static final class Worker implements AutoCloseable {
    private final Path dir;
    private final Process process;

    Worker(Path root, String name, String role) throws Exception {
      dir = Files.createDirectory(root.resolve(name));
      var java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
      String classpath =
          System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
      process =
          new ProcessBuilder(
                  java.toString(),
                  "-cp",
                  classpath,
                  ReportComposeWorker.class.getName(),
                  dir.toAbsolutePath().toString(),
                  role)
              .redirectErrorStream(true)
              .redirectOutput(dir.resolve("worker.log").toFile())
              .start();
      await(dir.resolve("prepared"), WAIT);
    }

    void signal(String file) throws Exception {
      Files.writeString(dir.resolve(file), "");
    }

    void start() throws Exception {
      signal("start");
    }

    void stop() throws Exception {
      signal("stop");
      assertTrue(process.waitFor(12, TimeUnit.SECONDS), "Instância em execução: " + dir);
      assertEquals(0, process.exitValue(), "Log: " + dir.resolve("worker.log"));
    }

    List<String> generated() throws Exception {
      var file = dir.resolve("generated");
      return Files.exists(file) ? Files.readAllLines(file) : List.of();
    }

    @Override
    public void close() throws Exception {
      if (process.isAlive()) {
        signal("release");
        signal("start");
        signal("stop");
        if (!process.waitFor(12, TimeUnit.SECONDS)) {
          process.destroyForcibly();
          process.waitFor(5, TimeUnit.SECONDS);
        }
      }
    }
  }
}
