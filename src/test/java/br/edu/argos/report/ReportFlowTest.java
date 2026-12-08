package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.edu.argos.report.backend.ReportApiConfiguration;
import br.edu.argos.report.backend.ReportDataClient;
import br.edu.argos.report.backend.ReportReservationClient;
import br.edu.argos.report.messaging.RabbitStatusPublisher;
import br.edu.argos.report.messaging.ReportProcessor;
import br.edu.argos.report.messaging.ReportRabbitTransport;
import br.edu.argos.report.messaging.ReportRequest;
import br.edu.argos.report.messaging.ReservedReportGeneration;
import br.edu.argos.report.metrics.ReportMetrics;
import br.edu.argos.report.storage.ReservedReportStorage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.RestClient;
import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** Consumidor e processador reais ligados apenas aqui; T51 simulada por servidor HTTP local. */
class ReportFlowTest {
  private static final UUID SESSION = UUID.fromString("10000000-0000-4000-8000-000000000001");
  private static final UUID PARTICIPATION = UUID.fromString("30000000-0000-4000-8000-000000000001");
  private static final String INPUT = ReportRabbitTransport.REQUEST_QUEUE;
  private static final String OUTPUT = RabbitStatusPublisher.ROUTING_KEY;
  private static final JsonMapper JSON =
      JsonMapper.builder()
          .addModule(new JavaTimeModule())
          .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
          .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
          .build();
  private static final ReportFlowEnvironment ENV = new ReportFlowEnvironment();
  private static ConfigurableApplicationContext application;
  private static MeterRegistry meters;
  private final Map<String, Snapshot> beforeMetrics = new ConcurrentHashMap<>();
  private final Map<String, Long> storedCounts = new ConcurrentHashMap<>();
  private final Map<String, Long> generatedCounts = new ConcurrentHashMap<>();
  private final Map<String, Long> failureCounts = new ConcurrentHashMap<>();
  private final Map<String, Long> storedBytes = new ConcurrentHashMap<>();
  private String metricArtifact;
  private boolean resumedFinalization;
  private final String apiKey = UUID.randomUUID().toString();
  private final Map<String, Response> responses = new ConcurrentHashMap<>();
  private final List<HttpCall> calls = new CopyOnWriteArrayList<>();
  private HttpServer server;
  private ExecutorService executor;
  private ReportDataClient dataClient;
  private CachingConnectionFactory reportMq;
  private SimpleMessageListenerContainer listener;
  private Channel observer;
  private Channel sender;
  private final AtomicInteger generations = new AtomicInteger();

  private record HttpCall(String path, boolean authorized) {}

  private record Response(byte[] body, CountDownLatch entered, CountDownLatch release) {}

  @BeforeAll
  static void startInfrastructure() throws Exception {
    ENV.start();
    application =
        SpringApplication.run(
            ReportApplication.class,
            "--server.port=0",
            "--server.address=127.0.0.1",
            "--spring.main.banner-mode=off");
    meters = application.getBean(MeterRegistry.class);
    assertTrue(application.getBeansOfType(SimpleMessageListenerContainer.class).isEmpty());
  }

  @AfterAll
  static void stopInfrastructure() throws Exception {
    if (application != null) {
      application.close();
    }
    ENV.close();
  }

  @BeforeEach
  void connectProcessorOnlyInTest() throws Exception {
    for (String type : List.of("general", "individual")) {
      beforeMetrics.put(type, snapshot(type));
    }
    observer = ENV.queueAdmin.createChannel();
    sender = ENV.queueApi.createChannel();
    sender.confirmSelect();
    for (String queue : List.of(INPUT, OUTPUT, INPUT + ".dlq", OUTPUT + ".dlq")) {
      observer.queuePurge(queue);
    }
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    executor = Executors.newVirtualThreadPerTaskExecutor();
    server.setExecutor(executor);
    server.createContext("/", this::serveReportData);
    server.start();
    dataClient =
        new ReportDataClient(
            new ReportApiConfiguration(
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                Duration.ofSeconds(3),
                Duration.ofSeconds(20)),
            apiKey);
    reportMq = ENV.reportConnection();
    startListener(ENV.storage::findPdf);
  }

  private void startListener(ReportProcessor.Lookup lookup) {
    var processor =
        new DefaultReportProcessor(
            dataClient, ENV.storage, application.getBean(ReportMetrics.class));
    listener =
        ReportRabbitTransport.container(
            reportMq,
            lookup,
            request -> {
              generations.incrementAndGet();
              return processor.generateAndStore(request);
            },
            new RabbitStatusPublisher(reportMq, Duration.ofSeconds(5)));
    assertFalse(listener.isAutoStartup());
    listener.start();
  }

  private void serveReportData(HttpExchange exchange) throws IOException {
    try (exchange) {
      String path = exchange.getRequestURI().toString();
      boolean authorized = apiKey.equals(exchange.getRequestHeaders().getFirst("X-API-Key"));
      calls.add(new HttpCall(path, authorized));
      if (!authorized || !"GET".equals(exchange.getRequestMethod())) {
        exchange.sendResponseHeaders(401, -1);
        return;
      }
      var response = responses.get(path);
      if (response == null) {
        exchange.sendResponseHeaders(404, -1);
        return;
      }
      response.entered().countDown();
      if (!response.release().await(30, TimeUnit.SECONDS)) {
        exchange.sendResponseHeaders(503, -1);
        return;
      }
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, response.body().length);
      exchange.getResponseBody().write(response.body());
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
  }

  @AfterEach
  void stopConsumerAndHttp() throws Exception {
    responses.values().forEach(response -> response.release().countDown());
    listener.stop();
    listener.destroy();
    dataClient.close();
    server.stop(0);
    executor.close();
    reportMq.destroy();
    observer.close();
    sender.close();
    verifyMetricsEndpoint();
  }

  private static String route(String type) {
    return "/api/v1/internal/sessions/"
        + SESSION
        + ("individual".equals(type) ? "/participations/" + PARTICIPATION : "")
        + "/report-data";
  }

  private Response response(String type, String evidenceStatus, boolean absentObject, boolean gated)
      throws Exception {
    Path fixture =
        Path.of(
            "individual".equals(type)
                ? "src/test/resources/fixtures/individual/participant-report-data.json"
                : "src/test/resources/fixtures/general/session-report-data.json");
    var tree = JSON.readTree(Files.readAllBytes(fixture));
    var missingId = UUID.randomUUID();
    for (var evidence : tree.findValues("evidence")) {
      if (evidence instanceof ObjectNode object) {
        object.put("status", evidenceStatus);
        if (absentObject) {
          object.put("evidence_id", missingId.toString());
          object.put(
              "storage_key", "sessoes/" + SESSION + "/" + PARTICIPATION + "/" + missingId + ".jpg");
        }
      }
    }
    var response =
        new Response(
            JSON.writeValueAsBytes(tree), new CountDownLatch(1), new CountDownLatch(gated ? 1 : 0));
    responses.put(route(type), response);
    return response;
  }

  private static ReportRequest request(String type, String scenario) {
    return new ReportRequest(
        UUID.nameUUIDFromBytes((type + scenario).getBytes(StandardCharsets.UTF_8)),
        SESSION,
        "individual".equals(type) ? PARTICIPATION : null,
        type,
        UUID.fromString("90000000-0000-4000-8000-000000000001"),
        Instant.parse("2026-12-04T15:00:00Z"));
  }

  private byte[] send(ReportRequest request) throws Exception {
    byte[] bytes = JSON.writeValueAsBytes(request);
    sender.basicPublish(
        "argos.api",
        INPUT,
        true,
        new AMQP.BasicProperties.Builder()
            .deliveryMode(2)
            .contentType("application/json")
            .messageId(request.reportId().toString())
            .build(),
        bytes);
    sender.waitForConfirmsOrDie(5000);
    return bytes;
  }

  private GetResponse receive(String queue, int seconds) throws Exception {
    return receive(queue, seconds, true);
  }

  private GetResponse receive(String queue, int seconds, boolean autoAck) throws Exception {
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
    while (System.nanoTime() < until) {
      var message = observer.basicGet(queue, autoAck);
      if (message != null) {
        return message;
      }
      Thread.sleep(25);
    }
    throw new AssertionError("Mensagem esperada ausente em " + queue);
  }

  private JsonNode status(ReportRequest request, String expected) throws Exception {
    return status(request, expected, receive(OUTPUT, 30));
  }

  private JsonNode status(ReportRequest request, String expected, GetResponse message)
      throws Exception {
    assertEquals(2, message.getProps().getDeliveryMode());
    assertEquals("application/json", message.getProps().getContentType());
    assertEquals(request.reportId().toString(), message.getProps().getMessageId());
    var payload = JSON.readTree(message.getBody());
    assertEquals(request.reportId().toString(), payload.path("report_id").asText());
    assertEquals(expected, payload.path("status").asText());
    assertEquals("ready".equals(expected) ? 5 : "failed".equals(expected) ? 3 : 2, payload.size());
    return payload;
  }

  @ParameterizedTest
  @ValueSource(strings = {"received", "received_late"})
  void generalAndIndividualPersistBeforeReady(String evidenceStatus) throws Exception {
    metricArtifact = "received-" + evidenceStatus;
    var general = request("general", evidenceStatus);
    var individual = request("individual", evidenceStatus);
    var generalResponse = response("general", evidenceStatus, false, true);
    var individualResponse = response("individual", evidenceStatus, false, true);
    send(general);
    send(individual);
    for (var request : List.of(general, individual)) {
      var response = "general".equals(request.type()) ? generalResponse : individualResponse;
      assertTrue(response.entered().await(15, TimeUnit.SECONDS));
      status(request, "processing");
      assertNoPdf(request);
      assertNull(
          observer.basicGet(OUTPUT, true), "Sem ready enquanto os dados da T51 estão bloqueados");
      response.release().countDown();
      verifyReady(
          request, status(request, "ready"), true, request.type() + "-flow-" + evidenceStatus);
    }
    listener.stop();
    assertEquals(
        List.of(new HttpCall(route("general"), true), new HttpCall(route("individual"), true)),
        calls);
    assertNull(observer.basicGet(INPUT, true), "Pedidos confirmados depois de ready");
    assertNull(observer.basicGet(INPUT + ".dlq", true));
    assertNull(observer.basicGet(OUTPUT, true));
  }

  @ParameterizedTest
  @CsvSource({
    "general,pending",
    "individual,pending",
    "general,not_received",
    "individual,not_received",
    "general,inconsistent",
    "individual,inconsistent"
  })
  void unavailableEvidenceAllowsReportWithoutImage(String type, String evidenceStatus)
      throws Exception {
    metricArtifact = "unavailable-" + type + "-" + evidenceStatus;
    var request = request(type, evidenceStatus);
    response(type, evidenceStatus, true, false);
    send(request);
    status(request, "processing");
    verifyReady(request, status(request, "ready"), false, null);
    listener.stop();
    assertEquals(List.of(new HttpCall(route(type), true)), calls);
    assertNull(observer.basicGet(INPUT, true));
    assertNull(observer.basicGet(INPUT + ".dlq", true));
  }

  @ParameterizedTest
  @CsvSource({"general,received", "individual,received_late"})
  void receivedButMissingJpegFailsWithoutReady(String type, String evidenceStatus)
      throws Exception {
    metricArtifact = "missing-" + type;
    failureCounts.put(type, 3L);
    var request = request(type, "missing-" + evidenceStatus);
    response(type, evidenceStatus, true, false);
    byte[] original = send(request);
    for (int attempt = 0; attempt < 3; attempt++) {
      status(request, "processing");
    }
    status(request, "failed");
    var dead = receive(INPUT + ".dlq", 10);
    assertArrayEquals(original, dead.getBody());
    assertEquals(request.reportId().toString(), dead.getProps().getMessageId());
    var deaths = (List<?>) dead.getProps().getHeaders().get("x-death");
    var death = (Map<?, ?>) deaths.getFirst();
    assertEquals("delivery_limit", death.get("reason").toString());
    assertEquals(INPUT, death.get("queue").toString());
    listener.stop();
    assertEquals(
        List.of(
            new HttpCall(route(type), true),
            new HttpCall(route(type), true),
            new HttpCall(route(type), true)),
        calls);
    assertNoPdf(request);
    assertNull(observer.basicGet(OUTPUT, true), "Nenhum ready nem outro estado após failed");
    assertNull(observer.basicGet(INPUT, true));
    Files.createDirectories(Path.of("target/flow"));
    Files.writeString(
        Path.of("target/flow/" + type + "-missing.txt"),
        "report_id="
            + request.reportId()
            + "\nevidence.status="
            + evidenceStatus
            + "\nhttp.calls=3\nstatuses=processing,processing,processing,failed\n"
            + "dlq.reason=delivery_limit\nready=false\npdf=false\n");
  }

  @Test
  void redeliveryReusesStoredPdfWithoutCallingT51OrJasper() throws Exception {
    metricArtifact = "stored-redelivery";
    listener.stop();
    var request = request("general", metricArtifact);
    assertTrue(ENV.storage.findPdf(request).isEmpty(), "HEAD 404 com a política de Relatórios");
    var expected = ENV.storage.storePdf(request.sessionId(), request.reportId(), syntheticPdf());
    var versionsBefore = versions(request);
    assertEquals(1, versionsBefore.size());

    send(request);
    requeueFromBroker(1);
    listener.start();
    var ready = status(request, "ready");
    assertEquals(expected.storageKey(), ready.path("storage_key").asText());
    assertEquals(expected.sha256(), ready.path("sha256").asText());
    assertEquals(expected.pages(), ready.path("pages").asInt());
    listener.stop();
    assertEquals(versionsBefore, versions(request));
    assertNoGenerationOrPendingMessage();
    assertNull(observer.basicGet(INPUT + ".dlq", true));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void uncertainLookupReachesDlqWithoutPublishingStatus(boolean denied) throws Exception {
    metricArtifact = denied ? "lookup-denied" : "invalid-metadata";
    listener.stop();
    listener.destroy();
    var request = request("general", metricArtifact);
    ENV.objects.putObject(
        query ->
            query
                .bucket(ReportFlowEnvironment.REPORTS_BUCKET)
                .key(key(request))
                .contentType("application/pdf")
                .metadata(Map.of("sha256", "a".repeat(64), "pages", "0")),
        RequestBody.fromBytes(syntheticPdf()));
    var versionsBefore = versions(request);
    assertEquals(1, versionsBefore.size());
    ReportProcessor.Lookup lookup = ENV.storage::findPdf;
    if (denied) {
      lookup = ENV.evidenceIdentityStorage::findPdf;
      assertEquals(
          403,
          assertThrows(S3Exception.class, () -> ENV.evidenceIdentityStorage.findPdf(request))
              .statusCode());
    }
    byte[] original = send(request);
    requeueFromBroker(2);
    startListener(lookup);
    var dead = receive(INPUT + ".dlq", 10);
    assertArrayEquals(original, dead.getBody());
    var deaths = (List<?>) dead.getProps().getHeaders().get("x-death");
    assertEquals("delivery_limit", ((Map<?, ?>) deaths.getFirst()).get("reason").toString());
    listener.stop();
    assertEquals(versionsBefore, versions(request));
    assertNoGenerationOrPendingMessage();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void twoInstancesShareAuthorizedResultAndReceipt(boolean ca03) throws Exception {
    metricArtifact = ca03 ? "reservation-ca03" : "reservation-contention";
    resumedFinalization = ca03;
    listener.stop();
    listener.destroy();
    var request = request("general", metricArtifact);
    String reservationKey = UUID.randomUUID().toString();
    var apiFixture = new ReservationHttpFixture(JSON, reservationKey, request.reportId());
    server.createContext(apiFixture.path(), apiFixture);
    var response = response("general", "pending", false, !ca03);
    var oldPut = new PutGate(ca03);
    var newPut = new PutGate(ca03);
    var settings =
        new ReportApiConfiguration(
            URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
            Duration.ofSeconds(3),
            Duration.ofSeconds(10));
    try (var api1 =
            new ReportReservationClient(
                settings, Map.of(ReportReservationClient.KEY_ENV, reservationKey));
        var api2 =
            new ReportReservationClient(
                settings, Map.of(ReportReservationClient.KEY_ENV, reservationKey));
        var store1 = ENV.reservedStorage(oldPut);
        var store2 = ENV.reservedStorage(newPut)) {
      var secondMq = ENV.reportConnection();
      SimpleMessageListenerContainer second = null;
      try {
        listener = reserveListener(reportMq, api1, store1);
        send(request);
        status(request, "processing");
        if (ca03) {
          assertTrue(oldPut.entered.await(15, TimeUnit.SECONDS));
          assertNoPdf(request);
          apiFixture.expire();
        } else {
          assertTrue(response.entered().await(15, TimeUnit.SECONDS));
        }
        send(request);
        if (ca03) {
          requeueFromBroker(2);
        }
        second = reserveListener(secondMq, api2, store2);
        if (ca03) {
          assertTrue(newPut.entered.await(15, TimeUnit.SECONDS));
          assertTrue(
              newPut.missingHeads.get() >= 2,
              "A nova titular recebeu HEAD 404 antes do PUT antigo");
          assertEquals(1, oldPut.completed.getCount());
          assertEquals(0, apiFixture.failed.get());
          oldPut.release.countDown();
          assertTrue(
              oldPut.completed.await(10, TimeUnit.SECONDS), "PUT antigo terminou após o 404");
          assertTrue(
              apiFixture.lostRenewal.await(5, TimeUnit.SECONDS),
              "A titular antiga detectou a perda");
          newPut.release.countDown();
        } else {
          assertTrue(apiFixture.occupied.await(10, TimeUnit.SECONDS));
          response.release().countDown();
        }

        String receipt = receiveAuthorizedReady(request, apiFixture);
        assertEquals(receipt, receiveAuthorizedReady(request, apiFixture));
        listener.stop();
        second.stop();
        assertNull(observer.basicGet(INPUT, true));
        assertNull(observer.basicGet(INPUT + ".dlq", true));
        assertNull(observer.basicGet(OUTPUT, true));
        if (ca03) {
          assertEquals(412, newPut.rejectedConditional.get());
        } else {
          assertTrue(apiFixture.occupiedWait().compareTo(Duration.ofSeconds(1)) >= 0);
        }

        var version = versions(request).getFirst();
        assertEquals(List.of(version), versions(request));
        var pending = apiFixture.pending();
        var temporary =
            ENV.objects.getObjectAsBytes(
                query ->
                    query
                        .bucket(ReportFlowEnvironment.TEMPORARY_BUCKET)
                        .key(pending.temporaryKey())
                        .versionId(pending.temporaryVersion()));
        var definitive =
            ENV.objects.getObjectAsBytes(
                query -> query.bucket(ReportFlowEnvironment.REPORTS_BUCKET).key(key(request)));
        assertEquals(version, definitive.response().versionId());
        assertEquals("GOVERNANCE", definitive.response().objectLockModeAsString());
        assertNotNull(definitive.response().objectLockRetainUntilDate());
        assertArrayEquals(temporary.asByteArray(), definitive.asByteArray());
        assertEquals(
            List.of(pending.temporaryVersion()),
            ENV
                .objects
                .listObjectVersions(
                    query ->
                        query
                            .bucket(ReportFlowEnvironment.TEMPORARY_BUCKET)
                            .prefix("tmp/" + request.reportId() + "/"))
                .versions()
                .stream()
                .map(object -> object.versionId())
                .toList());
        storedCounts.put(request.type(), 1L);
        generatedCounts.put(request.type(), 1L);
        storedBytes.put(request.type(), (long) definitive.asByteArray().length);

        send(request);
        requeueFromBroker(1);
        second.start();
        assertEquals(receipt, receiveAuthorizedReady(request, apiFixture));
        second.stop();
        assertEquals(List.of(version), versions(request));
        assertEquals(1, apiFixture.staged.get());
        assertEquals(1, apiFixture.authorized.get());
        assertEquals(0, apiFixture.failed.get());
        assertTrue(apiFixture.renewed.get() > 0);
        assertEquals(1, generations.get());
        assertEquals(List.of(new HttpCall(route("general"), true)), calls);
        assertNull(observer.basicGet(OUTPUT, true));
        assertNull(observer.basicGet(INPUT, true));
        assertNull(observer.basicGet(INPUT + ".dlq", true));
      } finally {
        oldPut.release.countDown();
        newPut.release.countDown();
        response.release().countDown();
        listener.stop();
        if (second != null) {
          second.stop();
          second.destroy();
        }
        secondMq.destroy();
      }
    }
  }

  /** argos-report#13: MinIO parado no HEAD que antecede a reserva. */
  @Test
  void stoppedMinioBeforeReservationPublishesFailedWithoutReceiptOnLastDelivery() throws Exception {
    metricArtifact = "reservation-minio-stopped";
    listener.stop();
    listener.destroy();
    var request = request("general", metricArtifact);
    String reservationKey = UUID.randomUUID().toString();
    var apiFixture = new ReservationHttpFixture(JSON, reservationKey, request.reportId());
    var reservationCalls = new AtomicInteger();
    server.createContext(
        apiFixture.path(),
        exchange -> {
          reservationCalls.incrementAndGet();
          apiFixture.handle(exchange);
        });
    var settings =
        new ReportApiConfiguration(
            URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
            Duration.ofSeconds(3),
            Duration.ofSeconds(10));
    try (var api =
            new ReportReservationClient(
                settings, Map.of(ReportReservationClient.KEY_ENV, reservationKey));
        var storage = ENV.stoppedStorage()) {
      try {
        byte[] original = send(request);
        long sent = System.nanoTime();
        listener = reserveListener(reportMq, api, storage);
        var failed = receive(OUTPUT, 60);
        var elapsed = Duration.ofNanos(System.nanoTime() - sent);
        var payload = status(request, "failed", failed);
        assertEquals("Não foi possível gerar o relatório.", payload.path("error").asText());
        var headers = failed.getProps().getHeaders();
        assertTrue(
            headers == null || !headers.containsKey(RabbitStatusPublisher.RECEIPT_HEADER),
            "failed sem reserva não leva receipt (022-P-02)");
        assertTrue(
            elapsed.compareTo(Duration.ofSeconds(20)) >= 0,
            "failed só na terceira entrega, depois das esperas de 5 s e 15 s: " + elapsed);
        var dead = receive(INPUT + ".dlq", 10);
        assertArrayEquals(original, dead.getBody());
        var deaths = (List<?>) dead.getProps().getHeaders().get("x-death");
        assertEquals("delivery_limit", ((Map<?, ?>) deaths.getFirst()).get("reason").toString());
        listener.stop();
        assertEquals(0, reservationCalls.get(), "Sem HEAD no MinIO, a reserva não é pedida");
        assertNoGenerationOrPendingMessage();
        assertNull(observer.basicGet(INPUT + ".dlq", true));
        Files.createDirectories(Path.of("target/flow"));
        Files.writeString(
            Path.of("target/flow/minio-stopped-before-reservation.txt"),
            "report_id="
                + request.reportId()
                + "\nstatuses=failed\nreceipt=false\nreservation.calls=0\n"
                + "failed.after.ms="
                + elapsed.toMillis()
                + "\ndlq.reason=delivery_limit\n");
      } finally {
        listener.stop();
      }
    }
  }

  /**
   * argos-report#13: MinIO parado logo depois da concessão, na última entrega. Antes de a
   * finalização começar, a API autoriza o {@code failed} e ele sai com o recibo (022-P-02).
   */
  @Test
  void stoppedMinioAfterGrantPublishesAuthorizedFailedOnLastDelivery() throws Exception {
    metricArtifact = "reservation-minio-stopped-after-grant";
    listener.stop();
    listener.destroy();
    var request = request("general", metricArtifact);
    String reservationKey = UUID.randomUUID().toString();
    var apiFixture = new ReservationHttpFixture(JSON, reservationKey, request.reportId());
    var actions = new CopyOnWriteArrayList<String>();
    try (var relay = new TcpRelay(ENV.minioEndpoint())) {
      server.createContext(
          apiFixture.path(),
          exchange -> {
            String action =
                exchange.getRequestURI().getPath().substring(apiFixture.path().length());
            actions.add(action);
            if ("acquire".equals(action)) {
              // O HEAD anterior à reserva já passou; o próximo acesso ao MinIO é recusado.
              relay.stop();
            }
            apiFixture.handle(exchange);
          });
      var settings =
          new ReportApiConfiguration(
              URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
              Duration.ofSeconds(3),
              Duration.ofSeconds(10));
      try (var api =
              new ReportReservationClient(
                  settings, Map.of(ReportReservationClient.KEY_ENV, reservationKey));
          var storage = ENV.reservedStorageAt(relay.endpoint())) {
        try {
          byte[] original = send(request);
          requeueFromBroker(2);
          listener = reserveListener(reportMq, api, storage);
          var failed = receive(OUTPUT, 30);
          var payload = status(request, "failed", failed);
          assertEquals("Não foi possível gerar o relatório.", payload.path("error").asText());
          assertEquals(
              apiFixture.completion().receipt().toString(),
              headerReceipt(failed),
              "failed autorizado leva o recibo da conclusão");
          var dead = receive(INPUT + ".dlq", 10);
          assertArrayEquals(original, dead.getBody());
          var deaths = (List<?>) dead.getProps().getHeaders().get("x-death");
          assertEquals("delivery_limit", ((Map<?, ?>) deaths.getFirst()).get("reason").toString());
          listener.stop();
          assertEquals("acquire", actions.getFirst());
          assertTrue(actions.contains("failed"));
          assertFalse(actions.contains("finalization"), "A finalização não começou");
          assertEquals(1, apiFixture.failed.get());
          assertEquals(0, apiFixture.staged.get());
          assertNoGenerationOrPendingMessage();
          assertNull(observer.basicGet(INPUT + ".dlq", true));
          assertNoPdf(request);
          Files.createDirectories(Path.of("target/flow"));
          Files.writeString(
              Path.of("target/flow/minio-stopped-after-grant.txt"),
              "statuses=failed\nreceipt=true\nreservation.actions="
                  + String.join(",", actions)
                  + "\ndlq.reason=delivery_limit\n");
        } finally {
          listener.stop();
        }
      }
    }
  }

  @Test
  void redeliveryReusesAuthorizedFailedReceipt() throws Exception {
    metricArtifact = "reservation-failed-receipt";
    listener.stop();
    listener.destroy();
    var request = request("general", metricArtifact);
    String reservationKey = UUID.randomUUID().toString();
    var apiFixture = new ReservationHttpFixture(JSON, reservationKey, request.reportId());
    server.createContext(apiFixture.path(), apiFixture);
    response("general", "received", true, false);
    var settings =
        new ReportApiConfiguration(
            URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
            Duration.ofSeconds(3),
            Duration.ofSeconds(10));
    try (var api =
            new ReportReservationClient(
                settings, Map.of(ReportReservationClient.KEY_ENV, reservationKey));
        var storage = ENV.reservedStorage()) {
      try {
        send(request);
        requeueFromBroker(2);
        listener = reserveListener(reportMq, api, storage);
        status(request, "processing");
        var failed = receive(OUTPUT, 15);
        var payload = status(request, "failed", failed);
        String receipt = headerReceipt(failed);
        receive(INPUT + ".dlq", 10);
        listener.stop();

        send(request);
        requeueFromBroker(1);
        listener.start();
        var replay = receive(OUTPUT, 15);
        assertEquals(payload, status(request, "failed", replay));
        assertEquals(receipt, headerReceipt(replay));
        listener.stop();
        assertEquals(1, apiFixture.failed.get());
        assertEquals(0, apiFixture.staged.get());
        assertEquals(1, generations.get());
        assertEquals(List.of(new HttpCall(route("general"), true)), calls);
        assertNoPdf(request);
        assertNull(observer.basicGet(OUTPUT, true));
        assertNull(observer.basicGet(INPUT, true));
        assertNull(observer.basicGet(INPUT + ".dlq", true));
        failureCounts.put(request.type(), 1L);
      } finally {
        listener.stop();
      }
    }
  }

  private SimpleMessageListenerContainer reserveListener(
      CachingConnectionFactory factory,
      ReportReservationClient api,
      ReservedReportStorage storage) {
    var metrics = application.getBean(ReportMetrics.class);
    var processor = new DefaultReportProcessor(dataClient, ENV.storage, metrics);
    var generation =
        new ReservedReportGeneration(
            api,
            storage,
            (request, check) -> {
              generations.incrementAndGet();
              return processor.renderPdf(request, check);
            },
            metrics);
    var container =
        ReportRabbitTransport.container(
            factory, generation, new RabbitStatusPublisher(factory, Duration.ofSeconds(5)));
    assertFalse(container.isAutoStartup());
    container.start();
    return container;
  }

  private String receiveAuthorizedReady(ReportRequest request, ReservationHttpFixture fixture)
      throws Exception {
    var message = receive(OUTPUT, 30);
    var ready = status(request, "ready", message);
    var pdf = fixture.pending().pdf();
    assertEquals(pdf.storageKey(), ready.path("storage_key").asText());
    assertEquals(pdf.sha256(), ready.path("sha256").asText());
    assertEquals(pdf.pages(), ready.path("pages").asInt());
    assertFalse(ready.has("size"));
    assertFalse(ready.has("duration"));
    return headerReceipt(message);
  }

  private static String headerReceipt(GetResponse message) {
    var receipt = message.getProps().getHeaders().get(RabbitStatusPublisher.RECEIPT_HEADER);
    return UUID.fromString(receipt.toString()).toString();
  }

  private static final class PutGate implements ExecutionInterceptor {
    private final boolean enabled;
    private final AtomicInteger missingHeads = new AtomicInteger();
    private final AtomicInteger rejectedConditional = new AtomicInteger();
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final CountDownLatch completed = new CountDownLatch(1);

    PutGate(boolean enabled) {
      this.enabled = enabled;
    }

    @Override
    public void onExecutionFailure(
        Context.FailedExecution context, ExecutionAttributes attributes) {

      if (context.request() instanceof HeadObjectRequest head
          && ReportFlowEnvironment.REPORTS_BUCKET.equals(head.bucket())
          && context.exception() instanceof S3Exception s3
          && s3.statusCode() == 404) {
        missingHeads.incrementAndGet();
      }
    }

    @Override
    public void afterTransmission(
        Context.AfterTransmission context, ExecutionAttributes attributes) {
      if (context.request() instanceof CompleteMultipartUploadRequest completed
          && ReportFlowEnvironment.REPORTS_BUCKET.equals(completed.bucket())) {
        rejectedConditional.set(context.httpResponse().statusCode());
      }
    }

    @Override
    public void beforeTransmission(
        Context.BeforeTransmission context, ExecutionAttributes attributes) {
      if (enabled
          && context.request() instanceof CompleteMultipartUploadRequest put
          && ReportFlowEnvironment.REPORTS_BUCKET.equals(put.bucket())) {
        assertEquals("*", put.ifNoneMatch());
        entered.countDown();
        try {
          assertTrue(release.await(20, TimeUnit.SECONDS));
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException(interrupted);
        }
      }
    }

    @Override
    public void afterExecution(Context.AfterExecution context, ExecutionAttributes attributes) {
      if (context.request() instanceof CompleteMultipartUploadRequest put
          && ReportFlowEnvironment.REPORTS_BUCKET.equals(put.bucket())) {
        completed.countDown();
      }
    }
  }

  private void requeueFromBroker(int attempts) throws Exception {
    for (int attempt = 0; attempt < attempts; attempt++) {
      var delivery = receive(INPUT, 5, false);
      assertEquals(attempt > 0, delivery.getEnvelope().isRedeliver());
      observer.basicNack(delivery.getEnvelope().getDeliveryTag(), false, true);
    }
  }

  private void assertNoGenerationOrPendingMessage() throws Exception {
    assertTrue(calls.isEmpty(), "Nenhuma chamada HTTP à T51");
    assertEquals(0, generations.get(), "O processador que invoca Jasper não foi chamado");
    assertNull(observer.basicGet(OUTPUT, true), "Nenhum status adicional");
    assertNull(observer.basicGet(INPUT, true));
  }

  private static List<String> versions(ReportRequest request) {
    return ENV
        .objects
        .listObjectVersions(
            query -> query.bucket(ReportFlowEnvironment.REPORTS_BUCKET).prefix(key(request)))
        .versions()
        .stream()
        .map(version -> version.versionId())
        .toList();
  }

  private static byte[] syntheticPdf() throws IOException {
    try (var document = new PDDocument();
        var output = new ByteArrayOutputStream()) {
      document.addPage(new PDPage());
      document.save(output);
      return output.toByteArray();
    }
  }

  private static void assertNoPdf(ReportRequest request) {
    var missing =
        assertThrows(
            S3Exception.class,
            () ->
                ENV.objects.headObject(
                    query -> query.bucket(ReportFlowEnvironment.REPORTS_BUCKET).key(key(request))));
    assertEquals(404, missing.statusCode());
  }

  private static String key(ReportRequest request) {
    return "relatorios/" + request.sessionId() + "/" + request.reportId() + ".pdf";
  }

  private void verifyReady(
      ReportRequest request, JsonNode ready, boolean withImage, String artifact) throws Exception {
    assertEquals(key(request), ready.path("storage_key").asText());
    var object =
        ENV.objects.getObjectAsBytes(
            query -> query.bucket(ReportFlowEnvironment.REPORTS_BUCKET).key(key(request)));
    byte[] pdf = object.asByteArray();
    storedCounts.merge(request.type(), 1L, Long::sum);
    storedBytes.merge(request.type(), (long) pdf.length, Long::sum);
    assertEquals("application/pdf", object.response().contentType());
    String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pdf));
    assertEquals(hash, ready.path("sha256").asText());
    assertEquals(hash, object.response().metadata().get("sha256"));
    try (var document = Loader.loadPDF(pdf)) {
      assertEquals(document.getNumberOfPages(), ready.path("pages").asInt());
      assertEquals(
          Integer.toString(document.getNumberOfPages()), object.response().metadata().get("pages"));
      String text = new PDFTextStripper().getText(document);
      assertTrue(text.contains("Avaliação sintética de Programação"));
      assertTrue(text.contains("Ana Sintética"));
      if ("general".equals(request.type())) {
        assertTrue(text.contains("Bruno Exemplo"));
        assertTrue(text.contains("Carla Sem Alerta"));
      } else {
        assertTrue(text.contains("LAB-1"));
        assertTrue(text.contains("LAB-4"));
        assertFalse(text.contains("Bruno Exemplo"));
        assertFalse(text.contains("Carla Sem Alerta"));
      }
      int images = 0;
      for (var page : document.getPages()) {
        for (var name : page.getResources().getXObjectNames()) {
          if (page.getResources().getXObject(name) instanceof PDImageXObject image
              && ReportFixture.isCapture(image)) {
            images++;
          }
        }
      }
      assertEquals(withImage ? 1 : 0, images);
    }
    if (artifact != null) {
      Files.createDirectories(Path.of("target/reports"));
      Files.write(Path.of("target/reports/" + artifact + ".pdf"), pdf);
      Files.writeString(
          Path.of("target/reports/" + artifact + "-ready.json"), ready.toPrettyString());
    }
  }

  private record Snapshot(
      double generated,
      double stored,
      double failures,
      long successes,
      long failedDurations,
      long sizes,
      double bytes) {}

  private static Snapshot snapshot(String type) {
    return new Snapshot(
        meters.get("argos.reports.generated").tag("type", type).counter().count(),
        meters.get("argos.reports.stored").tag("type", type).counter().count(),
        meters.get("argos.reports.processing.failures").tag("type", type).counter().count(),
        meters
            .get("argos.reports.generation")
            .tags("type", type, "outcome", "success")
            .timer()
            .count(),
        meters
            .get("argos.reports.generation")
            .tags("type", type, "outcome", "failure")
            .timer()
            .count(),
        meters.get("argos.reports.pdf.size").tag("type", type).summary().count(),
        meters.get("argos.reports.pdf.size").tag("type", type).summary().totalAmount());
  }

  private void verifyMetricsEndpoint() throws IOException {
    String port = application.getEnvironment().getProperty("local.server.port");
    String scrape =
        RestClient.create("http://127.0.0.1:" + port)
            .get()
            .uri("/actuator/prometheus")
            .retrieve()
            .body(String.class);
    for (String type : List.of("general", "individual")) {
      var before = beforeMetrics.get(type);
      var after = snapshot(type);
      long successes = storedCounts.getOrDefault(type, 0L);
      long generated = generatedCounts.getOrDefault(type, 0L);
      long rendered = resumedFinalization && generated > 0 ? 0 : successes;
      long failures = failureCounts.getOrDefault(type, 0L);
      assertEquals(generated, after.generated() - before.generated());
      assertEquals(successes, after.stored() - before.stored());
      assertEquals(failures, after.failures() - before.failures());
      assertEquals(rendered, after.successes() - before.successes());
      assertEquals(failures, after.failedDurations() - before.failedDurations());
      assertEquals(successes, after.sizes() - before.sizes());
      assertEquals(
          storedBytes.getOrDefault(type, 0L).doubleValue(), after.bytes() - before.bytes());
      assertEquals(after.generated(), exposed(scrape, "argos_reports_generated_total", type, null));
      assertEquals(after.stored(), exposed(scrape, "argos_reports_stored_total", type, null));
      assertEquals(
          after.failures(), exposed(scrape, "argos_reports_processing_failures_total", type, null));
      assertEquals(
          after.sizes(), exposed(scrape, "argos_reports_pdf_size_bytes_count", type, null));
      assertEquals(after.bytes(), exposed(scrape, "argos_reports_pdf_size_bytes_sum", type, null));
      assertEquals(
          after.successes(),
          exposed(scrape, "argos_reports_generation_seconds_count", type, "success"));
      assertEquals(
          after.failedDurations(),
          exposed(scrape, "argos_reports_generation_seconds_count", type, "failure"));
      for (String metric :
          List.of(
              "argos_reports_generation_seconds_bucket", "argos_reports_pdf_size_bytes_bucket")) {
        assertTrue(
            scrape
                .lines()
                .anyMatch(line -> line.startsWith(metric + "{") && line.contains("le=\"+Inf\"")));
      }
      if (successes > 0) {
        assertTrue(exposed(scrape, "argos_reports_generation_seconds_sum", type, "success") > 0);
        assertTrue(exposed(scrape, "argos_reports_pdf_size_bytes_max", type, null) > 0);
      }
      if (failures > 0) {
        assertTrue(exposed(scrape, "argos_reports_generation_seconds_sum", type, "failure") > 0);
      }
    }
    for (var meter : meters.getMeters()) {
      if (meter.getId().getName().startsWith("argos.reports.")) {
        assertTrue(
            meter.getId().getTags().stream()
                .allMatch(tag -> List.of("type", "outcome").contains(tag.getKey())));
      }
    }
    assertFalse(scrape.contains(apiKey));
    assertFalse(scrape.contains(SESSION.toString()));
    Files.createDirectories(Path.of("target/metrics"));
    Files.writeString(Path.of("target/metrics/" + metricArtifact + ".prom"), scrape);
  }

  private static double exposed(String scrape, String metric, String type, String outcome) {
    String line =
        scrape
            .lines()
            .filter(
                value ->
                    value.startsWith(metric + "{")
                        && value.contains("type=\"" + type + "\"")
                        && (outcome == null || value.contains("outcome=\"" + outcome + "\"")))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Métrica não exposta: " + metric));
    return Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1));
  }
}
