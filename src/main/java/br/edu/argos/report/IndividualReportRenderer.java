package br.edu.argos.report;

import static br.edu.argos.report.ReportFormatting.optional;
import static br.edu.argos.report.ReportFormatting.time;

import br.edu.argos.report.model.ParticipantReportData;
import br.edu.argos.report.model.ParticipantReportData.TimelineEntry;
import br.edu.argos.report.model.SessionReportData.ReportAlert;
import br.edu.argos.report.model.SessionReportData.ReportComputer;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import net.sf.jasperreports.engine.JRException;

/** PDF de uma participação; recebe somente dados e imagens já resolvidos. */
public final class IndividualReportRenderer {
  public byte[] render(
      UUID requestedParticipation, ParticipantReportData data, Map<String, BufferedImage> images)
      throws IOException, JRException {
    Objects.requireNonNull(requestedParticipation);
    Objects.requireNonNull(images);
    var participant = data.participant();
    if (!requestedParticipation.equals(participant.participationId())) {
      throw new IllegalArgumentException("Resposta de outra participação");
    }
    var alerts = new HashMap<UUID, ReportAlert>();
    var connections = new HashSet<UUID>();
    participant.computers().forEach(computer -> connections.add(computer.connectionId()));
    for (var alert : data.alerts()) {
      if (!requestedParticipation.equals(alert.participationId())
          || !participant.participantId().equals(alert.participantId())
          || !connections.contains(alert.connectionId())
          || alerts.putIfAbsent(alert.eventId(), alert) != null) {
        throw new IllegalArgumentException("Alerta incompatível com a participação");
      }
    }
    List<Map<String, ?>> rows = new ArrayList<>();
    String summary =
        participant.name()
            + "   ·   Matrícula "
            + participant.registration()
            + "\nEntrada: "
            + time(participant.joinedAt())
            + "   ·   Saída: "
            + time(participant.leftAt())
            + "   ·   "
            + ReportFormatting.participationLabel(participant.status())
            + "\n"
            + (data.alerts().isEmpty()
                ? "Nenhum alerta registrado"
                : ReportFormatting.quantity(
                    data.alerts().size(), "alerta registrado", "alertas registrados"));
    for (var computer :
        participant.computers().stream()
            .sorted(Comparator.comparing(ReportComputer::joinedAt))
            .toList()) {
      rows.add(
          Map.of(
              "section",
              "connections",
              "kind",
              "connection",
              "name",
              computer.hostname(),
              "text",
              time(computer.joinedAt()) + " → " + time(computer.endedAt()) + " UTC",
              "audit",
              "Computador: " + computer.computerId() + " · Conexão: " + computer.connectionId()));
    }
    if (participant.computers().isEmpty()) {
      rows.add(
          Map.of("section", "connections", "kind", "empty", "text", "Nenhuma conexão registrada"));
    }
    var seen = new HashSet<UUID>();
    for (var event :
        data.timeline().stream()
            .sorted(
                Comparator.comparing(TimelineEntry::occurredAt)
                    .thenComparing(TimelineEntry::eventId))
            .toList()) {
      if (!seen.add(event.eventId())) {
        throw new IllegalArgumentException("Evento duplicado na linha do tempo");
      }
      var alert = alerts.get(event.eventId());
      boolean isAlert = "alert".equals(event.classification());
      if (isAlert != (alert != null)
          || (alert != null
              && (!Objects.equals(alert.evidence(), event.evidence())
                  || !Objects.equals(alert.occurredAt(), event.occurredAt())
                  || !Objects.equals(alert.type(), event.type())
                  || !Objects.equals(alert.origin(), event.origin())
                  || !Objects.equals(alert.blacklistItem(), event.blacklistItem())))) {
        throw new IllegalArgumentException("Alerta e evento da linha do tempo inconsistentes");
      }
      var evidence = event.evidence();
      BufferedImage image = null;
      if (evidence != null) {
        String prefix = "sessoes/" + data.session().id() + "/" + requestedParticipation + "/";
        if (!Objects.equals(evidence.storageKey(), prefix + evidence.evidenceId() + ".jpg")) {
          throw new IllegalArgumentException("Evidência incompatível com a participação");
        }
        if (evidence.available()) {
          image = images.get(evidence.storageKey());
          if (image == null) {
            throw new IllegalArgumentException("Imagem de evidência disponível não resolvida");
          }
        }
      }
      var row = new HashMap<String, Object>();
      row.put("section", "timeline");
      row.put("kind", isAlert ? "alert" : "event");
      row.put(
          "name",
          (isAlert ? "Alerta · " : "")
              + ReportFormatting.eventLabel(event.type())
              + " · "
              + time(event.occurredAt())
              + " UTC");
      row.put(
          "text",
          ReportFormatting.alertDetails(
              event.blacklistItem(), alert == null ? null : alert.reviewedAt()));
      row.put(
          "audit",
          "Evento: "
              + event.eventId()
              + " · "
              + event.type()
              + (evidence == null ? "" : "\nCaptura: " + evidence.evidenceId()));
      row.put(
          "evidence", isAlert || evidence != null ? ReportFormatting.captureLabel(evidence) : "");
      row.put("image", ReportFormatting.capture(image));
      row.put(
          "technical",
          "Origem: "
              + ("server".equals(event.origin()) ? "Servidor" : "Cliente")
              + " · Recebido em "
              + time(event.receivedAt())
              + " UTC"
              + (event.data().isEmpty() ? "" : "\nDados: " + observedData(event.data())));
      rows.add(row);
    }
    if (!seen.containsAll(alerts.keySet())) {
      throw new IllegalArgumentException("Alerta ausente da linha do tempo");
    }
    if (data.timeline().isEmpty()) {
      rows.add(
          Map.of(
              "section",
              "timeline",
              "kind",
              "empty",
              "text",
              "Nenhum evento registrado nesta participação"));
    }
    return ReportFormatting.pdf(
        "individual-report", data.session(), summary, requestedParticipation, rows);
  }

  private static String observedData(Map<String, Object> data) {
    return new TreeMap<>(data)
        .entrySet().stream()
            .map(
                entry ->
                    detailLabel(entry.getKey())
                        + ": "
                        + optional(Objects.toString(entry.getValue(), null)))
            .collect(java.util.stream.Collectors.joining("; "));
  }

  private static String detailLabel(String key) {
    return switch (key) {
      case "name" -> "Nome";
      case "original_name" -> "Nome original";
      case "path" -> "Caminho";
      case "signer" -> "Assinante";
      case "command_line" -> "Linha de comando";
      case "window_title" -> "Título da janela";
      case "connection_id" -> "ID da conexão";
      case "url" -> "Endereço";
      default -> key;
    };
  }
}
