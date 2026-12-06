package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.edu.argos.report.backend.ReportApiConfiguration;
import br.edu.argos.report.backend.ReportDataClient;
import br.edu.argos.report.backend.ReportDataException;
import br.edu.argos.report.backend.ReportDataException.Kind;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.RestClient;

/** Servidor HTTP local real; nenhuma chamada à API implantada e nenhuma chave real. */
class ReportDataClientTest {
  private static final UUID SESSION = UUID.fromString("10000000-0000-4000-8000-000000000001");
  private static final UUID PARTICIPATION = UUID.fromString("30000000-0000-4000-8000-000000000001");
  private static final String BODY_MARKER = "synthetic-private-response";
  private final String apiKey = UUID.randomUUID().toString();
  private final List<Received> received = new CopyOnWriteArrayList<>();
  private final CountDownLatch release = new CountDownLatch(1);
  private HttpServer server;
  private ExecutorService executor;
  private ReportDataClient client;
  private String baseUrl;
  private volatile String body;
  private volatile String contentType = "application/json";
  private volatile int status = 200;
  private volatile boolean stallHeaders;
  private volatile boolean stallBody;
  private volatile boolean redirect;

  private record Received(String method, String path, String key, String accept) {}

  @BeforeEach
  void start() throws Exception {
    body = fixture(false);
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    executor = Executors.newVirtualThreadPerTaskExecutor();
    server.setExecutor(executor);
    server.createContext("/", this::respond);
    server.start();
    baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    client = configuredClient(1000);
  }

  private ReportDataClient configuredClient(int readMillis) {
    return ReportApiConfiguration.open(
        Map.of(
            "REPORT_API_BASE_URL",
            baseUrl,
            "REPORT_API_KEY",
            apiKey,
            "REPORT_API_CONNECT_TIMEOUT_MS",
            "1000",
            "REPORT_API_READ_TIMEOUT_MS",
            Integer.toString(readMillis)));
  }

  private void respond(HttpExchange exchange) throws IOException {
    try (exchange) {
      received.add(
          new Received(
              exchange.getRequestMethod(),
              exchange.getRequestURI().toString(),
              exchange.getRequestHeaders().getFirst("X-API-Key"),
              exchange.getRequestHeaders().getFirst("Accept")));
      if (stallHeaders) {
        release.await(5, TimeUnit.SECONDS);
      }
      if (exchange.getRequestURI().getPath().equals("/public")) {
        exchange.sendResponseHeaders(204, -1);
        return;
      }
      if (redirect) {
        exchange.getResponseHeaders().set("Location", baseUrl + "/public");
      }
      exchange.getResponseHeaders().set("Content-Type", contentType);
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(status, bytes.length);
      if (stallBody) {
        exchange.getResponseBody().write(bytes, 0, 1);
        exchange.getResponseBody().flush();
        release.await(5, TimeUnit.SECONDS);
        exchange.getResponseBody().write(bytes, 1, bytes.length - 1);
      } else {
        exchange.getResponseBody().write(bytes);
      }
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    } catch (IOException disconnected) {
      // Timeouts do cliente fecham a conexão de propósito; não registrar payloads.
    }
  }

  @AfterEach
  void stop() throws Exception {
    release.countDown();
    client.close();
    server.stop(0);
    executor.close();
  }

  private static String fixture(boolean individual) throws IOException {
    return Files.readString(
        Path.of(
            individual
                ? "src/test/resources/fixtures/individual/participant-report-data.json"
                : "src/test/resources/fixtures/general/session-report-data.json"));
  }

  @Test
  void generalRouteHeaderAndCompletePayloadMapping() throws Exception {
    var result = client.sessionReport(SESSION);
    assertEquals(ReportFixture.data(), result);
    assertEquals(3, result.participants().size());
    assertNull(result.session().description());
    assertEquals(1, received.size());
    verifyRequest("/api/v1/internal/sessions/" + SESSION + "/report-data");
  }

  @Test
  void individualRouteUsesParticipationIdAndMapsTimelineAndComputers() throws Exception {
    body = fixture(true);
    var result = client.participantReport(SESSION, PARTICIPATION);
    assertEquals(ReportFixture.individualData(), result);
    assertEquals(2, result.participant().computers().size());
    assertEquals(PARTICIPATION, result.participant().participationId());
    assertFalse(result.timeline().isEmpty());
    assertEquals(1, received.size());
    verifyRequest(
        "/api/v1/internal/sessions/"
            + SESSION
            + "/participations/"
            + PARTICIPATION
            + "/report-data");
  }

  private void verifyRequest(String path) {
    var request = received.getFirst();
    assertEquals("GET", request.method());
    assertEquals(path, request.path());
    assertEquals(apiKey, request.key());
    assertEquals("application/json", request.accept());
  }

  @ParameterizedTest
  @ValueSource(ints = {401, 403})
  void refusedKeyIsAuthorizationFailureWithoutSensitiveDetails(int responseStatus) {
    status = responseStatus;
    body = BODY_MARKER + apiKey;
    var failure = failure(Kind.AUTHORIZATION, false);
    assertEquals(status, failure.httpStatus());
  }

  @Test
  void notFoundIsDistinctForBothRoutes() {
    status = 404;
    body = BODY_MARKER;
    failure(Kind.NOT_FOUND, false);
    received.clear();
    failure(Kind.NOT_FOUND, true);
  }

  @ParameterizedTest
  @ValueSource(ints = {500, 502, 503, 408, 429})
  void transientStatusDoesNotTriggerHttpRetry(int responseStatus) {
    status = responseStatus;
    body = BODY_MARKER;
    assertEquals(status, failure(Kind.TRANSIENT, false).httpStatus());
  }

  @Test
  void responseHeaderTimeoutIsTransient() throws Exception {
    client.close();
    client = configuredClient(150);
    stallHeaders = true;
    assertTimeoutPreemptively(Duration.ofSeconds(3), () -> failure(Kind.TRANSIENT, false));
  }

  @Test
  void responseBodyTimeoutIsTransient() throws Exception {
    client.close();
    client = configuredClient(150);
    stallBody = true;
    assertTimeoutPreemptively(Duration.ofSeconds(3), () -> failure(Kind.TRANSIENT, false));
  }

  @Test
  void connectionFailureIsTransient() {
    server.stop(0);
    var failure = assertThrows(ReportDataException.class, () -> client.sessionReport(SESSION));
    assertEquals(Kind.TRANSIENT, failure.kind());
    assertNull(failure.httpStatus());
    safeException(failure);
  }

  @Test
  void rejectsOtherSessionForBothReports() throws Exception {
    for (boolean individual : new boolean[] {false, true}) {
      var tree = (ObjectNode) new JsonMapper().readTree(fixture(individual));
      ((ObjectNode) tree.get("session")).put("id", UUID.randomUUID().toString());
      body = tree.toString();
      received.clear();
      failure(Kind.CONTRACT, individual);
    }
  }

  @Test
  void rejectsOtherParticipationAndAlertIdentity() throws Exception {
    body = fixture(true);
    var failure =
        assertThrows(
            ReportDataException.class, () -> client.participantReport(SESSION, UUID.randomUUID()));
    assertEquals(Kind.CONTRACT, failure.kind());
    for (boolean individual : new boolean[] {false, true}) {
      var tree = (ObjectNode) new JsonMapper().readTree(fixture(individual));
      ((ObjectNode) tree.get("alerts").get(0)).put("participant_id", UUID.randomUUID().toString());
      body = tree.toString();
      received.clear();
      failure(Kind.CONTRACT, individual);
    }
  }

  @Test
  void rejectsMalformedMissingAndWronglyTypedContractFields() throws Exception {
    var valid = (ObjectNode) new JsonMapper().readTree(fixture(false));
    var invalid =
        new ArrayList<String>(
            List.of("{", "null", "{}", "[]", BODY_MARKER, fixture(false) + " {}"));
    for (String field : List.of("session", "participants", "alerts")) {
      invalid.add(valid.deepCopy().without(field).toString());
      invalid.add(valid.deepCopy().putNull(field).toString());
    }
    for (String field : List.of("id", "teacher", "deadline", "title")) {
      var tree = valid.deepCopy();
      ((ObjectNode) tree.get("session")).remove(field);
      invalid.add(tree.toString());
    }
    var tree = valid.deepCopy();
    ((ObjectNode) tree.get("participants").get(0)).remove("late_entry");
    invalid.add(tree.toString());
    tree = valid.deepCopy();
    ((ObjectNode) tree.get("participants").get(0)).put("late_entry", "false");
    invalid.add(tree.toString());
    tree = valid.deepCopy();
    ((ObjectNode) tree.get("participants").get(0)).put("status", BODY_MARKER);
    invalid.add(tree.toString());
    tree = valid.deepCopy();
    ((ObjectNode) tree.get("session")).put("title", 123);
    invalid.add(tree.toString());
    tree = valid.deepCopy();
    ((ObjectNode) tree.get("session")).put("deadline", 123);
    invalid.add(tree.toString());
    tree = valid.deepCopy();
    ((ObjectNode) tree.get("session")).put("created_at", BODY_MARKER);
    invalid.add(tree.toString());
    tree = valid.deepCopy();
    ((ObjectNode) tree.get("session")).put("id", BODY_MARKER);
    invalid.add(tree.toString());
    for (String payload : invalid) {
      body = payload;
      received.clear();
      failure(Kind.CONTRACT, false);
    }
    tree = (ObjectNode) new JsonMapper().readTree(fixture(true));
    ((ObjectNode) tree.get("timeline").get(0)).remove("data");
    body = tree.toString();
    received.clear();
    failure(Kind.CONTRACT, true);
  }

  @Test
  void rejectsUnexpectedContentTypeAndAllowsAdditiveFields() throws Exception {
    contentType = "text/html";
    failure(Kind.CONTRACT, false);
    contentType = "application/json";
    var tree = (ObjectNode) new JsonMapper().readTree(fixture(false));
    tree.put("future_field", "compatible extension");
    body = tree.toString();
    assertEquals(ReportFixture.data(), client.sessionReport(SESSION));
  }

  @ParameterizedTest
  @ValueSource(ints = {301, 302, 307, 308})
  void neverForwardsKeyToRedirectOrUnrelatedRestClient(int responseStatus) {
    status = responseStatus;
    redirect = true;
    body = BODY_MARKER;
    failure(Kind.CONTRACT, false);
    assertTrue(received.getFirst().path().startsWith("/api/v1/internal/"));
    RestClient.create().get().uri(baseUrl + "/public").retrieve().toBodilessEntity();
    assertEquals(2, received.size());
    assertEquals("/public", received.getLast().path());
    assertNull(received.getLast().key());
  }

  @Test
  void configurationFailureDoesNotExposeValues() {
    var invalid =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                ReportApiConfiguration.open(
                    Map.of("REPORT_API_BASE_URL", "http://" + apiKey + "@127.0.0.1")));
    assertFalse(invalid.toString().contains(apiKey));
    assertNull(invalid.getCause());
  }

  private ReportDataException failure(Kind expected, boolean individual) {
    var result =
        assertThrows(
            ReportDataException.class,
            () -> {
              if (individual) {
                client.participantReport(SESSION, PARTICIPATION);
              } else {
                client.sessionReport(SESSION);
              }
            });
    assertEquals(expected, result.kind());
    assertEquals(1, received.size(), "Uma chamada HTTP por invocação, sem retry nem redirect");
    safeException(result);
    return result;
  }

  private void safeException(ReportDataException failure) {
    var output = new StringWriter();
    failure.printStackTrace(new PrintWriter(output));
    assertFalse(output.toString().contains(apiKey));
    assertFalse(output.toString().contains(BODY_MARKER));
    assertNull(failure.getCause());
    assertEquals(0, failure.getSuppressed().length);
  }
}
