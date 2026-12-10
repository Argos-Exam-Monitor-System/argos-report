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
      String flat = PdfReading.normalized(text);
      for (String expected :
          List.of(
              "RELATÓRIO INDIVIDUAL DO PARTICIPANTE",
              data.session().title(),
              data.session().teacher().name(),
              "Turma " + data.session().classGroup(),
              participant.name(),
              "Matrícula " + participant.registration(),
              "04/12/2026",
              "13:00:00 – 15:00:00",
              "12:50:00 – 14:50:00",
              "Encerrada",
              "No horário-limite",
              "1 alerta",
              "3 eventos na linha do tempo",
              "2 computadores",
              "1 captura disponível",
              "Título da janela: Editor Inicial",
              "Título da janela: Editor Após Troca",
              "ALERTA",
              "Programa aberto",
              "Item associado: Programa Exemplo",
              "Nome: programa-exemplo.exe",
              "Horários em UTC")) {
        assertTrue(flat.contains(expected), expected);
      }
      String body = PdfReading.body(document);
      assertFalse(PdfReading.UUID.matcher(body).find(), "Identificadores ficam no apêndice");
      assertFalse(body.contains("process_started"), "Tipo técnico fica no apêndice");
      assertFalse(body.contains("Recebido"), "Recebimento fica no apêndice");
      String appendix = PdfReading.normalized(PdfReading.appendix(document));
      assertTrue(appendix.contains("SESSÃO " + data.session().id()));
      assertTrue(appendix.contains("PARTICIPAÇÃO " + participant.participationId()));
      var references = PdfReading.references(document);
      assertEquals(List.of("#1", "#2", "#3"), List.copyOf(references.keySet()));
      for (int index = 0; index < data.timeline().size(); index++) {
        var event = data.timeline().get(index);
        var row = references.get("#" + (index + 1));
        assertTrue(row.contains(event.eventId().toString()), row);
        assertTrue(row.contains(event.type()), row);
      }
      var alert = data.alerts().getFirst();
      assertTrue(references.get("#2").contains(alert.evidence().evidenceId().toString()));
      assertTrue(references.get("#2").contains("Cliente 13:01:02"), references.get("#2"));
      int previous = -1;
      for (var event : data.timeline()) {
        int position = text.indexOf(event.eventId().toString());
        assertTrue(position > previous, "Ordem de ocorrência: " + event.eventId());
        previous = position;
      }
      assertTrue(body.indexOf("LAB-1") < body.indexOf("LAB-4"));
      var day = ReportFormatting.sessionDay(data.session());
      for (var computer : participant.computers()) {
        assertTrue(body.contains(computer.hostname()));
        assertTrue(body.contains(ReportFormatting.time(computer.joinedAt(), day)));
        assertTrue(body.contains(ReportFormatting.time(computer.endedAt(), day)));
        assertTrue(appendix.contains("Computador " + computer.computerId()));
        assertTrue(appendix.contains("Conexão " + computer.connectionId()));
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
      assertEquals(
          List.of("Computadores", "Linha do tempo", PdfReading.APPENDIX),
          PdfReading.outline(document));
      int imageCount = 0;
      for (int i = 0; i < document.getNumberOfPages(); i++) {
        var page = document.getPage(i);
        assertEquals(595, page.getMediaBox().getWidth(), 1);
        assertEquals(842, page.getMediaBox().getHeight(), 1);
        for (var name : page.getResources().getXObjectNames()) {
          if (page.getResources().getXObject(name) instanceof PDImageXObject image
              && ReportFixture.isCapture(image)) {
            imageCount++;
            assertEquals(960, image.getWidth());
            assertEquals(540, image.getHeight());
            String content = PdfReading.pages(document, i + 1, i + 1);
            assertTrue(
                content.contains("#2") && content.contains("Programa aberto"),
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
      String body = PdfReading.body(document);
      assertEquals(1, body.split("Captura indisponível", -1).length - 1, body);
      int note = body.indexOf("Captura indisponível");
      assertTrue(note > body.indexOf("Editor Inicial"), "Depois do evento anterior");
      assertTrue(note > body.indexOf("Programa aberto"), "No bloco do alerta");
      assertTrue(note < body.indexOf("Editor Após Troca"), "Antes do evento seguinte");
      var references = PdfReading.references(document);
      assertFalse(references.get("#2").contains("Captura"), "Alerta sem evidência");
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
      String flat = PdfReading.normalized(text);
      assertTrue(flat.contains("0 alertas"), flat);
      assertTrue(flat.contains("1 computador "), "Duas conexões ao mesmo computador");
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

  private static Map<String, BufferedImage> images(ParticipantReportData data) throws Exception {
    return ReportFixture.images(
        data.timeline().stream().map(TimelineEntry::evidence).toList(),
        ReportFixture.ROOT.resolve("evidence"));
  }
}
