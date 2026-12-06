package br.edu.argos.report;

import br.edu.argos.report.model.ParticipantReportData;
import br.edu.argos.report.model.SessionReportData;
import br.edu.argos.report.model.SessionReportData.ReportEvidence;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;

/** Carregamento exclusivo da massa sintética; não faz parte do serviço. */
final class ReportFixture {
  static final Path ROOT = Path.of("src/test/resources/fixtures/general");

  private ReportFixture() {}

  static boolean isCapture(PDImage image) {
    return image.getWidth() != 816 || image.getHeight() != 196;
  }

  static SessionReportData data() throws IOException {
    return JsonMapper.builder()
        .addModule(new JavaTimeModule())
        .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
        .build()
        .readValue(ROOT.resolve("session-report-data.json").toFile(), SessionReportData.class);
  }

  static Map<String, BufferedImage> images(SessionReportData data, Path root)
      throws IOException, NoSuchAlgorithmException {
    return images(data.alerts().stream().map(alert -> alert.evidence()).toList(), root);
  }

  static ParticipantReportData individualData() throws IOException {
    return JsonMapper.builder()
        .addModule(new JavaTimeModule())
        .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
        .build()
        .readValue(
            Path.of("src/test/resources/fixtures/individual/participant-report-data.json").toFile(),
            ParticipantReportData.class);
  }

  static Map<String, BufferedImage> images(List<ReportEvidence> evidenceList, Path root)
      throws IOException, NoSuchAlgorithmException {
    var result = new HashMap<String, BufferedImage>();
    var base = root.toAbsolutePath().normalize();
    for (var evidence : evidenceList) {
      if (evidence == null || !evidence.available()) {
        continue;
      }
      var path = base.resolve(evidence.storageKey()).normalize();
      if (!path.startsWith(base) || !Files.isRegularFile(path)) {
        throw new IOException("JPEG disponível ausente ou fora da massa local");
      }
      byte[] bytes = Files.readAllBytes(path);
      String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
      if (!hash.equalsIgnoreCase(evidence.sha256())) {
        throw new IOException("SHA-256 da evidência divergente");
      }
      if (bytes.length < 3
          || bytes[0] != (byte) 0xff
          || bytes[1] != (byte) 0xd8
          || bytes[2] != (byte) 0xff) {
        throw new IOException("Evidência não é JPEG");
      }
      BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
      if (image == null) {
        throw new IOException("JPEG inválido");
      }
      result.put(evidence.storageKey(), image);
    }
    return result;
  }
}
