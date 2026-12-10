package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.edu.argos.report.model.SessionReportData;
import br.edu.argos.report.model.SessionReportData.ReportAlert;
import br.edu.argos.report.model.SessionReportData.ReportEvidence;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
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
      String flat = PdfReading.normalized(text);
      assertParticipantRow(text, "Ana Sintética 20260000001 12:50:00 14:50:00 1");
      assertParticipantRow(text, "Bruno Exemplo 20260000002 12:51:00 14:51:00 1");
      assertParticipantRow(text, "Carla Sem Alerta 20260000003 12:52:00 14:52:00 0");
      for (String expected :
          List.of(
              "RELATÓRIO GERAL DA SESSÃO",
              "Avaliação sintética de Programação",
              "INF3A",
              "Professora Exemplo",
              "04/12/2026",
              "13:00:00 – 15:00:00",
              "No horário-limite",
              "3 participantes",
              "2 participantes com alerta",
              "2 alertas",
              "1 captura disponível",
              "Programa aberto",
              "Item associado: Programa Exemplo",
              "Troca de janela em foco",
              "Captura indisponível",
              "Matrícula 20260000001 · 1 alerta",
              "Horários em UTC",
              "Página 1 de 2",
              "Página 2 de 2")) {
        assertTrue(flat.contains(expected), expected);
      }

      String body = PdfReading.body(document);
      assertFalse(PdfReading.UUID.matcher(body).find(), "Identificadores ficam no apêndice");
      assertFalse(body.contains("process_started"), "Tipo técnico fica no apêndice");
      assertFalse(body.contains("window_focus_changed"), "Tipo técnico fica no apêndice");
      assertFalse(body.contains("04/12/2026 13:01:00"), "Data da sessão aparece uma vez");
      assertTrue(body.indexOf("Programa aberto") < body.lastIndexOf("Bruno Exemplo"));

      String appendix = PdfReading.normalized(PdfReading.appendix(document));
      assertTrue(appendix.contains("SESSÃO " + data.session().id()));
      for (var participant : data.participants()) {
        assertTrue(
            appendix.contains(
                participant.name()
                    + " "
                    + participant.registration()
                    + " "
                    + participant.participationId()),
            participant.name());
      }
      var references = PdfReading.references(document);
      assertEquals(List.of("#1", "#2"), List.copyOf(references.keySet()));
      var ana = data.alerts().getFirst();
      var bruno = data.alerts().get(1);
      assertReference(references.get("#1"), "20260000001", "13:01:00", "process_started");
      assertReference(references.get("#1"), ana.eventId(), ana.evidence().evidenceId());
      assertReference(references.get("#2"), "20260000002", "13:02:00", "window_focus_changed");
      assertReference(references.get("#2"), bruno.eventId());
      assertFalse(references.get("#2").contains("Captura"), "Alerta sem evidência");

      assertEquals(
          List.of(
              "Participantes",
              "Alertas",
              "  Ana Sintética",
              "  Bruno Exemplo",
              PdfReading.APPENDIX),
          PdfReading.outline(document));
      assertEquals(2, links(document.getPage(0)), "Cada #n leva ao apêndice");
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
    var alerts = new ArrayList<ReportAlert>();
    for (int index = 0; index < 6; index++) {
      alerts.add(
          new ReportAlert(
              UUID.randomUUID(),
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
      assertParticipantRow(fullText, "Ana Sintética 20260000001 12:50:00 14:50:00 6");
      var references = PdfReading.references(document);
      for (int index = 0; index < alerts.size(); index++) {
        assertReference(references.get("#" + (index + 1)), alerts.get(index).eventId());
      }
      int alertPages = 0;
      int captures = 0;
      for (int page = 1; page < PdfReading.appendixPage(document); page++) {
        String content = PdfReading.pages(document, page, page);
        if (!content.contains("Alertas por participante")) {
          continue;
        }
        assertTrue(content.contains(participant.registration()));
        assertTrue(content.contains(participant.name()));
        int onPage = captures(document.getPage(page - 1));
        assertTrue(onPage > 0, "A seção tem de acompanhar uma captura");
        captures += onPage;
        alertPages++;
      }
      assertTrue(alertPages > 1);
      assertEquals(6, captures);
    }
  }

  @Test
  void showsTheDateOnlyForTimesOutsideTheSessionDay() throws Exception {
    var fixture = ReportFixture.data();
    var ana = fixture.alerts().getFirst();
    var bruno = fixture.alerts().get(1);
    var alerts =
        List.of(
            withTimes(ana, Instant.parse("2026-12-04T14:30:00Z"), null),
            withTimes(
                bruno,
                Instant.parse("2026-12-04T14:31:00Z"),
                Instant.parse("2026-12-05T10:00:00Z")));
    var data = new SessionReportData(fixture.session(), fixture.participants(), alerts);
    var images = ReportFixture.images(data, ReportFixture.ROOT.resolve("evidence"));
    try (var document = Loader.loadPDF(renderer.render(data, images))) {
      String body = PdfReading.normalized(PdfReading.body(document));
      assertTrue(body.contains("14:30:00"), body);
      assertTrue(body.contains("Analisado em 05/12/2026 10:00:00"), body);
      assertFalse(body.contains("04/12/2026 14:30:00"), body);
    }
    var sameDay =
        new SessionReportData(
            fixture.session(),
            fixture.participants(),
            List.of(withTimes(ana, ana.occurredAt(), Instant.parse("2026-12-04T15:30:00Z"))));
    var sameDayImages = ReportFixture.images(sameDay, ReportFixture.ROOT.resolve("evidence"));
    try (var document = Loader.loadPDF(renderer.render(sameDay, sameDayImages))) {
      assertTrue(PdfReading.body(document).contains("Analisado às 15:30:00"));
    }
  }

  @Test
  void explainsEachMissingOrLateCaptureOnItsAlert() throws Exception {
    var fixture = ReportFixture.data();
    var original = fixture.alerts().getFirst();
    var received = original.evidence();
    var statuses = List.of("received_late", "pending", "inconsistent", "not_received");
    var alerts = new ArrayList<ReportAlert>();
    for (int index = 0; index < statuses.size(); index++) {
      var evidence =
          new ReportEvidence(
              UUID.fromString("60000000-0000-4000-8000-00000000010" + index),
              received.storageKey(),
              received.sha256(),
              statuses.get(index));
      alerts.add(
          new ReportAlert(
              UUID.fromString("70000000-0000-4000-8000-00000000010" + index),
              original.participantId(),
              original.participationId(),
              original.connectionId(),
              original.origin(),
              original.type(),
              original.blacklistItem(),
              original.occurredAt().plusSeconds(index),
              null,
              null,
              evidence));
    }
    var data = new SessionReportData(fixture.session(), fixture.participants(), alerts);
    var images = ReportFixture.images(data, ReportFixture.ROOT.resolve("evidence"));
    try (var document = Loader.loadPDF(renderer.render(data, images))) {
      String body = PdfReading.body(document);
      var notes =
          body.lines().map(String::strip).filter(line -> line.startsWith("Captura")).toList();
      assertEquals(
          List.of(
              "Captura recebida com atraso",
              "Captura indisponível · recebimento pendente",
              "Captura indisponível · arquivo inconsistente",
              "Captura indisponível · não recebida"),
          notes);
      assertTrue(PdfReading.normalized(body).contains("1 captura disponível"));
      int captures = 0;
      for (var page : document.getPages()) {
        captures += captures(page);
      }
      assertEquals(1, captures, "Só a captura recebida com atraso entra no PDF");
    }
  }

  @Test
  void saysServerAlertsHaveNoCaptureInsteadOfUnavailable() throws Exception {
    var fixture = ReportFixture.data();
    var client = fixture.alerts().get(1);
    var server =
        new ReportAlert(
            UUID.fromString("70000000-0000-4000-8000-000000000201"),
            client.participantId(),
            client.participationId(),
            client.connectionId(),
            "server",
            "simultaneous_connection",
            null,
            client.occurredAt().plusSeconds(30),
            null,
            null,
            null);
    var data =
        new SessionReportData(fixture.session(), fixture.participants(), List.of(client, server));
    try (var document = Loader.loadPDF(renderer.render(data, Map.of()))) {
      String body = PdfReading.body(document);
      int serverLabel = body.indexOf("Conexão simultânea em dois computadores");
      assertTrue(serverLabel > 0, body);
      assertTrue(body.indexOf("Detectado pelo servidor, sem captura") > serverLabel, body);
      assertEquals(1, body.split("Captura indisponível", -1).length - 1, "Só o alerta do cliente");
      assertTrue(body.indexOf("Captura indisponível") < serverLabel, body);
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
      assertTrue(PdfReading.normalized(text).contains("0 participantes com alerta"));
      assertTrue(PdfReading.references(document).isEmpty());
      assertFalse(PdfReading.appendix(document).contains("REF."), "Sem tabela de alertas vazia");
    }
  }

  private static void assertParticipantRow(String text, String expected) {
    assertTrue(
        text.lines().map(line -> line.strip().replaceAll("\\h+", " ")).anyMatch(expected::equals),
        () -> "Linha de participante ausente: " + expected);
  }

  private static void assertReference(String row, Object... expected) {
    assertNotNull(row, "Referência ausente");
    for (var value : expected) {
      assertTrue(row.contains(value.toString()), () -> value + " ausente em " + row);
    }
  }

  private static int captures(PDPage page) throws IOException {
    int count = 0;
    for (var name : page.getResources().getXObjectNames()) {
      if (page.getResources().getXObject(name) instanceof PDImageXObject image
          && ReportFixture.isCapture(image)) {
        count++;
      }
    }
    return count;
  }

  private static int links(PDPage page) throws IOException {
    return (int)
        page.getAnnotations().stream()
            .filter(annotation -> annotation instanceof PDAnnotationLink)
            .count();
  }

  private static ReportAlert withTimes(ReportAlert alert, Instant occurredAt, Instant reviewedAt) {
    return new ReportAlert(
        alert.eventId(),
        alert.participantId(),
        alert.participationId(),
        alert.connectionId(),
        alert.origin(),
        alert.type(),
        alert.blacklistItem(),
        occurredAt,
        reviewedAt,
        alert.reviewedBy(),
        alert.evidence());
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
