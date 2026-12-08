package br.edu.argos.report;

import br.edu.argos.report.backend.ReportReservationClient.Completion;
import br.edu.argos.report.backend.ReportReservationClient.Finalization;
import br.edu.argos.report.backend.ReportReservationClient.Lease;
import br.edu.argos.report.backend.ReportReservationClient.Pdf;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** Servidor HTTP sintético com estado por pedido e expiração controlável na CA-03. */
final class ReservationHttpFixture implements HttpHandler {
  private final ObjectMapper json;
  private final String secret;
  private final String path;
  private UUID attempt;
  private Lease lease;
  private Finalization pending;
  private Completion completion;
  private boolean expired;
  private long occupiedAt;
  private long nextAcquireAt;
  final AtomicInteger staged = new AtomicInteger();
  final AtomicInteger authorized = new AtomicInteger();
  final AtomicInteger failed = new AtomicInteger();
  final AtomicInteger renewed = new AtomicInteger();
  final CountDownLatch lostRenewal = new CountDownLatch(1);
  final CountDownLatch occupied = new CountDownLatch(1);

  ReservationHttpFixture(ObjectMapper json, String secret, UUID reportId) {
    this.json = json;
    this.secret = secret;
    path = "/api/v1/internal/reports/" + reportId + "/generation-reservation/";
  }

  String path() {
    return path;
  }

  synchronized void expire() {
    if (pending == null || completion != null) {
      throw new AssertionError("O PUT antigo deve estar em trânsito após registrar a finalização");
    }
    expired = true;
  }

  synchronized Finalization pending() {
    return pending;
  }

  synchronized Completion completion() {
    return completion;
  }

  synchronized Duration occupiedWait() {
    return Duration.ofNanos(nextAcquireAt - occupiedAt);
  }

  @Override
  public synchronized void handle(HttpExchange exchange) throws IOException {
    try (exchange) {
      String actual = exchange.getRequestURI().getPath();
      if (!secret.equals(exchange.getRequestHeaders().getFirst("X-API-Key"))) {
        reply(exchange, 401, Map.of("code", "unauthorized"));
        return;
      }
      String action = actual.substring(path.length());
      if ("GET".equals(exchange.getRequestMethod()) && "finalization".equals(action)) {
        reply(
            exchange,
            200,
            completion != null
                ? Map.of("state", "concluded", "completion", completion)
                : pending != null
                    ? Map.of("state", "finalizing", "finalization", pending)
                    : Map.of("state", "not_started"));
        return;
      }
      if (!"POST".equals(exchange.getRequestMethod())
          || !"application/json".equals(exchange.getRequestHeaders().getFirst("Content-Type"))) {
        reply(exchange, 400, Map.of("code", "invalid"));
        return;
      }
      var body = json.readTree(exchange.getRequestBody());
      if ("acquire".equals(action)) {
        acquire(exchange, UUID.fromString(body.path("attempt_id").asText()));
        return;
      }
      var proof = body.has("lease") ? body.path("lease") : body;
      if (lease == null
          || expired
          || !lease.token().toString().equals(proof.path("token").asText())
          || lease.version() != proof.path("version").asLong()) {
        if ("renew".equals(action)) {
          lostRenewal.countDown();
        }
        reply(exchange, 409, Map.of("code", "reservation_lost"));
        return;
      }
      switch (action) {
        case "renew" -> {
          renewed.incrementAndGet();
          lease = new Lease(lease.token(), lease.version(), Instant.now().plusSeconds(60));
          reply(exchange, 200, lease);
        }
        case "release" -> {
          expired = true;
          exchange.sendResponseHeaders(204, -1);
        }
        case "finalization" -> {
          pending =
              new Finalization(
                  UUID.randomUUID(),
                  body.path("temporary_key").asText(),
                  body.path("temporary_version").asText(),
                  pdf(body));
          staged.incrementAndGet();
          reply(exchange, 200, pending);
        }
        case "ready" -> {
          if (pending == null
              || !pending.pdf().equals(pdf(body))
              || !pending
                  .finalizationId()
                  .toString()
                  .equals(body.path("finalization_id").asText())) {
            reply(exchange, 409, Map.of("code", "state_conflict"));
          } else {
            completion =
                new Completion(
                    UUID.randomUUID(),
                    "ready",
                    pending.finalizationId(),
                    body.path("definitive_version").asText(),
                    pending.pdf(),
                    null);
            authorized.incrementAndGet();
            reply(exchange, 200, completion);
          }
        }
        case "failed" -> {
          failed.incrementAndGet();
          if (pending != null) {
            reply(exchange, 409, Map.of("code", "finalization_started"));
          } else if (body.path("delivery_count").asInt() < 2) {
            reply(exchange, 409, Map.of("code", "not_last_delivery"));
          } else {
            completion =
                new Completion(
                    UUID.randomUUID(), "failed", null, null, null, body.path("error").asText());
            reply(exchange, 200, completion);
          }
        }
        default -> reply(exchange, 404, Map.of("code", "unknown_report"));
      }
    }
  }

  private Pdf pdf(JsonNode body) throws IOException {
    return json.treeToValue(body.path("pdf"), Pdf.class);
  }

  private void acquire(HttpExchange exchange, UUID requested) throws IOException {
    if (occupiedAt != 0 && nextAcquireAt == 0 && !requested.equals(attempt)) {
      nextAcquireAt = System.nanoTime();
    }
    if (completion != null) {
      reply(exchange, 200, Map.of("state", "concluded", "completion", completion));
    } else if (lease != null && !expired && !requested.equals(attempt)) {
      if (occupiedAt == 0) {
        occupiedAt = System.nanoTime();
      }
      exchange.getResponseHeaders().set("Retry-After", "1");
      reply(
          exchange,
          409,
          Map.of("code", "reservation_occupied", "expires_at", lease.expiresAt().toString()));
      occupied.countDown();
    } else {
      if (lease == null || expired) {
        lease =
            new Lease(
                UUID.randomUUID(),
                lease == null ? 1 : lease.version() + 1,
                Instant.now().plusSeconds(60));
        expired = false;
        attempt = requested;
      }
      reply(
          exchange,
          200,
          pending == null
              ? Map.of("state", "granted", "lease", lease)
              : Map.of("state", "granted", "lease", lease, "finalization", pending));
    }
  }

  private void reply(HttpExchange exchange, int status, Object body) throws IOException {
    byte[] bytes = json.writeValueAsBytes(body);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
  }
}
