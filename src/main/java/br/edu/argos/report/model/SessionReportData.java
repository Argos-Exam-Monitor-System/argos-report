package br.edu.argos.report.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Dados do relatório geral conforme o contrato interno da T51. */
public record SessionReportData(
    ReportSession session, List<ReportParticipant> participants, List<ReportAlert> alerts) {

  public record UserRef(UUID id, String name) {}

  public record ReportSession(
      UUID id,
      String title,
      String classGroup,
      String description,
      UserRef teacher,
      Instant createdAt,
      Instant startedAt,
      Instant endedAt,
      Instant deadline,
      String closureType) {}

  public record ReportParticipant(
      UUID participantId,
      UUID participationId,
      String registration,
      String name,
      String status,
      boolean lateEntry,
      Instant joinedAt,
      Instant leftAt,
      List<ReportComputer> computers) {}

  public record ReportComputer(
      UUID computerId, String hostname, UUID connectionId, Instant joinedAt, Instant endedAt) {}

  public record ReportAlert(
      UUID eventId,
      UUID participantId,
      UUID participationId,
      UUID connectionId,
      String origin,
      String type,
      String blacklistItem,
      Instant occurredAt,
      Instant reviewedAt,
      UUID reviewedBy,
      ReportEvidence evidence) {}

  public record ReportEvidence(UUID evidenceId, String storageKey, String sha256, String status) {
    public boolean available() {
      return "received".equals(status) || "received_late".equals(status);
    }
  }
}
