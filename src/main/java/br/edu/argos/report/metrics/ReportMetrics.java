package br.edu.argos.report.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.Map;
import java.util.Objects;

/** Métricas por execução do processador, nunca por report_id ou por participante. */
public final class ReportMetrics {
  private final MeterRegistry registry;
  private final Map<String, Measurements> types;

  private record Measurements(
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
        Counter.builder("argos.reports.stored")
            .description("PDFs successfully persisted")
            .tag("type", type)
            .register(registry),
        Counter.builder("argos.reports.processing.failures")
            .description("Failed processor attempts, including open circuit rejections")
            .tag("type", type)
            .register(registry),
        DistributionSummary.builder("argos.reports.pdf.size")
            .baseUnit("bytes")
            .description("Size of successfully persisted PDFs")
            .tag("type", type)
            .register(registry),
        duration(type, "success"),
        duration(type, "failure"));
  }

  private Timer duration(String type, String outcome) {
    return Timer.builder("argos.reports.generation")
        .description("Processor attempt duration, from API lookup through PDF upload")
        .tags("type", type, "outcome", outcome)
        .register(registry);
  }

  public Timer.Sample start() {
    return Timer.start(registry);
  }

  public void stored(String type, int bytes) {
    types.get(type).stored().increment();
    types.get(type).size().record(bytes);
  }

  public void failed(String type) {
    types.get(type).failures().increment();
  }

  public void finished(String type, Timer.Sample sample, boolean success) {
    var measurements = types.get(type);
    sample.stop(success ? measurements.successDuration() : measurements.failureDuration());
  }
}
