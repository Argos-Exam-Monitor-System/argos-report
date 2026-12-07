package br.edu.argos.report.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import br.edu.argos.report.backend.ReportApiConfiguration;
import br.edu.argos.report.backend.ReportReservationClient;
import br.edu.argos.report.metrics.ReportMetrics;
import br.edu.argos.report.storage.ReservedReportStorage;
import br.edu.argos.report.storage.S3StorageConfiguration;
import com.rabbitmq.client.Channel;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Proxy;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

/**
 * Falhas antes da reserva ou ao adquiri-la (argos-report#13): {@code failed} sem recibo só na
 * última entrega ({@code MQ-RT-18}, {@code 022-P-02}); antes dela, espera e nack ({@code
 * 0412-espera}).
 */
class ReservationFailureUnitTest {
  private static final Integer[] COUNTS = {null, 0, 1, 2};
  private final List<String> apiCalls = new ArrayList<>();
  private final AtomicInteger heads = new AtomicInteger();
  private HttpServer api;
  private int apiStatus;

  @BeforeEach
  void startApi() throws Exception {
    api = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    api.createContext(
        "/",
        exchange -> {
          try (exchange) {
            apiCalls.add(exchange.getRequestURI().getPath());
            exchange.sendResponseHeaders(apiStatus, -1);
          }
        });
    api.start();
  }

  @AfterEach
  void stopApi() {
    api.stop(0);
  }

  @Test
  void storageDownBeforeReservationPublishesFailedWithoutReceiptOnlyOnLastDelivery()
      throws Exception {
    apiStatus = 500;
    for (Integer count : COUNTS) {
      apiCalls.clear();
      var statuses = new ArrayList<ReportStatus>();
      var actions = deliver(storageDown(), count, statuses);
      assertLastDeliveryOnly(count, actions, statuses);
      assertEquals(List.of(), apiCalls, "Sem HEAD no MinIO, a reserva não é pedida");
    }
    assertEquals(COUNTS.length, heads.get());
  }

  @Test
  void acquisitionUnavailablePublishesFailedWithoutReceiptOnlyOnLastDelivery() throws Exception {
    apiStatus = 503;
    for (Integer count : COUNTS) {
      apiCalls.clear();
      var statuses = new ArrayList<ReportStatus>();
      var actions = deliver(storageWithoutPdf(), count, statuses);
      assertLastDeliveryOnly(count, actions, statuses);
      // A primeira resposta perdida é repetida com o mesmo attempt_id.
      assertEquals(2, apiCalls.size());
      assertEquals(true, apiCalls.stream().allMatch(path -> path.endsWith("/acquire")));
    }
  }

  @Test
  void acquisitionRejectedPublishesFailedWithoutReceiptOnlyOnLastDelivery() throws Exception {
    apiStatus = 401;
    for (Integer count : COUNTS) {
      apiCalls.clear();
      var statuses = new ArrayList<ReportStatus>();
      var actions = deliver(storageWithoutPdf(), count, statuses);
      assertLastDeliveryOnly(count, actions, statuses);
      assertEquals(1, apiCalls.size());
    }
  }

  private static void assertLastDeliveryOnly(
      Integer count, List<String> actions, List<ReportStatus> statuses) {
    if (count == null || count < 2) {
      assertEquals(List.of(count == null || count == 0 ? "wait:5" : "wait:15", "nack"), actions);
      assertEquals(List.of(), statuses);
      return;
    }
    // O nack da última entrega leva a mensagem à DLQ por delivery_limit.
    assertEquals(List.of("failed", "nack"), actions);
    var failed = statuses.getFirst();
    assertEquals("failed", failed.status());
    assertEquals("Não foi possível gerar o relatório.", failed.error());
    assertNull(failed.receipt(), "Sem reserva não há recibo (022-P-02)");
    assertNull(failed.storageKey());
  }

  private List<String> deliver(S3Client s3, Integer count, List<ReportStatus> statuses)
      throws Exception {
    var actions = new ArrayList<String>();
    var settings =
        new ReportApiConfiguration(
            URI.create("http://127.0.0.1:" + api.getAddress().getPort()),
            Duration.ofSeconds(2),
            Duration.ofSeconds(2));
    try (var client =
            new ReportReservationClient(
                settings, Map.of(ReportReservationClient.KEY_ENV, "synthetic-key"));
        var storage =
            new ReservedReportStorage(
                s3,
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
                throw new AssertionError("Sem reserva não há geração");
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

  /** MinIO parado: a conexão é recusada antes de qualquer resposta HTTP. */
  private S3Client storageDown() {
    return s3(
        () -> {
          throw SdkClientException.builder()
              .message("Unable to execute HTTP request")
              .cause(new ConnectException("Connection refused"))
              .build();
        });
  }

  private S3Client storageWithoutPdf() {
    return s3(
        () -> {
          throw S3Exception.builder().statusCode(404).message("synthetic").build();
        });
  }

  private S3Client s3(Runnable headObject) {
    return (S3Client)
        Proxy.newProxyInstance(
            S3Client.class.getClassLoader(),
            new Class<?>[] {S3Client.class},
            (proxy, method, args) -> {
              switch (method.getName()) {
                case "headObject" -> {
                  heads.incrementAndGet();
                  headObject.run();
                  throw new AssertionError("HEAD sintético sem resposta");
                }
                case "close" -> {
                  return null;
                }
                default -> throw new AssertionError("Operação S3 inesperada: " + method.getName());
              }
            });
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
