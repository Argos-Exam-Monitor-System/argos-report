package br.edu.argos.report.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.edu.argos.report.backend.ReportApiConfiguration;
import br.edu.argos.report.backend.ReportReservationClient;
import br.edu.argos.report.metrics.ReportMetrics;
import br.edu.argos.report.storage.ReservedReportStorage;
import br.edu.argos.report.storage.S3StorageConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * Falhas depois da concessão da reserva (argos-report#13). Antes de a finalização começar, a última
 * entrega ({@code MQ-RT-18}) pede {@code failed} à API e publica com o recibo. Se a resposta da
 * autorização se perder, repete uma vez com a mesma prova e depois consulta pela aquisição; só sem
 * conclusão gravada publica sem recibo ({@code 022-P-02}). Com a concessão perdida, volta à
 * aquisição. Depois do {@code start}, nenhum {@code failed} é publicado. Antes da última entrega,
 * espera e nack ({@code 0412-espera}).
 */
class GrantedReservationFailureUnitTest {
  private static final Integer[] EARLY_COUNTS = {null, 0, 1};
  private static final String ERROR = "Não foi possível gerar o relatório.";
  private static final ObjectMapper JSON = new ObjectMapper();
  private final List<String> apiCalls = new CopyOnWriteArrayList<>();
  private final List<Integer> failedCounts = new CopyOnWriteArrayList<>();
  private final List<String> failedProofs = new CopyOnWriteArrayList<>();
  private final AtomicInteger heads = new AtomicInteger();
  private final AtomicInteger renders = new AtomicInteger();

  /**
   * Roteiro de respostas por chamada; vazio, vale o comportamento da API real (recibo idempotente e
   * aquisição {@code concluded} depois da conclusão gravada).
   */
  private final Deque<String> failedScript = new ConcurrentLinkedDeque<>();

  private final Deque<String> acquireScript = new ConcurrentLinkedDeque<>();
  private final UUID otherReceipt = UUID.randomUUID();
  private HttpServer api;
  private String failedFallback;
  private UUID leaseToken;
  private int leaseVersion;
  private UUID receipt;
  private String recordedError;

  /** Falha do MinIO a partir de uma operação: HEAD depois da concessão, stage ou leitura. */
  private enum Down {
    HEAD_AFTER_GRANT,
    STAGE,
    READ_TEMPORARY
  }

  @BeforeEach
  void startApi() throws Exception {
    failedFallback = "200";
    api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    api.createContext("/", this::reservation);
    api.start();
  }

  @AfterEach
  void stopApi() {
    api.stop(0);
  }

  @Test
  void storageDownAfterGrantPublishesAuthorizedFailedOnlyOnLastDelivery() throws Exception {
    for (Integer count : EARLY_COUNTS) {
      var statuses = new ArrayList<ReportStatus>();
      var actions = deliver(Down.HEAD_AFTER_GRANT, count, statuses);
      assertEquals(List.of(count == null || count == 0 ? "wait:5" : "wait:15", "nack"), actions);
      assertEquals(List.of(), statuses, "Nada é publicado antes da última entrega");
      assertTrue(apiCalls.contains("acquire"), "A falha ocorre depois da concessão");
      assertTrue(!apiCalls.contains("failed"), "failed só é pedido na última entrega");
    }

    var statuses = new ArrayList<ReportStatus>();
    var actions = deliver(Down.HEAD_AFTER_GRANT, 2, statuses);
    // O nack da última entrega leva a mensagem à DLQ por delivery_limit.
    assertEquals(List.of("failed", "nack"), actions);
    assertAuthorizedFailed(statuses.getFirst());
    assertEquals(List.of(2), failedCounts);
    assertEquals(0, renders.get(), "Sem HEAD conclusivo não há geração");
    assertTrue(!apiCalls.contains("finalization"), "A finalização não começou");
  }

  @Test
  void stageFailureAfterProcessingPublishesAuthorizedFailedOnLastDelivery() throws Exception {
    for (Integer count : EARLY_COUNTS) {
      var statuses = new ArrayList<ReportStatus>();
      var actions = deliver(Down.STAGE, count, statuses);
      assertEquals(
          List.of("processing", count == null || count == 0 ? "wait:5" : "wait:15", "nack"),
          actions);
    }
    assertEquals(List.of(), failedCounts);

    var statuses = new ArrayList<ReportStatus>();
    var actions = deliver(Down.STAGE, 2, statuses);
    // failed depois de processing é válido: o estado só anda para frente (API-R-02).
    assertEquals(List.of("processing", "failed", "nack"), actions);
    assertAuthorizedFailed(statuses.get(1));
    assertEquals(List.of(2), failedCounts);
    assertTrue(!apiCalls.contains("finalization"), "A finalização não começou");
  }

  /**
   * API sempre fora no {@code failed}: uma repetição e uma aquisição, no máximo. Se a aquisição
   * falha ou devolve a concessão (o {@code failed} não foi gravado), sai {@code failed} sem recibo.
   */
  @Test
  void unavailableFailedAuthorizationPublishesFailedWithoutReceipt() throws Exception {
    failedFallback = "503";
    for (Down down : List.of(Down.HEAD_AFTER_GRANT, Down.STAGE)) {
      acquireScript.add("granted");
      acquireScript.add("503");
      assertFailedWithoutReceipt(down, 2);
      assertEquals(2, calls("acquire"), "Uma aquisição extra, sem laço");

      assertFailedWithoutReceipt(down, 2);
      assertEquals(2, calls("acquire"), "Uma aquisição extra, sem laço");
      int extra = apiCalls.lastIndexOf("acquire");
      assertTrue(
          apiCalls.subList(extra, apiCalls.size()).contains("release"),
          "A concessão devolvida pela aquisição extra é liberada");
    }
  }

  /** Outra rejeição do failed (por exemplo, 401) continua publicando sem recibo, sem repetir. */
  @Test
  void rejectedFailedAuthorizationPublishesFailedWithoutReceipt() throws Exception {
    failedScript.add("401");
    assertFailedWithoutReceipt(Down.HEAD_AFTER_GRANT, 1);
    assertEquals(1, calls("acquire"));
  }

  /** A API grava o failed, a resposta se perde e a repetição com a mesma prova devolve o recibo. */
  @Test
  void lostFailedResponseIsRepeatedWithTheSameProof() throws Exception {
    failedScript.add("lost");
    failedScript.add("200");
    var statuses = new ArrayList<ReportStatus>();
    assertEquals(List.of("failed", "nack"), deliver(Down.HEAD_AFTER_GRANT, 2, statuses));
    assertAuthorizedFailed(statuses.getFirst());
    assertEquals(List.of(2, 2), failedCounts, "Uma única repetição");
    assertEquals(failedProofs.get(0), failedProofs.get(1), "A repetição usa a mesma prova");
    int first = apiCalls.indexOf("failed");
    assertEquals("failed", apiCalls.get(first + 1), "Sem nova renovação entre as chamadas");
    assertEquals(1, calls("acquire"), "Sem aquisição extra");
  }

  /** As duas respostas do failed se perdem; a aquisição devolve a conclusão gravada e o recibo. */
  @Test
  void lostFailedResponsesAreReconciledByAcquisition() throws Exception {
    failedScript.add("lost");
    failedScript.add("503");
    var statuses = new ArrayList<ReportStatus>();
    assertEquals(List.of("failed", "nack"), deliver(Down.HEAD_AFTER_GRANT, 2, statuses));
    assertAuthorizedFailed(statuses.getFirst());
    assertEquals(List.of(2, 2), failedCounts);
    assertEquals(2, calls("acquire"), "Uma aquisição extra");
  }

  /**
   * Sem resposta do failed e com uma finalização gravada (start com a resposta perdida): a API
   * recusaria failed sem recibo, então nada é publicado, como na falha depois do {@code start}.
   */
  @Test
  void unansweredFailedWithRegisteredFinalizationPublishesNothing() throws Exception {
    failedFallback = "503";
    acquireScript.add("granted");
    acquireScript.add("granted-finalizing");
    var statuses = new ArrayList<ReportStatus>();
    assertEquals(List.of("nack"), deliver(Down.HEAD_AFTER_GRANT, 2, statuses));
    assertEquals(List.of(), statuses);
    assertEquals(List.of(2, 2), failedCounts);
    assertEquals(2, calls("acquire"));
  }

  /**
   * Concessão perdida no failed: volta à aquisição, que concede de novo; o MinIO segue fora e sai
   * {@code failed} com o recibo da nova concessão.
   */
  @Test
  void lostGrantOnFailedAuthorizationReacquiresAndPublishesAuthorizedFailed() throws Exception {
    failedScript.add("reservation_lost");
    acquireScript.add("granted");
    acquireScript.add("granted-new");
    var statuses = new ArrayList<ReportStatus>();
    assertEquals(List.of("failed", "nack"), deliver(Down.HEAD_AFTER_GRANT, 2, statuses));
    assertAuthorizedFailed(statuses.getFirst());
    assertEquals(List.of(2, 2), failedCounts);
    assertNotEquals(failedProofs.get(0), failedProofs.get(1), "Nova concessão na volta");
    assertEquals(2, calls("acquire"));
  }

  /**
   * Concessão perdida no failed com outra titular gerando: a aquisição espera a reserva ocupada e
   * publica a conclusão da outra, sem failed antes da hora.
   */
  @Test
  void lostGrantOnFailedAuthorizationPublishesTheOtherHolderConclusion() throws Exception {
    failedScript.add("reservation_lost");
    acquireScript.add("granted");
    acquireScript.add("occupied");
    acquireScript.add("concluded-other");
    var statuses = new ArrayList<ReportStatus>();
    assertEquals(List.of("failed", "nack"), deliver(Down.HEAD_AFTER_GRANT, 2, statuses));
    var failed = statuses.getFirst();
    assertEquals(otherReceipt, failed.receipt(), "Conclusão e recibo da outra titular");
    assertEquals("Falha sintética de outra titular.", failed.error());
    assertEquals(List.of(2), failedCounts);
    assertEquals(3, calls("acquire"));
  }

  @Test
  void failureAfterFinalizationStartedPublishesNoFailed() throws Exception {
    var early = new ArrayList<ReportStatus>();
    assertEquals(List.of("processing", "wait:5", "nack"), deliver(Down.READ_TEMPORARY, 0, early));

    var statuses = new ArrayList<ReportStatus>();
    var actions = deliver(Down.READ_TEMPORARY, 2, statuses);
    // A API recusaria failed (022-P-02); a recuperação da 0612-reservas ainda pode concluir ready.
    assertEquals(List.of("processing", "nack"), actions);
    assertTrue(apiCalls.contains("finalization"), "A finalização começou");
    assertTrue(!apiCalls.contains("failed"), "Nenhum failed é pedido à API");
    assertEquals(List.of(), failedCounts);
  }

  private void assertFailedWithoutReceipt(Down down, int authorizations) throws Exception {
    var statuses = new ArrayList<ReportStatus>();
    var actions = deliver(down, 2, statuses);
    var expected = new ArrayList<String>();
    if (down == Down.STAGE) {
      expected.add("processing");
    }
    expected.add("failed");
    expected.add("nack");
    assertEquals(expected, actions);
    var failed = statuses.getLast();
    assertEquals("failed", failed.status());
    assertEquals(ERROR, failed.error());
    assertNull(failed.receipt(), "Sem autorização da API não há recibo (022-P-02)");
    assertEquals(Collections.nCopies(authorizations, 2), failedCounts, "Tentativas de autorização");
  }

  private long calls(String action) {
    return apiCalls.stream().filter(action::equals).count();
  }

  private void assertAuthorizedFailed(ReportStatus failed) {
    assertEquals("failed", failed.status());
    assertEquals(ERROR, failed.error());
    assertNotNull(receipt);
    assertEquals(receipt, failed.receipt(), "failed autorizado leva o recibo da API");
    assertNull(failed.storageKey());
  }

  private List<String> deliver(Down down, Integer count, List<ReportStatus> statuses)
      throws Exception {
    apiCalls.clear();
    failedCounts.clear();
    failedProofs.clear();
    heads.set(0);
    leaseToken = UUID.randomUUID();
    leaseVersion = 1;
    receipt = null;
    recordedError = null;
    var actions = new ArrayList<String>();
    var settings =
        new ReportApiConfiguration(
            URI.create("http://127.0.0.1:" + api.getAddress().getPort()),
            Duration.ofSeconds(2),
            Duration.ofSeconds(2));
    byte[] pdf = syntheticPdf();
    try (var client =
            new ReportReservationClient(
                settings, Map.of(ReportReservationClient.KEY_ENV, "synthetic-key"));
        var storage =
            new ReservedReportStorage(
                s3(down, pdf),
                new S3StorageConfiguration(
                    URI.create("http://127.0.0.1:9"),
                    Region.US_EAST_1,
                    "argos-evidencias",
                    "argos-relatorios"),
                "argos-relatorios-temporarios")) {
      var generation =
          new ReservedReportGeneration(
              client,
              storage,
              (request, check) -> {
                renders.incrementAndGet();
                return pdf;
              },
              new ReportMetrics(new SimpleMeterRegistry()));
      new ReportMessageConsumer(
              generation,
              status -> {
                statuses.add(status);
                actions.add(status.status());
              },
              wait -> actions.add("wait:" + wait.toSeconds()))
          .onMessage(
              TransportUnitTest.message(TransportUnitTest.request(), count), channel(actions));
    }
    return actions;
  }

  /** API de reserva sintética: concede, renova, registra a finalização e autoriza failed. */
  private synchronized void reservation(HttpExchange exchange) throws IOException {
    try (exchange) {
      String path = exchange.getRequestURI().getPath();
      String action = path.substring(path.lastIndexOf('/') + 1);
      apiCalls.add(action);
      var body = JSON.readTree(exchange.getRequestBody());
      switch (action) {
        case "acquire" -> acquire(exchange);
        case "renew" -> reply(exchange, 200, lease());
        case "release" -> exchange.sendResponseHeaders(204, -1);
        case "finalization" ->
            reply(
                exchange,
                200,
                Map.of(
                    "finalization_id",
                    UUID.randomUUID().toString(),
                    "temporary_key",
                    body.path("temporary_key").asText(),
                    "temporary_version",
                    body.path("temporary_version").asText(),
                    "pdf",
                    body.path("pdf")));
        case "failed" -> {
          failedCounts.add(body.path("delivery_count").asInt());
          var proof = body.path("lease");
          failedProofs.add(proof.path("token").asText() + "/" + proof.path("version").asLong());
          String outcome = Objects.requireNonNullElse(failedScript.poll(), failedFallback);
          switch (outcome) {
            case "200" -> {
              record(body.path("error").asText());
              reply(exchange, 200, completion());
            }
            case "lost" -> {
              // Grava a conclusão, mas a resposta não chega ao serviço.
              record(body.path("error").asText());
              exchange.sendResponseHeaders(503, -1);
            }
            case "reservation_lost", "finalization_started" ->
                reply(exchange, 409, Map.of("code", outcome));
            default -> exchange.sendResponseHeaders(Integer.parseInt(outcome), -1);
          }
        }
        default -> exchange.sendResponseHeaders(404, -1);
      }
    }
  }

  private void acquire(HttpExchange exchange) throws IOException {
    String outcome = Objects.requireNonNullElse(acquireScript.poll(), "default");
    switch (outcome) {
      case "503" -> exchange.sendResponseHeaders(503, -1);
      case "occupied" -> {
        exchange.getResponseHeaders().set("Retry-After", "0");
        reply(exchange, 409, Map.of("code", "reservation_occupied"));
      }
      case "concluded-other" ->
          reply(
              exchange,
              200,
              Map.of(
                  "state",
                  "concluded",
                  "completion",
                  Map.of(
                      "receipt",
                      otherReceipt.toString(),
                      "status",
                      "failed",
                      "error",
                      "Falha sintética de outra titular.")));
      case "granted-new" -> {
        leaseToken = UUID.randomUUID();
        leaseVersion++;
        reply(exchange, 200, Map.of("state", "granted", "lease", lease()));
      }
      case "granted" -> reply(exchange, 200, Map.of("state", "granted", "lease", lease()));
      case "granted-finalizing" ->
          reply(
              exchange,
              200,
              Map.of(
                  "state",
                  "granted",
                  "lease",
                  lease(),
                  "finalization",
                  Map.of(
                      "finalization_id",
                      UUID.randomUUID().toString(),
                      "temporary_key",
                      "tmp/sintetico.pdf",
                      "temporary_version",
                      "v-1",
                      "pdf",
                      Map.of(
                          "storage_key",
                          "relatorios/sintetico.pdf",
                          "sha256",
                          "a".repeat(64),
                          "size",
                          1,
                          "pages",
                          1))));
      default ->
          reply(
              exchange,
              200,
              receipt != null
                  ? Map.of("state", "concluded", "completion", completion())
                  : Map.of("state", "granted", "lease", lease()));
    }
  }

  private Map<String, Object> lease() {
    return Map.of(
        "token",
        leaseToken.toString(),
        "version",
        leaseVersion,
        "expires_at",
        Instant.now().plusSeconds(60).toString());
  }

  /** Conclusão failed idempotente: a repetição devolve o mesmo recibo. */
  private void record(String error) {
    if (receipt == null) {
      receipt = UUID.randomUUID();
      recordedError = error;
    }
  }

  private Map<String, Object> completion() {
    return Map.of("receipt", receipt.toString(), "status", "failed", "error", recordedError);
  }

  private static void reply(HttpExchange exchange, int status, Object body) throws IOException {
    byte[] bytes = JSON.writeValueAsBytes(body);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
  }

  /**
   * MinIO sintético: sem PDF definitivo e recusando a conexão a partir da operação indicada, como
   * um {@code docker stop} depois da concessão.
   */
  private S3Client s3(Down down, byte[] pdf) {
    return (S3Client)
        Proxy.newProxyInstance(
            S3Client.class.getClassLoader(),
            new Class<?>[] {S3Client.class},
            (proxy, method, args) ->
                switch (method.getName()) {
                  case "headObject" -> {
                    if (heads.incrementAndGet() > 1 && down == Down.HEAD_AFTER_GRANT) {
                      throw refused();
                    }
                    throw S3Exception.builder().statusCode(404).message("synthetic").build();
                  }
                  case "putObject" -> {
                    if (down == Down.STAGE) {
                      throw refused();
                    }
                    yield PutObjectResponse.builder().versionId("v-" + pdf.length).build();
                  }
                  case "getObjectAsBytes" -> {
                    if (down == Down.READ_TEMPORARY) {
                      throw refused();
                    }
                    throw new AssertionError("Leitura inesperada");
                  }
                  case "close" -> null;
                  default ->
                      throw new AssertionError("Operação S3 inesperada: " + method.getName());
                });
  }

  private static SdkClientException refused() {
    return SdkClientException.builder()
        .message("Unable to execute HTTP request")
        .cause(new ConnectException("Connection refused"))
        .build();
  }

  private static byte[] syntheticPdf() throws IOException {
    try (var document = new PDDocument();
        var output = new ByteArrayOutputStream()) {
      document.addPage(new PDPage());
      document.save(output);
      return output.toByteArray();
    }
  }

  private static Channel channel(List<String> actions) {
    return (Channel)
        Proxy.newProxyInstance(
            Channel.class.getClassLoader(),
            new Class<?>[] {Channel.class},
            (proxy, method, args) -> {
              switch (method.getName()) {
                case "basicAck" -> actions.add("ack");
                case "basicNack" -> {
                  assertEquals(false, args[1]);
                  assertEquals(true, args[2]);
                  actions.add("nack");
                }
                default -> throw new AssertionError("Operação inesperada: " + method.getName());
              }
              return null;
            });
  }
}
