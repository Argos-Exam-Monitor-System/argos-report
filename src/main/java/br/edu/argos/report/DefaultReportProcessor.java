package br.edu.argos.report;

import br.edu.argos.report.backend.ReportDataClient;
import br.edu.argos.report.messaging.ReportProcessor;
import br.edu.argos.report.messaging.ReportRequest;
import br.edu.argos.report.messaging.ReservedReportGeneration.CheckLease;
import br.edu.argos.report.metrics.ReportMetrics;
import br.edu.argos.report.storage.S3ReportStorage;
import io.micrometer.core.instrument.Metrics;
import java.util.Objects;

/** Consulta dados, resolve imagens, renderiza e persiste relatórios. */
public final class DefaultReportProcessor implements ReportProcessor {
  private final ReportDataClient dataClient;
  private final S3ReportStorage storage;
  private final ReportMetrics metrics;
  private final GeneralReportRenderer general = new GeneralReportRenderer();
  private final IndividualReportRenderer individual = new IndividualReportRenderer();

  /** Os clientes são compartilhados e seu ciclo de vida pertence ao chamador. */
  public DefaultReportProcessor(ReportDataClient dataClient, S3ReportStorage storage) {
    this(dataClient, storage, new ReportMetrics(Metrics.globalRegistry));
  }

  public DefaultReportProcessor(
      ReportDataClient dataClient, S3ReportStorage storage, ReportMetrics metrics) {
    this.dataClient = Objects.requireNonNull(dataClient);
    this.storage = Objects.requireNonNull(storage);
    this.metrics = Objects.requireNonNull(metrics);
  }

  @Override
  public StoredReport generateAndStore(ReportRequest request) throws Exception {
    Objects.requireNonNull(request);
    var sample = metrics.start();
    boolean success = false;
    try {
      byte[] pdf = renderPdf(request, () -> {});
      var stored = storage.storePdf(request.sessionId(), request.reportId(), pdf);
      metrics.stored(request.type(), pdf.length);
      success = true;
      return stored;
    } catch (Exception failure) {
      metrics.failed(request.type());
      throw failure;
    } finally {
      metrics.finished(request.type(), sample, success);
    }
  }

  public byte[] renderPdf(ReportRequest request, CheckLease check) throws Exception {
    check.verify();
    return switch (request.type()) {
      case "general" -> {
        var data = dataClient.sessionReport(request.sessionId());
        check.verify();
        var images =
            storage.resolveImages(data.alerts().stream().map(alert -> alert.evidence()).toList());
        check.verify();
        yield general.render(data, images);
      }
      case "individual" -> {
        var data = dataClient.participantReport(request.sessionId(), request.participationId());
        check.verify();
        var images =
            storage.resolveImages(data.timeline().stream().map(event -> event.evidence()).toList());
        check.verify();
        yield individual.render(request.participationId(), data, images);
      }
      default -> throw new IllegalArgumentException("Tipo de relatório inválido");
    };
  }
}
