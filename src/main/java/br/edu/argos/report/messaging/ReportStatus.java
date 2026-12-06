package br.edu.argos.report.messaging;

import br.edu.argos.report.backend.ReportReservationClient.Pdf;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReportStatus(
    UUID reportId,
    String status,
    String storageKey,
    String sha256,
    Integer pages,
    String error,
    @JsonIgnore UUID receipt) {
  public static ReportStatus processing(UUID id) {
    return new ReportStatus(id, "processing", null, null, null, null, null);
  }

  public static ReportStatus ready(UUID id, ReportProcessor.StoredReport stored) {
    return new ReportStatus(
        id, "ready", stored.storageKey(), stored.sha256(), stored.pages(), null, null);
  }

  public static ReportStatus authorizedReady(UUID id, Pdf pdf, UUID receipt) {
    return new ReportStatus(
        id, "ready", pdf.storageKey(), pdf.sha256(), pdf.pages(), null, receipt);
  }

  public static ReportStatus authorizedFailed(UUID id, String error, UUID receipt) {
    return new ReportStatus(id, "failed", null, null, null, error, receipt);
  }

  public static ReportStatus failed(UUID id) {
    return new ReportStatus(
        id, "failed", null, null, null, "Não foi possível gerar o relatório.", null);
  }
}
