package br.edu.argos.report;

import static br.edu.argos.report.ReportFormatting.plural;
import static br.edu.argos.report.ReportFormatting.row;
import static br.edu.argos.report.ReportFormatting.time;

import br.edu.argos.report.model.SessionReportData;
import br.edu.argos.report.model.SessionReportData.ReportAlert;
import br.edu.argos.report.model.SessionReportData.ReportParticipant;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.sf.jasperreports.engine.JRException;

/** Renderiza dados e imagens já resolvidos, sem acesso à API ou ao armazenamento. */
public final class GeneralReportRenderer {
  public byte[] render(SessionReportData data, Map<String, BufferedImage> images)
      throws JRException, IOException {
    Objects.requireNonNull(data);
    Objects.requireNonNull(images);
    var participants = new LinkedHashMap<UUID, ReportParticipant>();
    for (var participant : data.participants()) {
      if (participant.participationId() == null
          || participant.participantId() == null
          || participants.putIfAbsent(participant.participationId(), participant) != null) {
        throw new IllegalArgumentException("Participação inválida ou duplicada");
      }
    }
    var alerts = new HashMap<UUID, List<ReportAlert>>();
    for (var alert : data.alerts()) {
      var participant = participants.get(alert.participationId());
      if (participant == null || !participant.participantId().equals(alert.participantId())) {
        throw new IllegalArgumentException("Alerta com participação ou participante inconsistente");
      }
      alerts.computeIfAbsent(alert.participationId(), ignored -> new ArrayList<>()).add(alert);
    }
    var session = data.session();
    var day = ReportFormatting.sessionDay(session);
    List<Map<String, ?>> rows = new ArrayList<>();
    if (participants.isEmpty()) {
      var empty = row("participants", "empty");
      empty.put("text", "Nenhum participante registrado");
      empty.put("bookmark1", "Participantes");
      rows.add(empty);
    }
    for (var participant : participants.values()) {
      var row = row("participants", "participant");
      row.put("name", participant.name());
      row.put("registration", participant.registration());
      row.put("joined", time(participant.joinedAt(), day));
      row.put("left", time(participant.leftAt(), day));
      row.put("alertCount", alerts.getOrDefault(participant.participationId(), List.of()).size());
      if (rows.isEmpty()) {
        row.put("bookmark1", "Participantes");
      }
      rows.add(row);
    }
    if (data.alerts().isEmpty()) {
      var empty = row("alerts", "empty");
      empty.put("text", "Nenhum alerta registrado nesta sessão");
      empty.put("bookmark1", "Alertas");
      rows.add(empty);
    }
    var references = new ArrayList<Map<String, ?>>();
    int captures = 0;
    int reference = 0;
    for (var participant : participants.values()) {
      var group = alerts.get(participant.participationId());
      if (group == null) {
        continue;
      }
      group.sort(Comparator.comparing(ReportAlert::occurredAt).thenComparing(ReportAlert::eventId));
      for (var alert : group) {
        var evidence = alert.evidence();
        BufferedImage image = null;
        if (evidence != null && evidence.available()) {
          image = images.get(evidence.storageKey());
          if (image == null) {
            throw new IllegalArgumentException("Imagem de evidência disponível não resolvida");
          }
          captures++;
        }
        reference++;
        var row = row("alerts", "alert");
        row.put("group", participant.participationId().toString());
        row.put("groupTitle", participant.name());
        row.put(
            "groupNote",
            "Matrícula "
                + participant.registration()
                + "  ·  "
                + group.size()
                + " "
                + plural(group.size(), "alerta", "alertas"));
        row.put("time", time(alert.occurredAt(), day));
        row.put("label", ReportFormatting.eventLabel(alert.type()));
        row.put(
            "detail",
            ReportFormatting.lines(
                ReportFormatting.item(alert.blacklistItem()),
                ReportFormatting.reviewed(alert.reviewedAt(), day)));
        row.put("note", ReportFormatting.captureNote(evidence, alert.origin()));
        row.put("image", ReportFormatting.capture(image));
        row.put("ref", "#" + reference);
        row.put("refAnchor", "ref-" + reference);
        if (reference == 1) {
          row.put("bookmark1", "Alertas");
        }
        if (alert == group.getFirst()) {
          row.put("bookmark2", participant.name());
        }
        rows.add(row);

        var audit = row("refs-alerts", "refAlert");
        audit.put("ref", "#" + reference);
        audit.put("refAnchor", "ref-" + reference);
        audit.put("registration", participant.registration());
        audit.put("time", time(alert.occurredAt(), day));
        audit.put("type", alert.type());
        audit.put(
            "ids",
            ReportFormatting.ids(
                "Evento",
                alert.eventId(),
                "Captura",
                evidence == null ? null : evidence.evidenceId()));
        references.add(audit);
      }
    }

    var sessionId = row("refs-ids", "kv");
    sessionId.put("key", "Sessão");
    sessionId.put("value", session.id().toString());
    sessionId.put("bookmark1", "Referências técnicas");
    rows.add(sessionId);
    for (var participant : participants.values()) {
      var audit = row("refs-participations", "refParticipation");
      audit.put("name", participant.name());
      audit.put("registration", participant.registration());
      audit.put("ids", participant.participationId().toString());
      rows.add(audit);
    }
    rows.addAll(references);

    long flagged = participants.keySet().stream().filter(alerts::containsKey).count();
    var header =
        new ReportFormatting.Header(
            "RELATÓRIO GERAL DA SESSÃO",
            session.title(),
            null,
            session.title() + "  ·  Relatório geral da sessão",
            List.of("TURMA", "PROFESSOR", "DATA", "HORÁRIO (UTC)", "ENCERRAMENTO"),
            List.of(
                ReportFormatting.optional(session.classGroup()),
                ReportFormatting.optional(session.teacher().name()),
                ReportFormatting.day(day),
                ReportFormatting.range(session.startedAt(), session.endedAt(), day),
                ReportFormatting.closureLabel(session)),
            List.of(
                Integer.toString(participants.size()),
                Long.toString(flagged),
                Integer.toString(data.alerts().size()),
                Integer.toString(captures)),
            List.of(
                plural(participants.size(), "participante", "participantes"),
                plural(flagged, "participante com alerta", "participantes com alerta"),
                plural(data.alerts().size(), "alerta", "alertas"),
                plural(captures, "captura disponível", "capturas disponíveis")));
    return ReportFormatting.pdf("general-report", header, rows);
  }
}
