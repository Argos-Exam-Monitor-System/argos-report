package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.edu.argos.report.model.ParticipantReportData;
import br.edu.argos.report.model.ParticipantReportData.TimelineEntry;
import br.edu.argos.report.model.SessionReportData.ReportAlert;
import br.edu.argos.report.model.SessionReportData.ReportParticipant;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class IndividualReportRendererTest {
  private final IndividualReportRenderer renderer = new IndividualReportRenderer();

  @Test
  void generatesOnlyRequestedParticipationWithOrderedTimelineAndComputerChange() throws Exception {
    var data = ReportFixture.individualData();
    var participant = data.participant();
    var events = new ArrayList<>(data.timeline());
    Collections.reverse(events);
    var computers = new ArrayList<>(participant.computers());
    Collections.reverse(computers);
    var shuffled =
        new ParticipantReportData(
            data.session(),
            new ReportParticipant(
                participant.participantId(),
                participant.participationId(),
                participant.registration(),
                participant.name(),
                participant.status(),
                participant.lateEntry(),
                participant.joinedAt(),
                participant.leftAt(),
                computers),
            data.alerts(),
            events);
    var images = images(data);
    byte[] pdf = renderer.render(participant.participationId(), shuffled, images);
    Path output = Path.of("target/reports");
    Files.createDirectories(output);
    Files.write(output.resolve("individual-report-synthetic.pdf"), pdf);
    try (var document = Loader.loadPDF(pdf)) {
      String text = new PDFTextStripper().getText(document);
      for (String expected :
          List.of(
              "Relatório individual",
              data.session().title(),
              data.session().teacher().name(),
              data.session().classGroup(),
              participant.name(),
              participant.registration(),
              participant.participationId().toString(),
              "04/12/2026 13:00:00",
              "04/12/2026 15:00:00",
              "04/12/2026 12:50:00",
              "04/12/2026 14:50:00",
              "UTC",
              "Editor Inicial",
              "Editor Após Troca",
              "Alerta · Programa aberto",
              "1 alerta registrado",
              "Encerrada",
              "Programa Exemplo",
              "Nome: programa-exemplo.exe")) {
        assertTrue(text.contains(expected), expected);
      }
      int previous = -1;
      for (var event : data.timeline()) {
        int position = text.indexOf(event.eventId().toString());
        assertTrue(position > previous, "Ordem de ocorrência: " + event.eventId());
        previous = position;
      }
      assertTrue(text.indexOf("LAB-1") < text.indexOf("LAB-4"));
      for (var computer : participant.computers()) {
        assertTrue(text.contains(computer.hostname()));
        assertTrue(text.contains(computer.computerId().toString()));
        assertTrue(text.contains(computer.connectionId().toString()));
        assertTrue(text.contains(ReportFormatting.time(computer.joinedAt())));
        assertTrue(text.contains(ReportFormatting.time(computer.endedAt())));
      }
      var general = ReportFixture.data();
      for (var other : general.participants().subList(1, 3)) {
        assertFalse(text.contains(other.name()));
        assertFalse(text.contains(other.registration()));
        assertFalse(text.contains(other.participationId().toString()));
      }
      assertFalse(text.contains(general.alerts().get(1).eventId().toString()));
      assertFalse(text.contains("Nenhuma conexão registrada"));
      assertFalse(text.contains("null"));
      var alert = data.alerts().getFirst();
      int caption = text.indexOf("Captura do alerta");
      assertTrue(caption > text.indexOf(alert.eventId().toString()));
      assertTrue(caption < text.indexOf(data.timeline().getLast().eventId().toString()));
      int imageCount = 0;
      var textStripper = new PDFTextStripper();
      for (int i = 0; i < document.getNumberOfPages(); i++) {
        var page = document.getPage(i);
        assertEquals(595, page.getMediaBox().getWidth(), 1);
        assertEquals(842, page.getMediaBox().getHeight(), 1);
        textStripper.setStartPage(i + 1);
        textStripper.setEndPage(i + 1);
        for (var name : page.getResources().getXObjectNames()) {
          if (page.getResources().getXObject(name) instanceof PDImageXObject image
              && ReportFixture.isCapture(image)) {
            imageCount++;
            assertEquals(960, image.getWidth());
            assertEquals(540, image.getHeight());
            assertTrue(
                textStripper.getText(document).contains(alert.eventId().toString()),
                "Imagem deve permanecer no bloco do evento correto");
          }
        }
        ImageIO.write(
            new PDFRenderer(document).renderImageWithDPI(i, 100),
            "png",
            output.resolve("individual-report-page-" + (i + 1) + ".png").toFile());
      }
      assertEquals(1, imageCount);
    }
  }

  @Test
  void showsUnavailableCaptureOnTheAlertAndOmitsCaptionsOnCommonEvents() throws Exception {
    var fixture = ReportFixture.individualData();
    var alert = fixture.alerts().getFirst();
    var alertWithoutEvidence =
        new ReportAlert(
            alert.eventId(),
            alert.participantId(),
            alert.participationId(),
            alert.connectionId(),
            alert.origin(),
            alert.type(),
            alert.blacklistItem(),
            alert.occurredAt(),
            alert.reviewedAt(),
            alert.reviewedBy(),
            null);
    var event = fixture.timeline().get(1);
    var eventWithoutEvidence =
        new TimelineEntry(
            event.eventId(),
            event.origin(),
            event.type(),
            event.classification(),
            event.blacklistItem(),
            event.occurredAt(),
            event.receivedAt(),
            event.data(),
            null);
    var beforeAlert = fixture.timeline().getFirst();
    var afterAlert = fixture.timeline().getLast();
    var data =
        new ParticipantReportData(
            fixture.session(),
            fixture.participant(),
            List.of(alertWithoutEvidence),
            List.of(beforeAlert, eventWithoutEvidence, afterAlert));

    try (var document =
        Loader.loadPDF(renderer.render(data.participant().participationId(), data, Map.of()))) {
      var lines = new PDFTextStripper().getText(document).lines().map(String::strip).toList();
      assertEventCaptureCaption(lines, beforeAlert, List.of());
      assertEventCaptureCaption(lines, eventWithoutEvidence, List.of("Captura indisponível"));
      assertEventCaptureCaption(lines, afterAlert, List.of());
    }
  }

  @Test
  void keepsTwoConnectionsToTheSameComputerAndExplainsEmptyTimeline() throws Exception {
    var fixture = ReportFixture.individualData();
    var participant = fixture.participant();
    var first = participant.computers().getFirst();
    var second = participant.computers().getLast();
    var repeated =
        new br.edu.argos.report.model.SessionReportData.ReportComputer(
            first.computerId(),
            first.hostname(),
            second.connectionId(),
            second.joinedAt(),
            second.endedAt());
    var sameComputer =
        new ReportParticipant(
            participant.participantId(),
            participant.participationId(),
            participant.registration(),
            participant.name(),
            participant.status(),
            participant.lateEntry(),
            participant.joinedAt(),
            participant.leftAt(),
            List.of(repeated, first));
    var data = new ParticipantReportData(fixture.session(), sameComputer, List.of(), List.of());
    try (var document =
        Loader.loadPDF(renderer.render(participant.participationId(), data, Map.of()))) {
      String text = new PDFTextStripper().getText(document);
      assertTrue(text.contains("Nenhum alerta registrado"));
      assertTrue(text.contains("Nenhum evento registrado"));
      assertTrue(text.contains(first.connectionId().toString()));
      assertTrue(text.contains(repeated.connectionId().toString()));
      assertTrue(
          text.indexOf(first.connectionId().toString())
              < text.indexOf(repeated.connectionId().toString()));
    }
  }

  @Test
  void rejectsResponseForAnotherRequestedParticipation() throws Exception {
    var data = ReportFixture.individualData();
    var images = images(data);
    var other = ReportFixture.data().participants().get(1).participationId();
    var failure =
        assertThrows(IllegalArgumentException.class, () -> renderer.render(other, data, images));
    assertEquals("Resposta de outra participação", failure.getMessage());
  }

  @Test
  void rejectsAlertFromAnotherParticipation() throws Exception {
    var data = ReportFixture.individualData();
    var images = images(data);
    var mixed =
        new ParticipantReportData(
            data.session(),
            data.participant(),
            List.of(data.alerts().getFirst(), ReportFixture.data().alerts().get(1)),
            data.timeline());
    var failure =
        assertThrows(
            IllegalArgumentException.class,
            () -> renderer.render(data.participant().participationId(), mixed, images));
    assertEquals("Alerta incompatível com a participação", failure.getMessage());
  }

  @Test
  void rejectsEvidenceAssignedToDifferentEvent() throws Exception {
    var data = ReportFixture.individualData();
    var images = images(data);
    var alertEvent = data.timeline().get(1);
    var wrong =
        new TimelineEntry(
            alertEvent.eventId(),
            alertEvent.origin(),
            alertEvent.type(),
            alertEvent.classification(),
            alertEvent.blacklistItem(),
            alertEvent.occurredAt(),
            alertEvent.receivedAt(),
            alertEvent.data(),
            null);
    var mixed =
        new ParticipantReportData(
            data.session(),
            data.participant(),
            data.alerts(),
            List.of(data.timeline().getFirst(), wrong, data.timeline().getLast()));
    var failure =
        assertThrows(
            IllegalArgumentException.class,
            () -> renderer.render(data.participant().participationId(), mixed, images));
    assertEquals("Alerta e evento da linha do tempo inconsistentes", failure.getMessage());
  }

  @Test
  void rejectsAlertMissingFromTimeline() throws Exception {
    var data = ReportFixture.individualData();
    var images = images(data);
    var incomplete =
        new ParticipantReportData(
            data.session(),
            data.participant(),
            data.alerts(),
            List.of(data.timeline().getFirst(), data.timeline().getLast()));
    var failure =
        assertThrows(
            IllegalArgumentException.class,
            () -> renderer.render(data.participant().participationId(), incomplete, images));
    assertEquals("Alerta ausente da linha do tempo", failure.getMessage());
  }

  @Test
  void rejectsMissingAvailableImage() throws Exception {
    var data = ReportFixture.individualData();
    assertThrows(
        IllegalArgumentException.class,
        () -> renderer.render(data.participant().participationId(), data, Map.of()));
  }

  private static void assertEventCaptureCaption(
      List<String> lines, TimelineEntry event, List<String> expectedCaption) {
    String audit = "Evento: " + event.eventId() + " · " + event.type();
    int auditLine = lines.indexOf(audit);
    assertTrue(auditLine >= 0, audit);
    int originLine = auditLine + 1 + expectedCaption.size();
    assertTrue(originLine < lines.size(), audit);
    assertEquals(expectedCaption, lines.subList(auditLine + 1, originLine), audit);
    assertTrue(lines.get(originLine).startsWith("Origem: "), audit + " → " + lines.get(originLine));
  }

  private static Map<String, BufferedImage> images(ParticipantReportData data) throws Exception {
    return ReportFixture.images(
        data.timeline().stream().map(TimelineEntry::evidence).toList(),
        ReportFixture.ROOT.resolve("evidence"));
  }
}
