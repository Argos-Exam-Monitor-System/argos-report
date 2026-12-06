package br.edu.argos.report.messaging;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReportRequest(
    UUID reportId,
    UUID sessionId,
    UUID participationId,
    String type,
    UUID requestedBy,
    Instant requestedAt) {
  public ReportRequest {
    Objects.requireNonNull(reportId);
    Objects.requireNonNull(sessionId);
    Objects.requireNonNull(requestedBy);
    Objects.requireNonNull(requestedAt);
    if (!"general".equals(type) && !"individual".equals(type)) {
      throw new IllegalArgumentException("Tipo de relatório inválido");
    }
    if ("individual".equals(type) != (participationId != null)) {
      throw new IllegalArgumentException("Participação incompatível com o tipo");
    }
  }
}
