package br.edu.argos.report;

import static br.edu.argos.report.ReportFormatting.plural;
import static br.edu.argos.report.ReportFormatting.row;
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
import java.util.stream.Collectors;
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
    var hostnames = new HashMap<String, String>();
    for (var computer : participant.computers()) {
      connections.add(computer.connectionId());
      hostnames.put(Objects.toString(computer.connectionId()), computer.hostname());
    }
    for (var alert : data.alerts()) {
      if (!requestedParticipation.equals(alert.participationId())
          || !participant.participantId().equals(alert.participantId())
          || !connections.contains(alert.connectionId())
          || alerts.putIfAbsent(alert.eventId(), alert) != null) {
        throw new IllegalArgumentException("Alerta incompatível com a participação");
      }
    }
    var session = data.session();
    var day = ReportFormatting.sessionDay(session);
    List<Map<String, ?>> rows = new ArrayList<>();
    var computers =
        participant.computers().stream()
            .sorted(Comparator.comparing(ReportComputer::joinedAt))
            .toList();
    for (var computer : computers) {
      var row = row("computers", "computer");
      row.put("name", computer.hostname());
      row.put("joined", time(computer.joinedAt(), day));
      row.put("left", time(computer.endedAt(), day));
      if (rows.isEmpty()) {
        row.put("bookmark1", "Computadores");
      }
      rows.add(row);
    }
    if (computers.isEmpty()) {
      var empty = row("computers", "empty");
      empty.put("text", "Nenhuma conexão registrada");
      empty.put("bookmark1", "Computadores");
      rows.add(empty);
    }
    var references = new ArrayList<Map<String, ?>>();
    var seen = new HashSet<UUID>();
    int captures = 0;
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
        String prefix = "sessoes/" + session.id() + "/" + requestedParticipation + "/";
        if (!Objects.equals(evidence.storageKey(), prefix + evidence.evidenceId() + ".jpg")) {
          throw new IllegalArgumentException("Evidência incompatível com a participação");
        }
        if (evidence.available()) {
          image = images.get(evidence.storageKey());
          if (image == null) {
            throw new IllegalArgumentException("Imagem de evidência disponível não resolvida");
          }
          captures++;
        }
      }
      int reference = seen.size();
      var row = row("timeline", isAlert ? "alert" : "event");
      row.put("time", time(event.occurredAt(), day));
      row.put("label", ReportFormatting.eventLabel(event.type()));
      row.put(
          "detail",
          ReportFormatting.lines(
              ReportFormatting.item(event.blacklistItem()),
              observedData(event.data(), hostnames),
              alert == null ? null : ReportFormatting.reviewed(alert.reviewedAt(), day)));
      row.put(
          "note",
          isAlert || evidence != null
              ? ReportFormatting.captureNote(evidence, event.origin())
              : null);
      row.put("image", ReportFormatting.capture(image));
      row.put("ref", "#" + reference);
      row.put("refAnchor", "ref-" + reference);
      if (reference == 1) {
        row.put("bookmark1", "Linha do tempo");
      }
      rows.add(row);

      var audit = row("refs-events", "refEvent");
      audit.put("ref", "#" + reference);
      audit.put("refAnchor", "ref-" + reference);
      audit.put("time", time(event.occurredAt(), day));
      audit.put("type", event.type());
      audit.put("origin", "server".equals(event.origin()) ? "Servidor" : "Cliente");
      audit.put("received", time(event.receivedAt(), day));
      audit.put(
          "ids",
          ReportFormatting.ids(
              "Evento",
              event.eventId(),
              "Captura",
              evidence == null ? null : evidence.evidenceId()));
      references.add(audit);
    }
    if (!seen.containsAll(alerts.keySet())) {
      throw new IllegalArgumentException("Alerta ausente da linha do tempo");
    }
    if (data.timeline().isEmpty()) {
      var empty = row("timeline", "empty");
      empty.put("text", "Nenhum evento registrado nesta participação");
      empty.put("bookmark1", "Linha do tempo");
      rows.add(empty);
    }

    var sessionId = row("refs-ids", "kv");
    sessionId.put("key", "Sessão");
    sessionId.put("value", session.id().toString());
    sessionId.put("bookmark1", "Referências técnicas");
    rows.add(sessionId);
    var participationId = row("refs-ids", "kv");
    participationId.put("key", "Participação");
    participationId.put("value", requestedParticipation.toString());
    rows.add(participationId);
    for (var computer : computers) {
      var audit = row("refs-computers", "refComputer");
      audit.put("name", computer.hostname());
      audit.put("joined", time(computer.joinedAt(), day));
      audit.put(
          "ids",
          ReportFormatting.ids(
              "Computador", computer.computerId(), "Conexão", computer.connectionId()));
      rows.add(audit);
    }
    rows.addAll(references);

    long machines = computers.stream().map(ReportComputer::computerId).distinct().count();
    int events = data.timeline().size();
    var header =
        new ReportFormatting.Header(
            "RELATÓRIO INDIVIDUAL DO PARTICIPANTE",
            participant.name(),
            "Matrícula "
                + participant.registration()
                + "\n"
                + session.title()
                + "  ·  Turma "
                + ReportFormatting.optional(session.classGroup())
                + "  ·  "
                + ReportFormatting.optional(session.teacher().name()),
            participant.name() + "  ·  Relatório individual  ·  " + session.title(),
            List.of("DATA", "SESSÃO (UTC)", "PARTICIPAÇÃO (UTC)", "SITUAÇÃO", "ENCERRAMENTO"),
            List.of(
                ReportFormatting.day(day),
                ReportFormatting.range(session.startedAt(), session.endedAt(), day),
                ReportFormatting.range(participant.joinedAt(), participant.leftAt(), day),
                ReportFormatting.participationLabel(participant.status()),
                ReportFormatting.closureLabel(session)),
            List.of(
                Integer.toString(data.alerts().size()),
                Integer.toString(events),
                Long.toString(machines),
                Integer.toString(captures)),
            List.of(
                plural(data.alerts().size(), "alerta", "alertas"),
                plural(events, "evento na linha do tempo", "eventos na linha do tempo"),
                plural(machines, "computador", "computadores"),
                plural(captures, "captura disponível", "capturas disponíveis")));
    return ReportFormatting.pdf("individual-report", header, rows);
  }

  /** Dados observados em uma linha; conexões da participação aparecem pelo nome do computador. */
  private static String observedData(Map<String, Object> data, Map<String, String> hostnames) {
    if (data.isEmpty()) {
      return null;
    }
    return new TreeMap<>(data)
        .entrySet().stream()
            .map(
                entry -> {
                  String value = Objects.toString(entry.getValue(), null);
                  String hostname = hostnames.get(value);
                  if (hostname != null && entry.getKey().endsWith("connection_id")) {
                    return connectionLabel(entry.getKey()) + ": " + hostname;
                  }
                  return detailLabel(entry.getKey()) + ": " + detailValue(value);
                })
            .collect(Collectors.joining("  ·  "));
  }

  private static String detailValue(String value) {
    return switch (value == null ? "" : value) {
      case "true" -> "sim";
      case "false" -> "não";
      default -> ReportFormatting.optional(value);
    };
  }

  private static String connectionLabel(String key) {
    return switch (key) {
      case "previous_connection_id" -> "Computador anterior";
      case "other_connection_id" -> "Outro computador";
      default -> "Computador";
    };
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
      case "browser" -> "Navegador";
      case "extension_id" -> "Extensão";
      case "version" -> "Versão";
      case "source" -> "Origem da extensão";
      case "monitors" -> "Monitores";
      case "previous" -> "Monitores antes";
      case "drive" -> "Unidade";
      case "still_active" -> "Ocorrência contínua";
      case "already_running" -> "Já estava aberto";
      case "already_open" -> "Já estava aberto";
      case "already_installed" -> "Já estava instalada";
      case "already_connected" -> "Já estava conectado";
      case "already_attached" -> "Já estava ligado";
      case "process_count" -> "Processos";
      case "last_seen_at" -> "Último sinal";
      default -> key;
    };
  }
}
