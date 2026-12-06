package br.edu.argos.report.storage;

import br.edu.argos.report.messaging.ReportProcessor.StoredReport;
import br.edu.argos.report.messaging.ReportRequest;
import br.edu.argos.report.model.SessionReportData.ReportEvidence;
import br.edu.argos.report.resilience.ReportCircuits;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** Lê evidências, consulta metadados e grava PDFs. */
public final class S3ReportStorage implements AutoCloseable {
  private final S3Client client;
  private final S3StorageConfiguration configuration;
  private final CircuitBreaker circuit;

  /** O adaptador assume a responsabilidade por fechar este cliente. */
  public S3ReportStorage(S3Client client, S3StorageConfiguration configuration) {
    this(client, configuration, ReportCircuits.minio());
  }

  public S3ReportStorage(
      S3Client client, S3StorageConfiguration configuration, CircuitBreaker circuit) {
    this.circuit = Objects.requireNonNull(circuit);
    this.client = Objects.requireNonNull(client);
    this.configuration = Objects.requireNonNull(configuration);
  }

  public Map<String, BufferedImage> resolveImages(Collection<ReportEvidence> evidenceList)
      throws IOException {
    var images = new HashMap<String, BufferedImage>();
    for (var evidence : evidenceList) {
      if (evidence != null && evidence.available()) {
        images.put(evidence.storageKey(), readJpeg(evidence));
      }
    }
    return Map.copyOf(images);
  }

  public BufferedImage readJpeg(ReportEvidence evidence) throws IOException {
    Objects.requireNonNull(evidence);
    if (!evidence.available() || evidence.storageKey() == null || evidence.storageKey().isBlank()) {
      throw new IllegalArgumentException("Evidência indisponível ou sem chave");
    }
    byte[] bytes =
        circuit.executeSupplier(
            () ->
                client
                    .getObjectAsBytes(
                        request ->
                            request
                                .bucket(configuration.evidenceBucket())
                                .key(evidence.storageKey()))
                    .asByteArray());
    if (!sha256(bytes).equalsIgnoreCase(evidence.sha256())) {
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
    return image;
  }

  /** Consulta somente os metadados do objeto atual. */
  public Optional<StoredReport> findPdf(ReportRequest request) {
    String key = StoredReport.keyFor(request.sessionId(), request.reportId());
    return circuit.executeSupplier(
        () -> {
          Map<String, String> metadata;
          try {
            metadata =
                client
                    .headObject(query -> query.bucket(configuration.reportsBucket()).key(key))
                    .metadata();
          } catch (S3Exception failure) {
            if (failure.statusCode() == 404) {
              return Optional.empty();
            }
            throw failure;
          }
          return Optional.of(
              new StoredReport(
                  key, metadata.get("sha256"), Integer.parseInt(metadata.get("pages"))));
        });
  }

  /** Retorna os metadados somente após o PutObject completar. */
  public StoredReport storePdf(UUID sessionId, UUID reportId, byte[] pdf) throws IOException {
    Objects.requireNonNull(sessionId);
    Objects.requireNonNull(reportId);
    Objects.requireNonNull(pdf);
    int pages;
    try (var document = Loader.loadPDF(pdf)) {
      pages = document.getNumberOfPages();
    }
    String key = StoredReport.keyFor(sessionId, reportId);
    var stored = new StoredReport(key, sha256(pdf), pages);
    circuit.executeSupplier(
        () ->
            client.putObject(
                request ->
                    request
                        .bucket(configuration.reportsBucket())
                        .key(key)
                        .contentType("application/pdf")
                        .metadata(
                            Map.of("sha256", stored.sha256(), "pages", Integer.toString(pages))),
                RequestBody.fromBytes(pdf)));
    return stored;
  }

  static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException("SHA-256 não disponível", impossible);
    }
  }

  @Override
  public void close() {
    client.close();
  }
}
