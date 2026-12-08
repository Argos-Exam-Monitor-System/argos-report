package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.edu.argos.report.model.SessionReportData;
import br.edu.argos.report.model.SessionReportData.ReportAlert;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GeneralReportRendererTest {
  private final GeneralReportRenderer renderer = new GeneralReportRenderer();

  @Test
  void generatesGeneralPdfWithParticipantsAlertsAndEvidence() throws Exception {
    var data = ReportFixture.data();
    var images = ReportFixture.images(data, ReportFixture.ROOT.resolve("evidence"));
    byte[] pdf = renderer.render(data, images);
    Path output = Path.of("target/reports");
    Files.createDirectories(output);
    Files.write(output.resolve("general-report-synthetic.pdf"), pdf);
    try (var document = Loader.loadPDF(pdf)) {
      String text = new PDFTextStripper().getText(document);
      assertParticipantRow(
          text, "Ana Sintética 20260000001 04/12/2026 12:50:00 04/12/2026 14:50:00 1");
      assertParticipantRow(
          text, "Bruno Exemplo 20260000002 04/12/2026 12:51:00 04/12/2026 14:51:00 1");
      assertParticipantRow(
          text, "Carla Sem Alerta 20260000003 04/12/2026 12:52:00 04/12/2026 14:52:00 0");
      for (String expected :
          List.of(
              "Avaliação sintética de Programação",
              "INF3A",
              "Professora Exemplo",
              "Ana Sintética",
              "Bruno Exemplo",
              "Carla Sem Alerta",
              "Relatório geral da sessão",
              "Programa Exemplo",
              "Programa aberto",
              "Troca de janela em foco",
              "04/12/2026 13:00:00",
              "04/12/2026 15:00:00",
              "UTC",
              "3 participantes",
              "2 alertas",
              "1 captura disponível",
              "Captura indisponível")) {
        assertTrue(text.contains(expected), expected);
      }
      for (var participant : data.participants()) {
        assertTrue(text.contains(participant.registration()));
        String minute = participant.joinedAt().toString().substring(11, 19);
        assertTrue(text.contains(minute), minute);
        assertTrue(text.contains(participant.leftAt().toString().substring(11, 19)));
      }
      for (var alert : data.alerts()) {
        assertTrue(text.contains(alert.participationId().toString()));
        assertTrue(text.contains(alert.eventId().toString()));
      }
      assertTrue(text.indexOf("Programa Exemplo") < text.lastIndexOf("Bruno Exemplo"));
      assertFalse(text.contains("Nenhum participante registrado"));
      assertFalse(text.contains("null"));
      int imageCount = 0;
      for (var page : document.getPages()) {
        assertEquals(595, page.getMediaBox().getWidth(), 1);
        assertEquals(842, page.getMediaBox().getHeight(), 1);
        for (var name : page.getResources().getXObjectNames()) {
          if (page.getResources().getXObject(name) instanceof PDImageXObject image
              && ReportFixture.isCapture(image)) {
            imageCount++;
            assertEquals(960, image.getWidth());
            assertEquals(540, image.getHeight());
          }
        }
      }
      var embedded = new java.util.HashSet<String>();
      for (var page : document.getPages()) {
        for (var fontName : page.getResources().getFontNames()) {
          var font = page.getResources().getFont(fontName);
          assertTrue(font.isEmbedded(), font.getName());
          embedded.add(font.getName());
        }
      }
      assertTrue(
          embedded.stream().anyMatch(name -> name.contains("Outfit-Regular")), embedded::toString);
      assertTrue(
          embedded.stream().anyMatch(name -> name.contains("Outfit-Bold")), embedded::toString);
      assertEquals(1, imageCount);
      var preview = new PDFRenderer(document);
      for (int i = 0; i < document.getNumberOfPages(); i++) {
        ImageIO.write(
            preview.renderImageWithDPI(i, 100),
            "png",
            output.resolve("general-report-page-" + (i + 1) + ".png").toFile());
      }
    }
  }

  @Test
  void wrapsLongParticipantNameWithoutLosingTableCells() throws Exception {
    var fixture = ReportFixture.data();
    var participant = fixture.participants().getFirst();
    String name = "Ângela Conceição " + "Souza das Neves ".repeat(9) + "Última Sílaba";
    var longName =
        new SessionReportData.ReportParticipant(
            participant.participantId(),
            participant.participationId(),
            participant.registration(),
            name,
            participant.status(),
            participant.lateEntry(),
            participant.joinedAt(),
            participant.leftAt(),
            participant.computers());
    var data = new SessionReportData(fixture.session(), List.of(longName), List.of());
    try (var document = Loader.loadPDF(renderer.render(data, Map.of()))) {
      var text = new PDFTextStripper().getText(document);
      assertTrue(text.contains("Ângela Conceição"));
      assertTrue(text.replaceAll("\\s+", " ").contains("Última Sílaba"));
      assertTrue(text.contains(participant.registration()));
      assertTrue(text.contains("Nenhum alerta registrado"));
    }
  }

  @Test
  void repeatsParticipantContextWhenAlertCapturesContinue() throws Exception {
    var fixture = ReportFixture.data();
    var original = fixture.alerts().getFirst();
    var participant = fixture.participants().getFirst();
    var alerts = new java.util.ArrayList<SessionReportData.ReportAlert>();
    for (int index = 0; index < 6; index++) {
      alerts.add(
          new SessionReportData.ReportAlert(
              java.util.UUID.randomUUID(),
              original.participantId(),
              original.participationId(),
              original.connectionId(),
              original.origin(),
              original.type(),
              original.blacklistItem(),
              original.occurredAt().plusSeconds(index),
              original.reviewedAt(),
              original.reviewedBy(),
              original.evidence()));
    }
    var data = new SessionReportData(fixture.session(), List.of(participant), alerts.reversed());
    var images = ReportFixture.images(data, ReportFixture.ROOT.resolve("evidence"));
    try (var document = Loader.loadPDF(renderer.render(data, images))) {
      String fullText = new PDFTextStripper().getText(document);
      assertParticipantRow(
          fullText, "Ana Sintética 20260000001 04/12/2026 12:50:00 04/12/2026 14:50:00 6");
      int previous = -1;
      for (var alert : alerts) {
        int position = fullText.indexOf(alert.eventId().toString());
        assertTrue(position > previous, "Ordem de ocorrência: " + alert.eventId());
        previous = position;
      }
      int alertPages = 0;
      int captures = 0;
      var text = new PDFTextStripper();
      for (int page = 1; page <= document.getNumberOfPages(); page++) {
        text.setStartPage(page);
        text.setEndPage(page);
        String content = text.getText(document);
        if (!content.contains("Alertas e evidências")) {
          continue;
        }
        assertTrue(content.contains(participant.registration()));
        assertTrue(content.contains(participant.name()));
        for (var name : document.getPage(page - 1).getResources().getXObjectNames()) {
          if (document.getPage(page - 1).getResources().getXObject(name)
                  instanceof PDImageXObject image
              && ReportFixture.isCapture(image)) {
            captures++;
          }
        }
        assertTrue(content.contains("Captura do alerta"), "A seção tem de acompanhar uma captura");
        alertPages++;
      }
      assertTrue(alertPages > 1);
      assertEquals(6, captures);
    }
  }

  @Test
  void rejectsUnknownParticipation() throws Exception {
    var data = ReportFixture.data();
    var images = ReportFixture.images(data, ReportFixture.ROOT.resolve("evidence"));
    var alert = data.alerts().getFirst();
    var invalid = replaceIdentity(alert, UUID.randomUUID(), alert.participantId());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            renderer.render(
                new SessionReportData(data.session(), data.participants(), List.of(invalid)),
                images));
  }

  @Test
  void rejectsMismatchedParticipant() throws Exception {
    var data = ReportFixture.data();
    var images = ReportFixture.images(data, ReportFixture.ROOT.resolve("evidence"));
    var alert = data.alerts().getFirst();
    var invalid =
        replaceIdentity(alert, alert.participationId(), data.participants().get(1).participantId());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            renderer.render(
                new SessionReportData(data.session(), data.participants(), List.of(invalid)),
                images));
  }

  @Test
  void rejectsDuplicateParticipation() throws Exception {
    var data = ReportFixture.data();
    var images = ReportFixture.images(data, ReportFixture.ROOT.resolve("evidence"));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            renderer.render(
                new SessionReportData(
                    data.session(),
                    List.of(data.participants().getFirst(), data.participants().getFirst()),
                    data.alerts()),
                images));
  }

  @Test
  void rejectsMissingAvailableJpeg(@TempDir Path empty) throws Exception {
    var data = ReportFixture.data();
    assertThrows(IOException.class, () -> ReportFixture.images(data, empty));
    assertThrows(IllegalArgumentException.class, () -> renderer.render(data, Map.of()));
  }

  @Test
  void rejectsCorruptedEvidence(@TempDir Path root) throws Exception {
    var data = ReportFixture.data();
    Path image = root.resolve(data.alerts().getFirst().evidence().storageKey());
    Files.createDirectories(image.getParent());
    Files.writeString(image, "corrupted synthetic fixture");
    assertThrows(IOException.class, () -> ReportFixture.images(data, root));
  }

  @Test
  void rendersSessionWithoutAlerts() throws Exception {
    var data = ReportFixture.data();
    byte[] pdf =
        renderer.render(
            new SessionReportData(data.session(), data.participants(), List.of()), Map.of());
    try (var document = Loader.loadPDF(pdf)) {
      String text = new PDFTextStripper().getText(document);
      assertTrue(text.contains("Nenhum alerta registrado nesta sessão"));
      assertTrue(text.contains("Carla Sem Alerta"));
    }
  }

  private static void assertParticipantRow(String text, String expected) {
    assertTrue(
        text.lines().map(line -> line.strip().replaceAll("\\h+", " ")).anyMatch(expected::equals),
        () -> "Linha de participante ausente: " + expected);
  }

  private static ReportAlert replaceIdentity(
      ReportAlert alert, UUID participation, UUID participant) {
    return new ReportAlert(
        alert.eventId(),
        participant,
        participation,
        alert.connectionId(),
        alert.origin(),
        alert.type(),
        alert.blacklistItem(),
        alert.occurredAt(),
        alert.reviewedAt(),
        alert.reviewedBy(),
        alert.evidence());
  }
}
