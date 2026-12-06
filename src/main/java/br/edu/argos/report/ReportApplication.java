package br.edu.argos.report;

import br.edu.argos.report.metrics.ReportMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class ReportApplication {
  public static void main(String[] args) {
    SpringApplication.run(ReportApplication.class, args);
  }

  @Bean
  ReportMetrics reportMetrics(MeterRegistry registry) {
    return new ReportMetrics(registry);
  }
}
