package br.edu.argos.report.backend;

import br.edu.argos.report.model.ParticipantReportData;
import br.edu.argos.report.model.SessionReportData;
import br.edu.argos.report.model.SessionReportData.ReportAlert;
import br.edu.argos.report.model.SessionReportData.ReportEvidence;
import br.edu.argos.report.model.SessionReportData.ReportParticipant;
import br.edu.argos.report.model.SessionReportData.ReportSession;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Campos obrigatórios e enums do OpenAPI T51, sem alterar os DTOs compartilhados. */
final class ReportDataValidation {
  private static final Set<String> PARTICIPATION =
      Set.of("pending", "approved", "rejected", "ended");
  private static final Set<String> ORIGIN = Set.of("client", "server");
  private static final Set<String> EVIDENCE =
      Set.of("pending", "received", "received_late", "inconsistent", "not_received");

  private ReportDataValidation() {}

  static void structure(JsonNode tree, boolean individual) {
    require(tree != null && tree.isObject());
    dates(tree.path("session"), "created_at", "started_at", "ended_at", "deadline");
    var participants =
        individual ? List.of(tree.path("participant")) : array(tree.path("participants"));
    for (var participant : participants) {
      // boolean primitivo não pode transformar ausência em false silenciosamente.
      require(participant.path("late_entry").isBoolean());
      dates(participant, "joined_at", "left_at");
      for (var computer : array(participant.path("computers"))) {
        dates(computer, "joined_at", "ended_at");
      }
    }
    for (var alert : array(tree.path("alerts"))) {
      dates(alert, "occurred_at", "reviewed_at");
    }
    if (individual) {
      for (var event : array(tree.path("timeline"))) {
        dates(event, "occurred_at", "received_at");
      }
    }
  }

  private static List<JsonNode> array(JsonNode node) {
    require(node.isArray());
    var elements = new java.util.ArrayList<JsonNode>();
    node.forEach(elements::add);
    return elements;
  }

  private static void dates(JsonNode node, String... fields) {
    require(node.isObject());
    for (String field : fields) {
      require(!node.hasNonNull(field) || node.get(field).isTextual());
    }
  }

  static void session(SessionReportData data, UUID sessionId) {
    present(data);
    sessionFields(data.session(), sessionId);
    present(data.participants(), data.alerts());
    var participants = new HashMap<UUID, ReportParticipant>();
    for (var participant : data.participants()) {
      participantFields(participant);
      require(participants.putIfAbsent(participant.participationId(), participant) == null);
    }
    alerts(data.alerts(), participants, sessionId);
  }

  static void participant(ParticipantReportData data, UUID sessionId, UUID participationId) {
    present(data);
    sessionFields(data.session(), sessionId);
    participantFields(data.participant());
    require(participationId.equals(data.participant().participationId()));
    present(data.alerts(), data.timeline());
    alerts(data.alerts(), Map.of(participationId, data.participant()), sessionId);
    for (var event : data.timeline()) {
      present(event);
      present(
          event.eventId(),
          event.origin(),
          event.type(),
          event.classification(),
          event.occurredAt(),
          event.receivedAt(),
          event.data());
      require(ORIGIN.contains(event.origin()));
      require(Set.of("record", "alert").contains(event.classification()));
      evidence(event.evidence(), sessionId, participationId);
    }
  }

  private static void sessionFields(ReportSession session, UUID requested) {
    present(session);
    present(
        session.id(),
        session.title(),
        session.classGroup(),
        session.teacher(),
        session.createdAt(),
        session.deadline());
    present(session.teacher().id(), session.teacher().name());
    require(requested.equals(session.id()));
    require(
        session.closureType() == null
            || Set.of("teacher", "deadline").contains(session.closureType()));
  }

  private static void participantFields(ReportParticipant participant) {
    present(participant);
    present(
        participant.participantId(),
        participant.participationId(),
        participant.registration(),
        participant.name(),
        participant.status(),
        participant.computers());
    require(PARTICIPATION.contains(participant.status()));
    for (var computer : participant.computers()) {
      present(computer);
      present(
          computer.computerId(), computer.connectionId(), computer.hostname(), computer.joinedAt());
    }
  }

  private static void alerts(
      List<ReportAlert> alerts, Map<UUID, ReportParticipant> participants, UUID sessionId) {
    for (var alert : alerts) {
      present(alert);
      present(
          alert.eventId(),
          alert.participantId(),
          alert.participationId(),
          alert.connectionId(),
          alert.origin(),
          alert.type(),
          alert.occurredAt());
      require(ORIGIN.contains(alert.origin()));
      var participant = participants.get(alert.participationId());
      require(participant != null && participant.participantId().equals(alert.participantId()));
      require(
          participant.computers().stream()
              .anyMatch(computer -> computer.connectionId().equals(alert.connectionId())));
      evidence(alert.evidence(), sessionId, alert.participationId());
    }
  }

  private static void evidence(ReportEvidence evidence, UUID sessionId, UUID participationId) {
    if (evidence == null) {
      return;
    }
    present(evidence.evidenceId(), evidence.storageKey(), evidence.sha256(), evidence.status());
    require(EVIDENCE.contains(evidence.status()) && evidence.sha256().matches("[a-fA-F0-9]{64}"));
    require(
        evidence
            .storageKey()
            .equals(
                "sessoes/"
                    + sessionId
                    + "/"
                    + participationId
                    + "/"
                    + evidence.evidenceId()
                    + ".jpg"));
  }

  private static void present(Object... fields) {
    require(Arrays.stream(fields).allMatch(Objects::nonNull));
  }

  private static void require(boolean valid) {
    if (!valid) {
      throw new ReportDataException(ReportDataException.Kind.CONTRACT, 200);
    }
  }
}
