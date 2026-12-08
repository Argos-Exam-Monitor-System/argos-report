package br.edu.argos.report.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/** Métricas por execução do processador, nunca por report_id ou por participante. */
public final class ReportMetrics {
  private final MeterRegistry registry;
  private final Map<String, Measurements> types;

  private record Measurements(
      Counter generated,
      Counter stored,
      Counter failures,
      DistributionSummary size,
      Timer successDuration,
      Timer failureDuration) {}

  public ReportMetrics(MeterRegistry registry) {
    this.registry = Objects.requireNonNull(registry);
    types = Map.of("general", register("general"), "individual", register("individual"));
  }

  private Measurements register(String type) {
    return new Measurements(
        Counter.builder("argos.reports.generated")
            .description("Finalizations authorized as ready by the API")
            .tag("type", type)
            .register(registry),
        Counter.builder("argos.reports.stored")
            .description("Successful PDF storage operations")
            .tag("type", type)
            .register(registry),
        Counter.builder("argos.reports.processing.failures")
            .description("Failed processor attempts, including open circuit rejections")
            .tag("type", type)
            .register(registry),
        DistributionSummary.builder("argos.reports.pdf.size")
            .baseUnit("bytes")
            .description("Size of finalized PDFs")
            .tag("type", type)
            .serviceLevelObjectives(32768, 131072, 524288, 2097152, 8388608, 33554432)
            .register(registry),
        duration(type, "success"),
        duration(type, "failure"));
  }

  private Timer duration(String type, String outcome) {
    return Timer.builder("argos.reports.generation")
        .description("Duration of report generation attempts")
        .tags("type", type, "outcome", outcome)
        .serviceLevelObjectives(
            Duration.ofMillis(100),
            Duration.ofMillis(250),
            Duration.ofMillis(500),
            Duration.ofSeconds(1),
            Duration.ofSeconds(2),
            Duration.ofSeconds(5),
            Duration.ofSeconds(10),
            Duration.ofSeconds(30),
            Duration.ofMinutes(1))
        .register(registry);
  }

  public Timer.Sample start() {
    return Timer.start(registry);
  }

  public void stored(String type, int bytes) {
    stored(type);
    types.get(type).size().record(bytes);
  }

  public void stored(String type) {
    types.get(type).stored().increment();
  }

  /** A resumed finalization can authorize ready without rendering another PDF. */
  public void generated(String type, long bytes, Long renderNanos) {
    var measurements = types.get(type);
    measurements.generated().increment();
    measurements.size().record(bytes);
    if (renderNanos != null) {
      measurements.successDuration().record(renderNanos, TimeUnit.NANOSECONDS);
    }
  }

  public void failed(String type) {
    types.get(type).failures().increment();
  }

  public void finished(String type, Timer.Sample sample, boolean success) {
    var measurements = types.get(type);
    sample.stop(success ? measurements.successDuration() : measurements.failureDuration());
  }
}
