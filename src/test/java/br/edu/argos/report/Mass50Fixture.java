package br.edu.argos.report;

import br.edu.argos.report.model.ParticipantReportData;
import br.edu.argos.report.model.ParticipantReportData.TimelineEntry;
import br.edu.argos.report.model.SessionReportData;
import br.edu.argos.report.model.SessionReportData.ReportAlert;
import br.edu.argos.report.model.SessionReportData.ReportComputer;
import br.edu.argos.report.model.SessionReportData.ReportEvidence;
import br.edu.argos.report.model.SessionReportData.ReportParticipant;
import br.edu.argos.report.model.SessionReportData.ReportSession;
import br.edu.argos.report.model.SessionReportData.UserRef;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;

/** Massa determinística exclusiva de teste, derivando as duas projeções dos mesmos eventos. */
final class Mass50Fixture {
  static final Path ROOT = Path.of("target/fixtures/mass50");
  static final String VERSION = "argos-t48-mass50-v1";
  static final JsonMapper JSON =
      JsonMapper.builder()
          .addModule(new JavaTimeModule())
          .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
          .defaultPropertyInclusion(
              JsonInclude.Value.construct(
                  JsonInclude.Include.NON_NULL, JsonInclude.Include.NON_NULL))
          .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
          .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
          .build();

  record SourceEvent(
      UUID sessionId,
      UUID participantId,
      UUID participationId,
      UUID connectionId,
      long sequence,
      TimelineEntry event) {}

  record ImageEntry(
      UUID eventId,
      UUID participationId,
      UUID evidenceId,
      String storageKey,
      String sha256,
      String file,
      int width,
      int height) {}

  record Manifest(
      String fixtureVersion,
      UUID sessionId,
      UUID teacherId,
      UUID representativeParticipationId,
      List<UUID> participationIds,
      Map<String, Integer> counts,
      List<ImageEntry> evidence) {}

  record Bundle(
      SessionReportData general,
      List<ParticipantReportData> individuals,
      List<SourceEvent> events,
      Manifest manifest) {}

  private Mass50Fixture() {}

  static UUID id(String name) {
    return UUID.nameUUIDFromBytes((VERSION + "/" + name).getBytes(StandardCharsets.UTF_8));
  }

  static Bundle write(Path root) throws IOException {
    var template = ReportFixture.data();
    var original = template.session();
    var session =
        new ReportSession(
            id("session"),
            "Massa T48/T39 - 50 participantes",
            "SINT-50",
            "Sessão finalizada; dados e capturas inteiramente sintéticos.",
            new UserRef(id("teacher"), original.teacher().name()),
            original.createdAt(),
            original.startedAt(),
            original.endedAt(),
            original.deadline(),
            original.closureType());
    var participants = new ArrayList<ReportParticipant>();
    var source = new ArrayList<SourceEvent>();
    var individuals = new ArrayList<ParticipantReportData>();
    var images = new ArrayList<ImageEntry>();
    for (int number = 1; number <= 50; number++) {
      var participation = id("participation/" + number);
      var joined = session.startedAt().minusSeconds(600).plusSeconds(number);
      var left = session.endedAt().minusSeconds(300).plusSeconds(number);
      var computers =
          List.of(
              new ReportComputer(
                  id("computer/" + number + "/1"),
                  label("SINT-LAB-", number) + "-A",
                  id("connection/" + number + "/1"),
                  joined,
                  session.startedAt().plusSeconds(1800)),
              new ReportComputer(
                  id("computer/" + number + "/2"),
                  label("SINT-LAB-", number) + "-B",
                  id("connection/" + number + "/2"),
                  session.startedAt().plusSeconds(2100 + number),
                  left));
      var participant =
          new ReportParticipant(
              id("participant/" + number),
              participation,
              label("20500000", number),
              label("Sintético ", number),
              "ended",
              false,
              joined,
              left,
              computers);
      participants.add(participant);
      var events = new ArrayList<SourceEvent>();
      for (int connection = 1; connection <= 2; connection++) {
        long start = connection == 1 ? 0 : 2400;
        var computer = computers.get(connection - 1);
        events.add(
            event(
                session,
                participant,
                computer,
                number,
                connection,
                1,
                start + number + 10,
                "window_focus_changed",
                "record",
                null,
                null));
        if (number <= 40) {
          var evidenceId = id("evidence/" + number + "/" + connection);
          String key = "sessoes/" + session.id() + "/" + participation + "/" + evidenceId + ".jpg";
          byte[] jpeg = jpeg(number, connection);
          Path file = root.resolve("evidence").resolve(key);
          Files.createDirectories(file.getParent());
          Files.write(file, jpeg);
          var evidence = new ReportEvidence(evidenceId, key, sha256(jpeg), "received");
          var alert =
              event(
                  session,
                  participant,
                  computer,
                  number,
                  connection,
                  2,
                  start + number + 600,
                  template.alerts().getFirst().type(),
                  "alert",
                  label("Programa Sintético ", number) + "-" + connection,
                  evidence);
          events.add(alert);
          images.add(
              new ImageEntry(
                  alert.event().eventId(),
                  participation,
                  evidenceId,
                  key,
                  evidence.sha256(),
                  "evidence/" + key,
                  480,
                  270));
        }
        events.add(
            event(
                session,
                participant,
                computer,
                number,
                connection,
                number <= 40 ? 3 : 2,
                start + number + 1200,
                "window_focus_changed",
                "record",
                null,
                null));
      }
      source.addAll(events);
      var alerts =
          events.stream()
              .filter(e -> e.event().classification().equals("alert"))
              .map(
                  e ->
                      new ReportAlert(
                          e.event().eventId(),
                          e.participantId(),
                          e.participationId(),
                          e.connectionId(),
                          e.event().origin(),
                          e.event().type(),
                          e.event().blacklistItem(),
                          e.event().occurredAt(),
                          null,
                          null,
                          e.event().evidence()))
              .toList();
      individuals.add(
          new ParticipantReportData(
              session, participant, alerts, events.stream().map(SourceEvent::event).toList()));
    }
    var general =
        new SessionReportData(
            session,
            List.copyOf(participants),
            individuals.stream().flatMap(data -> data.alerts().stream()).toList());
    var manifest =
        new Manifest(
            VERSION,
            session.id(),
            session.teacher().id(),
            participants.getFirst().participationId(),
            participants.stream().map(ReportParticipant::participationId).toList(),
            Map.of(
                "participants",
                50,
                "participations",
                50,
                "connections",
                100,
                "computers",
                100,
                "events",
                source.size(),
                "records",
                200,
                "alerts",
                general.alerts().size(),
                "jpegs",
                images.size(),
                "participants_with_alerts",
                40,
                "participants_without_alerts",
                10),
            List.copyOf(images));
    writeJson(root.resolve("session-report-data.json"), general);
    for (var individual : individuals) {
      writeJson(
          root.resolve("individual/" + individual.participant().participationId() + ".json"),
          individual);
    }
    writeJson(root.resolve("source-events.json"), source);
    writeJson(root.resolve("manifest.json"), manifest);
    return new Bundle(general, List.copyOf(individuals), List.copyOf(source), manifest);
  }

  private static SourceEvent event(
      ReportSession session,
      ReportParticipant participant,
      ReportComputer computer,
      int number,
      int connection,
      int sequence,
      long offset,
      String type,
      String classification,
      String item,
      ReportEvidence evidence) {
    var occurred = session.startedAt().plusSeconds(offset);
    var event =
        new TimelineEntry(
            id("event/" + number + "/" + connection + "/" + sequence),
            "client",
            type,
            classification,
            item,
            occurred,
            occurred.plusSeconds(2),
            Map.of(
                "window_title",
                "Captura sintética " + number + "/" + connection,
                "connection_id",
                computer.connectionId().toString()),
            evidence);
    return new SourceEvent(
        session.id(),
        participant.participantId(),
        participant.participationId(),
        computer.connectionId(),
        sequence,
        event);
  }

  static String label(String prefix, int number) {
    return prefix + String.format(Locale.ROOT, "%03d", number);
  }

  private static void writeJson(Path path, Object value) throws IOException {
    Files.createDirectories(path.getParent());
    // LF e UTF-8 explícitos: não depende de separador de linha ou locale do sistema.
    String json =
        JSON.writerWithDefaultPrettyPrinter().writeValueAsString(value).replace("\r\n", "\n");
    Files.writeString(path, json + "\n", StandardCharsets.UTF_8);
  }

  static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static byte[] jpeg(int participant, int alert) throws IOException {
    // Padrão de teste, sem fontes instaladas, relógio ou aleatoriedade. Cada JPEG é distinto.
    var image = new BufferedImage(480, 270, BufferedImage.TYPE_INT_RGB);
    for (int y = 0; y < image.getHeight(); y++) {
      for (int x = 0; x < image.getWidth(); x++) {
        int red = 40 + participant * 4;
        int green = alert * 80;
        int blue = 60 + ((x / 40 + y / 30) % 2) * 100;
        image.setRGB(x, y, (red << 16) | (green << 8) | blue);
      }
    }
    // Cabeçalho de oito bits: número da participação e ordinal do alerta em blocos visuais.
    for (int bit = 0; bit < 8; bit++) {
      int color = ((participant * 2 + alert - 1) & (1 << bit)) == 0 ? 0xffffff : 0x111111;
      for (int y = 10; y < 45; y++) {
        for (int x = 15 + bit * 55; x < 60 + bit * 55; x++) {
          image.setRGB(x, y, color);
        }
      }
    }
    try (var bytes = new ByteArrayOutputStream()) {
      if (!ImageIO.write(image, "jpeg", bytes)) {
        throw new IOException("Codificador JPEG indisponível");
      }
      return bytes.toByteArray();
    }
  }
}
