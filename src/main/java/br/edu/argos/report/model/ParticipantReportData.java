package br.edu.argos.report.model;

import br.edu.argos.report.model.SessionReportData.ReportAlert;
import br.edu.argos.report.model.SessionReportData.ReportEvidence;
import br.edu.argos.report.model.SessionReportData.ReportParticipant;
import br.edu.argos.report.model.SessionReportData.ReportSession;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Resposta individual da T51; a timeline pertence ao participant desta resposta. */
public record ParticipantReportData(
    ReportSession session,
    ReportParticipant participant,
    List<ReportAlert> alerts,
    List<TimelineEntry> timeline) {
  public record TimelineEntry(
      UUID eventId,
      String origin,
      String type,
      String classification,
      String blacklistItem,
      Instant occurredAt,
      Instant receivedAt,
      Map<String, Object> data,
      ReportEvidence evidence) {}
}
