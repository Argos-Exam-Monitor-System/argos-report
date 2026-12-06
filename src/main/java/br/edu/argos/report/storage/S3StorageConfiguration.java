package br.edu.argos.report.storage;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/** Configuração externa; não usa credenciais root nem a cadeia de credenciais da máquina. */
public record S3StorageConfiguration(
    URI endpoint, Region region, String evidenceBucket, String reportsBucket) {
  public S3StorageConfiguration {
    Objects.requireNonNull(endpoint);
    Objects.requireNonNull(region);
    if (!("http".equals(endpoint.getScheme()) || "https".equals(endpoint.getScheme()))
        || endpoint.getHost() == null
        || endpoint.getUserInfo() != null) {
      throw new IllegalArgumentException("Endpoint S3 inválido");
    }
    if (evidenceBucket == null
        || evidenceBucket.isBlank()
        || reportsBucket == null
        || reportsBucket.isBlank()
        || evidenceBucket.equals(reportsBucket)) {
      throw new IllegalArgumentException("Buckets S3 inválidos");
    }
  }

  public static S3ReportStorage openFromEnvironment() {
    return open(System.getenv());
  }

  /** Permite fornecer configuração externa sem registrar segredos em objetos de configuração. */
  public static S3ReportStorage open(Map<String, String> environment) {
    var settings =
        new S3StorageConfiguration(
            URI.create(required(environment, "MINIO_ENDPOINT")),
            Region.of(required(environment, "MINIO_REGION")),
            required(environment, "MINIO_EVIDENCE_BUCKET"),
            required(environment, "MINIO_REPORTS_BUCKET"));
    var credentials =
        StaticCredentialsProvider.create(
            AwsBasicCredentials.create(
                required(environment, "MINIO_RELATORIOS_ACCESS_KEY"),
                required(environment, "MINIO_RELATORIOS_SECRET_KEY")));
    return new S3ReportStorage(settings.createClient(credentials), settings);
  }

  public S3Client createClient(
      AwsCredentialsProvider credentials, ExecutionInterceptor... interceptors) {
    return S3Client.builder()
        .endpointOverride(endpoint)
        .region(region)
        .forcePathStyle(true)
        .credentialsProvider(credentials)
        .overrideConfiguration(
            config -> {
              for (var interceptor : interceptors) {
                config.addExecutionInterceptor(interceptor);
              }
              config
                  .apiCallTimeout(Duration.ofSeconds(30))
                  .apiCallAttemptTimeout(Duration.ofSeconds(10))
                  .retryStrategy(
                      software.amazon.awssdk.retries.StandardRetryStrategy.builder()
                          .maxAttempts(1)
                          .build());
            })
        .build();
  }

  private static String required(Map<String, String> environment, String name) {
    String value = environment.get(name);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Configuração obrigatória ausente: " + name);
    }
    return value;
  }
}
