package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;

class EvidenceImageTest {
  @Test
  void preservesSmallImagesAndPortraitProportions() {
    var small = new BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB);
    org.junit.jupiter.api.Assertions.assertSame(small, EvidenceImages.fit(small));
    var portrait = EvidenceImages.fit(new BufferedImage(1440, 2560, BufferedImage.TYPE_INT_RGB));
    assertEquals(1073, portrait.getWidth());
    assertEquals(1908, portrait.getHeight());
  }

  @Test
  void measuresEmbeddedJpegInBothReports() throws Exception {
    Path output = Path.of("target/reports/r4");
    Files.createDirectories(output);
    var source = new BufferedImage(2560, 1440, BufferedImage.TYPE_INT_RGB);
    var graphics = source.createGraphics();
    graphics.setColor(Color.WHITE);
    graphics.fillRect(0, 0, 2560, 1440);
    graphics.setColor(Color.BLACK);
    graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 48));
    for (int y = 100; y < 1440; y += 120) {
      graphics.drawString("ARGOS - Evidencia sintetica R4 - Linha " + y, 80, y);
    }
    graphics.dispose();
    Path jpeg = output.resolve("original.jpg");
    ImageIO.write(source, "jpg", jpeg.toFile());
    byte[] originalBytes = Files.readAllBytes(jpeg);
    var original = ImageIO.read(jpeg.toFile());
    var general = ReportFixture.data();
    var individual = ReportFixture.individualData();
    var key = general.alerts().getFirst().evidence().storageKey();
    var images = Map.of(key, original);
    inspect(output, "general", new GeneralReportRenderer().render(general, images));
    inspect(
        output,
        "individual",
        new IndividualReportRenderer()
            .render(individual.participant().participationId(), individual, images));
    org.junit.jupiter.api.Assertions.assertArrayEquals(originalBytes, Files.readAllBytes(jpeg));
    assertEquals(2560, original.getWidth());
    assertEquals(1440, original.getHeight());
  }

  private static void inspect(Path output, String type, byte[] pdf) throws Exception {
    Files.write(output.resolve(type + ".pdf"), pdf);
    try (var document = Loader.loadPDF(pdf)) {
      int count = 0;
      for (int i = 0; i < document.getNumberOfPages(); i++) {
        var resources = document.getPage(i).getResources();
        for (var name : resources.getXObjectNames()) {
          if (resources.getXObject(name) instanceof PDImageXObject image
              && ReportFixture.isCapture(image)) {
            count++;
            assertEquals(1073, image.getWidth());
            assertEquals(604, image.getHeight());
            ImageIO.write(
                new PDFRenderer(document).renderImageWithDPI(i, 150),
                "png",
                output.resolve(type + "-evidence.png").toFile());
          }
        }
      }
      assertEquals(1, count);
    }
  }
}
