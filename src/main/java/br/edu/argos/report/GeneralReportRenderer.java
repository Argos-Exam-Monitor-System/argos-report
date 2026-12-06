package br.edu.argos.report;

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
    List<Map<String, ?>> rows = new ArrayList<>();
    if (participants.isEmpty()) {
      rows.add(
          Map.of(
              "section",
              "participants",
              "kind",
              "empty",
              "text",
              "Nenhum participante registrado"));
    }
    for (var participant : participants.values()) {
      int count = alerts.getOrDefault(participant.participationId(), List.of()).size();
      rows.add(
          Map.of(
              "section",
              "participants",
              "kind",
              "participant",
              "name",
              participant.name(),
              "registration",
              participant.registration(),
              "joined",
              time(participant.joinedAt()),
              "left",
              time(participant.leftAt()),
              "count",
              count == 0 ? "0" : Integer.toString(count)));
    }
    if (data.alerts().isEmpty()) {
      rows.add(
          Map.of(
              "section",
              "alerts",
              "kind",
              "empty",
              "text",
              "Nenhum alerta registrado nesta sessão"));
    }
    int captures = 0;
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
        var row = new HashMap<String, Object>();
        row.put("section", "alerts");
        row.put("kind", "alert");
        row.put("group", participant.participationId().toString());
        row.put("participant", participant.name() + " · Matrícula " + participant.registration());
        row.put(
            "name",
            ReportFormatting.eventLabel(alert.type()) + " · " + time(alert.occurredAt()) + " UTC");
        row.put("text", ReportFormatting.alertDetails(alert.blacklistItem(), alert.reviewedAt()));
        row.put("image", ReportFormatting.capture(image));
        row.put("evidence", ReportFormatting.captureLabel(evidence));
        row.put(
            "audit",
            "Evento: "
                + alert.eventId()
                + " · "
                + alert.type()
                + "\nParticipação: "
                + alert.participationId()
                + (evidence == null ? "" : " · Captura: " + evidence.evidenceId()));
        rows.add(row);
      }
    }
    String summary =
        ReportFormatting.quantity(participants.size(), "participante", "participantes")
            + "   ·   "
            + ReportFormatting.quantity(data.alerts().size(), "alerta", "alertas")
            + "   ·   "
            + ReportFormatting.quantity(captures, "captura disponível", "capturas disponíveis");
    return ReportFormatting.pdf("general-report", data.session(), summary, null, rows);
  }
}
