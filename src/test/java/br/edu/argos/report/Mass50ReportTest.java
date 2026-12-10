package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.edu.argos.report.backend.ReportApiConfiguration;
import br.edu.argos.report.backend.ReportDataClient;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.PDFTextStripperByArea;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class Mass50ReportTest {
  private static final Pattern REFERENCE = Pattern.compile("#\\d+");
  private static Mass50Fixture.Bundle bundle;

  @BeforeAll
  static void generate() throws IOException {
    bundle = Mass50Fixture.write(Mass50Fixture.ROOT);
  }

  @Test
  void regeneratesIdenticalPayloadsManifestAndJpegs(@TempDir Path second) throws Exception {
    Mass50Fixture.write(second);
    assertEquals(files(Mass50Fixture.ROOT), files(second));
    assertEquals(133, files(second).size()); // 51 respostas, 80 JPEGs, manifesto e eventos-fonte.
  }

  private static Map<String, String> files(Path root) throws IOException {
    var hashes = new HashMap<String, String>();
    try (var paths = Files.walk(root)) {
      for (Path path : paths.filter(Files::isRegularFile).toList()) {
        hashes.put(
            root.relativize(path).toString(), Mass50Fixture.sha256(Files.readAllBytes(path)));
      }
    }
    return hashes;
  }

  @Test
  void sharedSourceKeepsAllFiftyT51ResponsesAndRelationshipsConsistent() throws Exception {
    var general = bundle.general();
    assertEquals(50, general.participants().size());
    assertEquals(
        50, general.participants().stream().map(p -> p.participantId()).distinct().count());
    assertEquals(
        100,
        general.participants().stream()
            .flatMap(p -> p.computers().stream())
            .map(c -> c.connectionId())
            .distinct()
            .count());
    assertEquals(80, general.alerts().size());
    assertEquals(280, bundle.events().size());
    assertEquals(80, bundle.manifest().evidence().size());
    assertEquals(general.session().endedAt(), general.session().deadline());
    assertEquals(50, new HashSet<>(bundle.manifest().participationIds()).size());
    assertEquals(280, bundle.events().stream().map(e -> e.event().eventId()).distinct().count());
    var hashes = new HashSet<String>();
    for (var image : bundle.manifest().evidence()) {
      byte[] jpeg = Files.readAllBytes(Mass50Fixture.ROOT.resolve(image.file()));
      assertEquals(image.sha256(), Mass50Fixture.sha256(jpeg));
      assertTrue(hashes.add(image.sha256()), "Cada captura deve ser distinta");
      assertEquals(
          "sessoes/"
              + general.session().id()
              + "/"
              + image.participationId()
              + "/"
              + image.evidenceId()
              + ".jpg",
          image.storageKey());
    }
    try (var server = new Mass50FixtureServer(Mass50Fixture.ROOT, "synthetic-mass50", 0);
        var client =
            new ReportDataClient(
                new ReportApiConfiguration(
                    server.baseUrl(), Duration.ofSeconds(2), Duration.ofSeconds(5)),
                "synthetic-mass50")) {
      assertEquals(general, client.sessionReport(general.session().id()));
      int withoutAlerts = 0;
      var allAlerts = new ArrayList<UUID>();
      for (var individual : bundle.individuals()) {
        var participant = individual.participant();
        assertEquals(
            individual,
            client.participantReport(general.session().id(), participant.participationId()));
        assertEquals(general.session(), individual.session());
        assertTrue(general.participants().contains(participant));
        assertEquals(2, participant.computers().size());
        assertEquals("ended", participant.status());
        if (individual.alerts().isEmpty()) {
          withoutAlerts++;
        }
        var source =
            bundle.events().stream()
                .filter(e -> e.participationId().equals(participant.participationId()))
                .toList();
        assertEquals(
            source.stream().map(Mass50Fixture.SourceEvent::event).toList(), individual.timeline());
        var times = individual.timeline().stream().map(e -> e.occurredAt()).toList();
        assertEquals(times.stream().sorted().toList(), times);
        var sequence = new HashMap<UUID, Long>();
        for (var event : source) {
          assertEquals(participant.participantId(), event.participantId());
          assertEquals(general.session().id(), event.sessionId());
          var computer =
              participant.computers().stream()
                  .filter(c -> c.connectionId().equals(event.connectionId()))
                  .findFirst()
                  .orElseThrow();
          assertFalse(event.event().occurredAt().isBefore(computer.joinedAt()));
          assertFalse(event.event().occurredAt().isAfter(computer.endedAt()));
          assertFalse(event.event().receivedAt().isBefore(event.event().occurredAt()));
          assertEquals(
              sequence.merge(event.connectionId(), 1L, Long::sum).longValue(), event.sequence());
        }
        for (var alert : individual.alerts()) {
          var event =
              source.stream()
                  .filter(e -> e.event().eventId().equals(alert.eventId()))
                  .findFirst()
                  .orElseThrow();
          assertEquals("alert", event.event().classification());
          assertEquals(event.event().evidence(), alert.evidence());
          assertEquals(event.connectionId(), alert.connectionId());
          assertEquals(participant.participantId(), alert.participantId());
          assertEquals(participant.participationId(), alert.participationId());
          assertTrue(general.alerts().contains(alert));
          allAlerts.add(alert.eventId());
        }
      }
      assertEquals(10, withoutAlerts);
      assertEquals(general.alerts().stream().map(a -> a.eventId()).toList(), allAlerts);
    }
  }

  @Test
  void rendersFiftyParticipantsAndPlacesEachImageBesideItsOwnAlert() throws Exception {
    var images = ReportFixture.images(bundle.general(), Mass50Fixture.ROOT.resolve("evidence"));
    byte[] general = new GeneralReportRenderer().render(bundle.general(), images);
    var representative = bundle.individuals().getFirst();
    byte[] individual =
        new IndividualReportRenderer()
            .render(representative.participant().participationId(), representative, images);
    Files.createDirectories(Path.of("target/reports"));
    Files.write(Path.of("target/reports/general-report-50.pdf"), general);
    Files.write(Path.of("target/reports/individual-report-50.pdf"), individual);
    try (var document = Loader.loadPDF(general);
        var personal = Loader.loadPDF(individual)) {
      String text = new PDFTextStripper().getText(document);
      String personalText = new PDFTextStripper().getText(personal);
      for (var participant : bundle.general().participants()) {
        assertTrue(text.contains(participant.name()), participant.name());
        assertTrue(text.contains(participant.registration()), participant.registration());
        if (!participant.participationId().equals(representative.participant().participationId())) {
          assertFalse(personalText.contains(participant.name()));
          assertFalse(personalText.contains(participant.participationId().toString()));
        }
      }
      assertTrue(personalText.contains(representative.participant().name()));
      int previousEvent = -1;
      for (var event : representative.timeline()) {
        int position = personalText.indexOf(event.eventId().toString());
        assertTrue(position > previousEvent, "Eventos do individual em ordem");
        previousEvent = position;
      }
      for (var event : bundle.events()) {
        if (!event.participationId().equals(representative.participant().participationId())) {
          assertFalse(personalText.contains(event.event().eventId().toString()));
        }
      }
      for (var computer : representative.participant().computers()) {
        assertTrue(personalText.contains(computer.hostname()));
      }
      assertTrue(PdfReading.normalized(text).contains("80 capturas disponíveis"));
      assertTrue(PdfReading.normalized(text).contains("40 participantes com alerta"));
      assertFalse(PdfReading.UUID.matcher(PdfReading.body(document)).find());
      assertFalse(PdfReading.UUID.matcher(PdfReading.body(personal)).find());
      assertFalse(text.contains("null"));
      assertFalse(personalText.contains("null"));
      assertEquals(80, verifyImages(document, bundle.manifest().evidence(), true));
      assertEquals(
          2,
          verifyImages(
              personal,
              bundle.manifest().evidence().stream()
                  .filter(
                      e ->
                          e.participationId()
                              .equals(representative.participant().participationId()))
                  .toList(),
              false));
      Files.writeString(
          Path.of("target/reports/mass50-results.txt"),
          "participants=50\nalerts=80\ngeneral.pages="
              + document.getNumberOfPages()
              + "\nindividual.pages="
              + personal.getNumberOfPages()
              + "\ngeneral.images=80\nindividual.images=2\n"
              + "general.sha256="
              + Mass50Fixture.sha256(general)
              + "\nindividual.sha256="
              + Mass50Fixture.sha256(individual)
              + "\n");
      var visual = Files.createDirectories(Path.of("target/reports/revisao-visual"));
      renderPages(document, visual, "geral-50");
      renderPages(personal, visual, "individual-50");
      int participantPages = 0;
      var pages = new PDFTextStripper();
      for (int i = 1; i <= document.getNumberOfPages(); i++) {
        pages.setStartPage(i);
        pages.setEndPage(i);
        String content = pages.getText(document);
        if (content.contains("Participantes") && content.contains("ENTRADA")) {
          participantPages++;
          assertTrue(content.contains("MATRÍCULA"));
          assertTrue(content.contains("SAÍDA"));
          assertTrue(content.contains("20500000"), "A tabela precisa acompanhar o cabeçalho");
        }
        if (content.contains("Alertas por participante")) {
          assertTrue(content.contains("Item associado:"));
          assertTrue(content.contains("Matrícula 20500000"), "Participante repetido na página");
        }
      }
      assertTrue(participantPages > 1);
    }
  }

  private static void renderPages(PDDocument document, Path output, String model)
      throws IOException {
    var renderer = new PDFRenderer(document);
    for (int i = 0; i < document.getNumberOfPages(); i++) {
      ImageIO.write(
          renderer.renderImageWithDPI(i, 100),
          "png",
          output.resolve(model + "-%02d.png".formatted(i + 1)).toFile());
    }
  }

  private static int verifyImages(
      PDDocument document, List<Mass50Fixture.ImageEntry> expected, boolean general)
      throws IOException {
    var byMarker = new HashMap<Integer, Mass50Fixture.ImageEntry>();
    for (var entry : expected) {
      var source = ImageIO.read(Mass50Fixture.ROOT.resolve(entry.file()).toFile());
      assertEquals(null, byMarker.put(marker(source), entry), "Marcador deve ser exclusivo");
    }
    // A imagem fica sob o título do seu alerta, que traz o número #n; a linha #n do apêndice
    // traz os IDs do evento e da captura e, no geral, a matrícula da participação.
    var references = PdfReading.references(document);
    var appendix = PdfReading.normalized(PdfReading.appendix(document));
    var registrations = new HashMap<UUID, String>();
    for (var participant : bundle.general().participants()) {
      registrations.put(participant.participationId(), participant.registration());
    }
    var seen = new HashSet<UUID>();
    for (var page : document.getPages()) {
      var positions = new ImagePositions(page);
      positions.processPage(page);
      for (var positioned : positions.images) {
        var entry = byMarker.get(marker(positioned.image()));
        assertNotNull(entry, "Imagem embutida não corresponde à massa solicitada");
        var source = ImageIO.read(Mass50Fixture.ROOT.resolve(entry.file()).toFile());
        assertTrue(difference(source, positioned.image()) < 6.0, "Conteúdo da captura divergiu");
        assertTrue(seen.add(entry.evidenceId()), "Imagem repetida indevidamente");
        var text = new PDFTextStripperByArea();
        text.addRegion("caption", new Rectangle2D.Double(35, positioned.top() - 70, 525, 70));
        text.extractRegions(page);
        String caption = text.getTextForRegion("caption");
        var numbers = REFERENCE.matcher(caption).results().map(MatchResult::group).toList();
        assertFalse(numbers.isEmpty(), caption);
        String row = references.get(numbers.getLast());
        assertNotNull(row, caption);
        assertTrue(row.contains(entry.evidenceId().toString()), row);
        assertTrue(row.contains(entry.eventId().toString()), row);
        if (general) {
          String registration = registrations.get(entry.participationId());
          assertTrue(row.contains(registration), row);
          assertTrue(appendix.contains(registration + " " + entry.participationId()), registration);
        }
      }
    }
    assertEquals(
        expected.stream()
            .map(Mass50Fixture.ImageEntry::evidenceId)
            .collect(java.util.stream.Collectors.toSet()),
        seen);
    return seen.size();
  }

  private static int marker(BufferedImage image) {
    assertEquals(480, image.getWidth());
    assertEquals(270, image.getHeight());
    int marker = 0;
    for (int bit = 0; bit < 8; bit++) {
      int rgb = image.getRGB(35 + bit * 55, 25);
      int brightness = ((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255);
      if (brightness < 3 * 128) {
        marker |= 1 << bit;
      }
    }
    return marker;
  }

  private static double difference(BufferedImage expected, BufferedImage actual) {
    long difference = 0;
    for (int y = 0; y < expected.getHeight(); y++) {
      for (int x = 0; x < expected.getWidth(); x++) {
        int left = expected.getRGB(x, y);
        int right = actual.getRGB(x, y);
        for (int shift = 0; shift <= 16; shift += 8) {
          difference += Math.abs(((left >> shift) & 255) - ((right >> shift) & 255));
        }
      }
    }
    return difference / (double) (expected.getWidth() * expected.getHeight() * 3);
  }

  private record PositionedImage(BufferedImage image, double top) {}

  private static final class ImagePositions extends PDFGraphicsStreamEngine {
    private final List<PositionedImage> images = new ArrayList<>();

    ImagePositions(PDPage page) {
      super(page);
    }

    @Override
    public void drawImage(PDImage image) throws IOException {
      if (!ReportFixture.isCapture(image)) {
        return;
      }
      var matrix = getGraphicsState().getCurrentTransformationMatrix();
      images.add(
          new PositionedImage(
              image.getImage(),
              getPage().getMediaBox().getHeight()
                  - matrix.getTranslateY()
                  - matrix.getScalingFactorY()));
    }

    @Override
    public void appendRectangle(Point2D a, Point2D b, Point2D c, Point2D d) {}

    @Override
    public void clip(int rule) {}

    @Override
    public void moveTo(float x, float y) {}

    @Override
    public void lineTo(float x, float y) {}

    @Override
    public void curveTo(float a, float b, float c, float d, float e, float f) {}

    @Override
    public Point2D getCurrentPoint() {
      return new Point2D.Float();
    }

    @Override
    public void closePath() {}

    @Override
    public void endPath() {}

    @Override
    public void strokePath() {}

    @Override
    public void fillPath(int rule) {}

    @Override
    public void fillAndStrokePath(int rule) {}

    @Override
    public void shadingFill(COSName name) {}
  }
}
