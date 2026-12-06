package br.edu.argos.report.backend;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/** A API key não faz parte do record nem do seu toString. */
public record ReportApiConfiguration(URI baseUrl, Duration connectTimeout, Duration readTimeout) {
  public ReportApiConfiguration {
    Objects.requireNonNull(baseUrl);
    if (!("http".equals(baseUrl.getScheme()) || "https".equals(baseUrl.getScheme()))
        || baseUrl.getHost() == null
        || baseUrl.getUserInfo() != null
        || baseUrl.getQuery() != null
        || baseUrl.getFragment() != null
        || !(baseUrl.getPath().isEmpty() || "/".equals(baseUrl.getPath()))) {
      throw new IllegalArgumentException("URL base da T51 deve conter somente a origem HTTP/HTTPS");
    }
    positive(connectTimeout);
    positive(readTimeout);
  }

  public static ReportDataClient openFromEnvironment() {
    return open(System.getenv());
  }

  public static ReportDataClient open(Map<String, String> environment) {
    try {
      var configuration =
          new ReportApiConfiguration(
              URI.create(required(environment, "REPORT_API_BASE_URL")),
              Duration.ofMillis(
                  Long.parseLong(required(environment, "REPORT_API_CONNECT_TIMEOUT_MS"))),
              Duration.ofMillis(
                  Long.parseLong(required(environment, "REPORT_API_READ_TIMEOUT_MS"))));
      return new ReportDataClient(configuration, required(environment, "REPORT_API_KEY"));
    } catch (IllegalArgumentException invalid) {
      // Não propagar valores de configuração presentes na mensagem da exceção original.
      throw new IllegalArgumentException("Configuração externa da T51 inválida ou incompleta");
    }
  }

  private static String required(Map<String, String> environment, String name) {
    String value = environment.get(name);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Configuração obrigatória ausente");
    }
    return value;
  }

  private static void positive(Duration timeout) {
    if (timeout == null || timeout.isNegative() || timeout.isZero() || timeout.toMillis() < 1) {
      throw new IllegalArgumentException("Timeout deve ser positivo em milissegundos");
    }
  }
}
