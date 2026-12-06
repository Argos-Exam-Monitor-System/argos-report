package br.edu.argos.report.backend;

import br.edu.argos.report.model.ParticipantReportData;
import br.edu.argos.report.model.SessionReportData;
import br.edu.argos.report.resilience.ReportCircuits;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.IOException;
import java.util.Objects;
import java.util.UUID;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.Timeout;
import org.springframework.http.MediaType;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Cliente restrito às rotas de relatório; nenhuma URL arbitrária é aceita por chamada. */
public final class ReportDataClient implements AutoCloseable {
  private static final String SESSIONS = "/api/v1/internal/sessions/";
  private final CloseableHttpClient transport;
  private final RestClient client;
  private final ReportApiConfiguration configuration;
  private final String apiKey;
  private final JsonMapper json;
  private final CircuitBreaker circuit;

  public ReportDataClient(ReportApiConfiguration configuration, String apiKey) {
    this(configuration, apiKey, ReportCircuits.api());
  }

  public ReportDataClient(
      ReportApiConfiguration configuration, String apiKey, CircuitBreaker circuit) {
    this.circuit = Objects.requireNonNull(circuit);
    this.configuration = Objects.requireNonNull(configuration);
    if (apiKey == null || apiKey.isBlank() || apiKey.chars().anyMatch(c -> c < 32 || c == 127)) {
      throw new IllegalArgumentException("API key da T51 inválida");
    }
    this.apiKey = apiKey;
    var connect = Timeout.ofMilliseconds(configuration.connectTimeout().toMillis());
    var read = Timeout.ofMilliseconds(configuration.readTimeout().toMillis());
    var connections =
        PoolingHttpClientConnectionManagerBuilder.create()
            .setDefaultConnectionConfig(
                ConnectionConfig.custom().setConnectTimeout(connect).setSocketTimeout(read).build())
            .build();
    transport =
        HttpClients.custom()
            .setConnectionManager(connections)
            .setDefaultRequestConfig(
                RequestConfig.custom()
                    .setResponseTimeout(read)
                    .setConnectionRequestTimeout(connect)
                    .build())
            .disableAutomaticRetries()
            .disableRedirectHandling()
            .disableCookieManagement()
            .build();
    client =
        RestClient.builder()
            .requestFactory(new HttpComponentsClientHttpRequestFactory(transport))
            .build();
    json =
        JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    for (var shape :
        new CoercionInputShape[] {
          CoercionInputShape.Integer, CoercionInputShape.Float, CoercionInputShape.Boolean
        }) {
      json.coercionConfigFor(LogicalType.Textual).setCoercion(shape, CoercionAction.Fail);
    }
  }

  public SessionReportData sessionReport(UUID sessionId) {
    Objects.requireNonNull(sessionId);
    return circuit.executeSupplier(
        () -> {
          var data = get(SESSIONS + sessionId + "/report-data", SessionReportData.class);
          ReportDataValidation.session(data, sessionId);
          return data;
        });
  }

  public ParticipantReportData participantReport(UUID sessionId, UUID participationId) {
    Objects.requireNonNull(sessionId);
    Objects.requireNonNull(participationId);
    return circuit.executeSupplier(
        () -> {
          var data =
              get(
                  SESSIONS + sessionId + "/participations/" + participationId + "/report-data",
                  ParticipantReportData.class);
          ReportDataValidation.participant(data, sessionId, participationId);
          return data;
        });
  }

  private <T> T get(String path, Class<T> type) {
    try {
      return client
          .get()
          .uri(configuration.baseUrl().resolve(path))
          .header("X-API-Key", apiKey)
          .accept(MediaType.APPLICATION_JSON)
          .exchange(
              (request, response) -> {
                int status = response.getStatusCode().value();
                if (status != 200) {
                  throw statusFailure(status);
                }
                var contentType = response.getHeaders().getContentType();
                if (contentType == null
                    || !MediaType.APPLICATION_JSON.isCompatibleWith(contentType)) {
                  throw new ReportDataException(ReportDataException.Kind.CONTRACT, status);
                }
                try {
                  var tree = json.readTree(response.getBody());
                  ReportDataValidation.structure(tree, type == ParticipantReportData.class);
                  return json.treeToValue(tree, type);
                } catch (JsonProcessingException invalid) {
                  throw new ReportDataException(ReportDataException.Kind.CONTRACT, status);
                }
              });
    } catch (ReportDataException classified) {
      throw classified;
    } catch (ResourceAccessException transportFailure) {
      throw new ReportDataException(ReportDataException.Kind.TRANSIENT, null);
    } catch (RestClientException | IllegalArgumentException invalid) {
      throw new ReportDataException(ReportDataException.Kind.CONTRACT, null);
    }
  }

  private static ReportDataException statusFailure(int status) {
    var kind =
        switch (status) {
          case 401, 403 -> ReportDataException.Kind.AUTHORIZATION;
          case 404 -> ReportDataException.Kind.NOT_FOUND;
          case 408, 429 -> ReportDataException.Kind.TRANSIENT;
          default ->
              status >= 500
                  ? ReportDataException.Kind.TRANSIENT
                  : ReportDataException.Kind.CONTRACT;
        };
    return new ReportDataException(kind, status);
  }

  @Override
  public void close() throws IOException {
    transport.close();
  }
}
