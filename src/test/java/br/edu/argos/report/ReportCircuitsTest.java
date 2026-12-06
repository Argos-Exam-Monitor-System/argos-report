package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.edu.argos.report.backend.ReportApiConfiguration;
import br.edu.argos.report.backend.ReportDataClient;
import br.edu.argos.report.backend.ReportDataException;
import br.edu.argos.report.messaging.ReportRequest;
import br.edu.argos.report.metrics.ReportMetrics;
import br.edu.argos.report.model.SessionReportData.ReportEvidence;
import br.edu.argos.report.resilience.ReportCircuits;
import br.edu.argos.report.storage.S3ReportStorage;
import br.edu.argos.report.storage.S3StorageConfiguration;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * HTTP e protocolo S3 locais para provocar falhas; a regressão MinIO real segue nos outros testes.
 */
class ReportCircuitsTest {
  private static final UUID SESSION = UUID.fromString("10000000-0000-4000-8000-000000000001");
  private final MutableClock clock = new MutableClock();
  private final CountDownLatch release = new CountDownLatch(1);
  private final AtomicInteger apiCalls = new AtomicInteger();
  private final AtomicInteger s3Calls = new AtomicInteger();
  private HttpServer server;
  private ExecutorService executor;
  private ReportDataClient api;
  private S3ReportStorage storage;
  private CircuitBreaker apiCircuit;
  private CircuitBreaker minioCircuit;
  private ReportEvidence evidence;
  private byte[] json;
  private byte[] jpeg;
  private volatile int apiStatus = 200;
  private volatile int s3Status = 200;
  private volatile boolean apiTimeout;
  private volatile boolean s3Timeout;
  private volatile boolean invalidJson;
  private volatile boolean invalidJpeg;

  @BeforeEach
  void start() throws Exception {
    json =
        Files.readAllBytes(Path.of("src/test/resources/fixtures/general/session-report-data.json"));
    var data = ReportFixture.data();
    evidence = data.alerts().getFirst().evidence();
    jpeg =
        Files.readAllBytes(
            Path.of("src/test/resources/fixtures/general/evidence").resolve(evidence.storageKey()));
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    executor = Executors.newVirtualThreadPerTaskExecutor();
    server.setExecutor(executor);
    server.createContext("/", this::respond);
    server.start();
    var settings =
        CircuitBreakerConfig.custom()
            .slidingWindowSize(2)
            .minimumNumberOfCalls(2)
            .failureRateThreshold(50)
            .waitDurationInOpenState(Duration.ofSeconds(30))
            .permittedNumberOfCallsInHalfOpenState(1)
            .clock(clock)
            .build();
    apiCircuit = ReportCircuits.api(settings);
    minioCircuit = ReportCircuits.minio(settings);
    URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    api =
        new ReportDataClient(
            new ReportApiConfiguration(endpoint, Duration.ofSeconds(1), Duration.ofMillis(250)),
            "synthetic-test-key",
            apiCircuit);
    var config =
        new S3StorageConfiguration(
            endpoint, Region.US_EAST_1, "argos-evidence", "argos-relatorios");
    storage =
        new S3ReportStorage(
            config.createClient(
                StaticCredentialsProvider.create(
                    AwsBasicCredentials.create("synthetic-report", "synthetic-secret"))),
            config,
            minioCircuit);
  }

  private void respond(HttpExchange exchange) throws IOException {
    try (exchange) {
      boolean isApi = exchange.getRequestURI().getPath().startsWith("/api/");
      (isApi ? apiCalls : s3Calls).incrementAndGet();
      if (isApi ? apiTimeout : s3Timeout) {
        release.await(15, TimeUnit.SECONDS);
        return;
      }
      int status = isApi ? apiStatus : s3Status;
      byte[] body;
      if (isApi) {
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        body = invalidJson ? "{}".getBytes(StandardCharsets.UTF_8) : json;
      } else {
        String code =
            status == 403 ? "AccessDenied" : status == 404 ? "NoSuchKey" : "InternalError";
        body =
            status == 200
                ? (invalidJpeg ? new byte[] {1, 2, 3} : jpeg)
                : ("<Error><Code>" + code + "</Code><Message>synthetic</Message></Error>")
                    .getBytes(StandardCharsets.UTF_8);
      }
      exchange.getRequestBody().readAllBytes();
      exchange.sendResponseHeaders(status, body.length);
      exchange.getResponseBody().write(body);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    }
  }

  @AfterEach
  void stop() throws Exception {
    release.countDown();
    api.close();
    storage.close();
    server.stop(0);
    executor.close();
  }

  @Test
  void circuitsOpenRecoverAndRemainIndependentAcrossGetAndPut() throws Exception {
    var apiStates = new CopyOnWriteArrayList<CircuitBreaker.State>();
    var minioStates = new CopyOnWriteArrayList<CircuitBreaker.State>();
    apiCircuit
        .getEventPublisher()
        .onStateTransition(e -> apiStates.add(e.getStateTransition().getToState()));
    minioCircuit
        .getEventPublisher()
        .onStateTransition(e -> minioStates.add(e.getStateTransition().getToState()));
    apiStatus = 503;
    for (int i = 0; i < 2; i++) {
      assertThrows(ReportDataException.class, () -> api.sessionReport(SESSION));
    }
    assertThrows(CallNotPermittedException.class, () -> api.sessionReport(SESSION));
    assertEquals(2, apiCalls.get());
    assertTrue(storage.readJpeg(evidence).getWidth() > 0);
    assertEquals(CircuitBreaker.State.CLOSED, minioCircuit.getState());
    apiStatus = 200;
    clock.advance();
    assertEquals(SESSION, api.sessionReport(SESSION).session().id());
    assertEquals(CircuitBreaker.State.CLOSED, apiCircuit.getState());

    s3Status = 503;
    // Uma chamada boa e uma falha já atingem 50% na janela de duas chamadas.
    assertThrows(S3Exception.class, () -> storage.readJpeg(evidence));
    int before = s3Calls.get();
    assertThrows(CallNotPermittedException.class, () -> storage.readJpeg(evidence));
    assertThrows(
        CallNotPermittedException.class, () -> storage.storePdf(SESSION, UUID.randomUUID(), pdf()));
    assertEquals(before, s3Calls.get());
    assertEquals(SESSION, api.sessionReport(SESSION).session().id());
    s3Status = 200;
    clock.advance();
    storage.readJpeg(evidence);
    assertEquals(CircuitBreaker.State.CLOSED, minioCircuit.getState());
    var expected =
        List.of(
            CircuitBreaker.State.OPEN, CircuitBreaker.State.HALF_OPEN, CircuitBreaker.State.CLOSED);
    assertEquals(expected, apiStates);
    assertEquals(expected, minioStates);
  }

  @ParameterizedTest
  @ValueSource(ints = {401, 403, 404, 400, 200})
  void apiAuthorizationMissingAndInvalidDataDoNotOpenCircuit(int status) {
    apiStatus = status;
    invalidJson = true;
    for (int i = 0; i < 6; i++) {
      assertThrows(ReportDataException.class, () -> api.sessionReport(SESSION));
    }
    assertEquals(6, apiCalls.get());
    assertEquals(CircuitBreaker.State.CLOSED, apiCircuit.getState());
    assertEquals(0, apiCircuit.getMetrics().getNumberOfBufferedCalls());
  }

  @ParameterizedTest
  @ValueSource(ints = {403, 404, 400, 200})
  void minioAuthorizationMissingAndInvalidDataDoNotOpenCircuit(int status) {
    s3Status = status;
    invalidJpeg = true;
    for (int i = 0; i < 6; i++) {
      assertThrows(Exception.class, () -> storage.readJpeg(evidence));
    }
    assertEquals(6, s3Calls.get());
    assertEquals(CircuitBreaker.State.CLOSED, minioCircuit.getState());
    assertEquals(0, minioCircuit.getMetrics().getNumberOfFailedCalls());
  }

  @ParameterizedTest
  @ValueSource(ints = {408, 429, 500, 503})
  void unavailableResponsesCountWithoutAutomaticRetries(int status) {
    apiStatus = status;
    s3Status = status;
    for (int i = 0; i < 2; i++) {
      assertThrows(ReportDataException.class, () -> api.sessionReport(SESSION));
      assertThrows(S3Exception.class, () -> storage.readJpeg(evidence));
    }
    assertEquals(2, apiCalls.get());
    assertEquals(2, s3Calls.get());
    assertEquals(CircuitBreaker.State.OPEN, apiCircuit.getState());
    assertEquals(CircuitBreaker.State.OPEN, minioCircuit.getState());
  }

  @Test
  void apiTimeoutOpensCircuit() {
    apiTimeout = true;
    for (int i = 0; i < 2; i++) {
      var failure = assertThrows(ReportDataException.class, () -> api.sessionReport(SESSION));
      assertEquals(ReportDataException.Kind.TRANSIENT, failure.kind());
    }
    assertEquals(2, apiCalls.get());
    assertEquals(CircuitBreaker.State.OPEN, apiCircuit.getState());
  }

  @Test
  void minioTimeoutOpensCircuitWithExistingTimeouts() {
    s3Timeout = true;
    for (int i = 0; i < 2; i++) {
      assertThrows(
          software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException.class,
          () -> storage.readJpeg(evidence));
    }
    assertEquals(2, s3Calls.get());
    assertEquals(CircuitBreaker.State.OPEN, minioCircuit.getState());
  }

  @Test
  void uploadFailuresAlsoOpenMinioCircuit() throws Exception {
    s3Status = 503;
    byte[] bytes = pdf();
    for (int i = 0; i < 2; i++) {
      assertThrows(S3Exception.class, () -> storage.storePdf(SESSION, UUID.randomUUID(), bytes));
    }
    assertEquals(2, s3Calls.get());
    assertEquals(CircuitBreaker.State.OPEN, minioCircuit.getState());
    assertThrows(CallNotPermittedException.class, () -> storage.readJpeg(evidence));
  }

  @Test
  void processorCountsEveryFailedAttemptIncludingOpenCircuit() {
    apiStatus = 503;
    var meters = new SimpleMeterRegistry();
    try {
      var processor = new DefaultReportProcessor(api, storage, new ReportMetrics(meters));
      var request =
          new ReportRequest(
              UUID.randomUUID(), SESSION, null, "general", UUID.randomUUID(), Instant.now());
      for (int i = 0; i < 2; i++) {
        assertThrows(ReportDataException.class, () -> processor.generateAndStore(request));
      }
      assertThrows(CallNotPermittedException.class, () -> processor.generateAndStore(request));
      assertEquals(2, apiCalls.get());
      assertEquals(0, s3Calls.get());
      assertEquals(
          3,
          meters.get("argos.reports.processing.failures").tag("type", "general").counter().count());
      assertEquals(
          3,
          meters
              .get("argos.reports.generation")
              .tags("type", "general", "outcome", "failure")
              .timer()
              .count());
      assertEquals(0, meters.get("argos.reports.stored").tag("type", "general").counter().count());
      assertEquals(
          0, meters.get("argos.reports.pdf.size").tag("type", "general").summary().count());
    } finally {
      meters.close();
    }
  }

  @Test
  void connectionRefusedCountsForBothDependencies() {
    server.stop(0);
    for (int i = 0; i < 2; i++) {
      assertThrows(ReportDataException.class, () -> api.sessionReport(SESSION));
      assertThrows(
          software.amazon.awssdk.core.exception.SdkClientException.class,
          () -> storage.readJpeg(evidence));
    }
    assertEquals(CircuitBreaker.State.OPEN, apiCircuit.getState());
    assertEquals(CircuitBreaker.State.OPEN, minioCircuit.getState());
  }

  private static byte[] pdf() throws IOException {
    try (var document = new PDDocument();
        var bytes = new ByteArrayOutputStream()) {
      document.addPage(new PDPage());
      document.save(bytes);
      return bytes.toByteArray();
    }
  }

  private static final class MutableClock extends Clock {
    private Instant now = Instant.parse("2026-12-04T00:00:00Z");

    void advance() {
      now = now.plusSeconds(31);
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}
