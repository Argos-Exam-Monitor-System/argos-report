package br.edu.argos.report.resilience;

import br.edu.argos.report.backend.ReportDataException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import java.io.IOException;
import java.time.Duration;
import java.util.function.Predicate;
import software.amazon.awssdk.core.exception.ApiCallAttemptTimeoutException;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** Circuitos por dependência, sem Retry ou TimeLimiter. Compartilhar por cliente/instância. */
public final class ReportCircuits {
  private ReportCircuits() {}

  public static CircuitBreaker api() {
    return api(defaults());
  }

  public static CircuitBreaker minio() {
    return minio(defaults());
  }

  public static CircuitBreaker api(CircuitBreakerConfig settings) {
    return create(
        "report-api",
        settings,
        error ->
            error instanceof ReportDataException failure
                && failure.kind() == ReportDataException.Kind.TRANSIENT);
  }

  public static CircuitBreaker minio(CircuitBreakerConfig settings) {
    return create("report-minio", settings, ReportCircuits::minioUnavailable);
  }

  private static CircuitBreakerConfig defaults() {
    return CircuitBreakerConfig.custom()
        .slidingWindowSize(10)
        .minimumNumberOfCalls(5)
        .failureRateThreshold(50)
        .waitDurationInOpenState(Duration.ofSeconds(30))
        .permittedNumberOfCallsInHalfOpenState(2)
        .build();
  }

  private static CircuitBreaker create(
      String name, CircuitBreakerConfig settings, Predicate<Throwable> unavailable) {
    return CircuitBreaker.of(
        name,
        CircuitBreakerConfig.from(settings)
            .recordException(unavailable)
            .ignoreException(unavailable.negate())
            // Uma chamada lenta bem-sucedida não é sinal de indisponibilidade.
            .slowCallRateThreshold(100)
            .slowCallDurationThreshold(Duration.ofNanos(Long.MAX_VALUE))
            .build());
  }

  private static boolean minioUnavailable(Throwable error) {
    if (error instanceof S3Exception failure) {
      int status = failure.statusCode();
      return status >= 500 || status == 408 || status == 429;
    }
    if (error instanceof ApiCallTimeoutException
        || error instanceof ApiCallAttemptTimeoutException) {
      return true;
    }
    if (error instanceof SdkClientException) {
      for (Throwable cause = error.getCause(); cause != null; cause = cause.getCause()) {
        if (cause instanceof IOException) {
          return true;
        }
      }
    }
    return false;
  }
}
