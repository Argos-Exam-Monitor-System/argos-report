package br.edu.argos.report.backend;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class ReportReservationClient implements AutoCloseable {
  public static final String KEY_ENV = "ARGOS_REPORT_RESERVATION_API_KEY";
  private final ReportApiConfiguration configuration;
  private final String apiKey;
  private final HttpClient transport;
  private final JsonMapper json =
      JsonMapper.builder()
          .addModule(new JavaTimeModule())
          .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
          .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
          .build();

  public ReportReservationClient(
      ReportApiConfiguration configuration, Map<String, String> environment) {
    this.configuration = Objects.requireNonNull(configuration);
    var origin = configuration.baseUrl();
    if ("http".equals(origin.getScheme())
        && !List.of("localhost", "127.0.0.1", "[::1]").contains(origin.getHost())) {
      throw new IllegalArgumentException("A API de reserva exige HTTPS fora de loopback");
    }
    apiKey = environment.get(KEY_ENV);
    if (apiKey == null || apiKey.isBlank() || apiKey.chars().anyMatch(c -> c < 32 || c >= 127)) {
      throw new IllegalArgumentException("Chave da API de reserva ausente ou inválida");
    }
    transport = HttpClient.newBuilder().connectTimeout(configuration.connectTimeout()).build();
  }

  public Acquisition acquire(UUID reportId, UUID attempt) throws InterruptedException {
    return call(reportId, "acquire", Map.of("attempt_id", attempt), Acquisition.class);
  }

  public Lease renew(UUID reportId, Lease lease) throws InterruptedException {
    return call(reportId, "renew", lease.proof(), Lease.class);
  }

  public void release(UUID reportId, Lease lease) throws InterruptedException {
    call(reportId, "release", lease.proof(), Void.class);
  }

  public Acquisition inspect(UUID reportId) throws InterruptedException {
    return call(reportId, "finalization", null, Acquisition.class);
  }

  public Finalization start(UUID reportId, Lease lease, String key, String version, Pdf pdf)
      throws InterruptedException {
    return call(
        reportId,
        "finalization",
        Map.of(
            "lease", lease.proof(), "temporary_key", key, "temporary_version", version, "pdf", pdf),
        Finalization.class);
  }

  public Completion ready(UUID reportId, Lease lease, Finalization pending, String version)
      throws InterruptedException {
    return call(
        reportId,
        "ready",
        Map.of(
            "lease",
            lease.proof(),
            "finalization_id",
            pending.finalizationId(),
            "definitive_version",
            version,
            "pdf",
            pending.pdf()),
        Completion.class);
  }

  public Completion failed(UUID reportId, Lease lease, int count, String error)
      throws InterruptedException {
    return call(
        reportId,
        "failed",
        Map.of("lease", lease.proof(), "delivery_count", count, "error", error),
        Completion.class);
  }

  private <T> T call(UUID reportId, String action, Map<String, ?> body, Class<T> result)
      throws InterruptedException {
    var request =
        HttpRequest.newBuilder(
                configuration
                    .baseUrl()
                    .resolve(
                        "/api/v1/internal/reports/"
                            + Objects.requireNonNull(reportId)
                            + "/generation-reservation/"
                            + action))
            .timeout(configuration.readTimeout())
            .header("X-API-Key", apiKey)
            .header("Accept", "application/json");
    try {
      if (body == null) {
        request.GET();
      } else {
        request
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
      }
      var response = transport.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
      if (response.statusCode() == (result == Void.class ? 204 : 200)) {
        return result == Void.class
            ? null
            : Objects.requireNonNull(json.readValue(response.body(), result));
      }
      if (response.statusCode() == 409) {
        String code = json.readTree(response.body()).path("code").asText();
        Duration delay =
            "reservation_occupied".equals(code)
                ? Duration.ofSeconds(
                    Long.parseLong(response.headers().firstValue("Retry-After").orElse("")))
                : Duration.ZERO;
        if (delay.isNegative()) {
          throw new IllegalArgumentException("Retry-After negativo");
        }
        throw new Rejected(code, delay);
      }
      if (response.statusCode() >= 500) {
        throw new Unavailable("HTTP " + response.statusCode() + " na API de reserva");
      }
      throw new Rejected("http_" + response.statusCode(), Duration.ZERO);
    } catch (IOException | IllegalArgumentException invalid) {
      throw new Unavailable("Falha de transporte ou resposta inválida da API de reserva");
    }
  }

  @Override
  public void close() {
    transport.close();
  }

  public record Lease(UUID token, long version, Instant expiresAt) {
    public Lease {
      Objects.requireNonNull(token);
      Objects.requireNonNull(expiresAt);
      if (version < 1) {
        throw new IllegalArgumentException("Versão da concessão inválida");
      }
    }

    private Map<String, ?> proof() {
      return Map.of("token", token, "version", version);
    }
  }

  public record Acquisition(
      String state, Lease lease, Finalization finalization, Completion completion) {}

  public record Pdf(String storageKey, String sha256, long size, int pages) {
    public Pdf {
      if (storageKey == null
          || sha256 == null
          || !sha256.matches("[a-f0-9]{64}")
          || size < 1
          || pages < 1) {
        throw new IllegalArgumentException("Metadados de PDF inválidos");
      }
    }
  }

  public record Finalization(
      UUID finalizationId, String temporaryKey, String temporaryVersion, Pdf pdf) {
    public Finalization {
      Objects.requireNonNull(finalizationId);
      Objects.requireNonNull(pdf);
      if (temporaryKey == null || !temporaryKey.startsWith("tmp/")) {
        throw new IllegalArgumentException("Chave temporária inválida");
      }
      requireVersion(temporaryVersion);
    }
  }

  public record Completion(
      UUID receipt,
      String status,
      UUID finalizationId,
      String definitiveVersion,
      Pdf pdf,
      String error) {
    public Completion {
      Objects.requireNonNull(receipt);
      switch (status) {
        case "ready" -> {
          Objects.requireNonNull(finalizationId);
          Objects.requireNonNull(pdf);
          requireVersion(definitiveVersion);
        }
        case "failed" -> {
          if (error == null || error.isBlank()) {
            throw new IllegalArgumentException("Erro de conclusão ausente");
          }
        }
        default -> throw new IllegalArgumentException("Conclusão inválida");
      }
    }
  }

  public static String requireVersion(String version) {
    if (version == null || version.isBlank() || version.equals("null") || version.indexOf(0) >= 0) {
      throw new IllegalArgumentException("Versão do objeto inválida");
    }
    return version;
  }

  public static final class Rejected extends RuntimeException {
    private final String code;
    private final Duration delay;

    private Rejected(String code, Duration delay) {
      super("Operação de reserva rejeitada");
      this.code = code;
      this.delay = delay;
    }

    public boolean is(String expected) {
      return expected.equals(code);
    }

    public Duration delay() {
      return delay;
    }
  }

  public static final class Unavailable extends RuntimeException {
    private Unavailable(String message) {
      super(message);
    }
  }
}
