package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.edu.argos.report.backend.ReportApiConfiguration;
import br.edu.argos.report.backend.ReportDataClient;
import br.edu.argos.report.messaging.ReportProcessor.StoredReport;
import br.edu.argos.report.messaging.ReportRequest;
import br.edu.argos.report.model.SessionReportData.ReportEvidence;
import br.edu.argos.report.storage.S3ReportStorage;
import br.edu.argos.report.storage.S3StorageConfiguration;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** Armazenamento real; provisionamento e massa existem somente nos testes. */
class MinioStorageTest {
  private static final String SERVER_RELEASE = "RELEASE.2025-09-06T17-38-46Z";
  private static final String CLIENT_RELEASE = "RELEASE.2024-10-29T15-34-59Z";
  private static final String EVIDENCE_BUCKET = "argos-evidence";
  private static final String REPORTS_BUCKET = "argos-relatorios";
  private static final String ADMIN_KEY = "fixture-admin";
  private static final String ADMIN_SECRET = UUID.randomUUID().toString();
  private static final String REPORT_KEY = "fixture-report";
  private static final String REPORT_SECRET = UUID.randomUUID().toString();
  private static final Network NETWORK = Network.newNetwork();
  private static final GenericContainer<?> MINIO =
      new GenericContainer<>(image("server"))
          .withNetwork(NETWORK)
          .withNetworkAliases("minio")
          .withEnv("MINIO_ROOT_USER", ADMIN_KEY)
          .withEnv("MINIO_ROOT_PASSWORD", ADMIN_SECRET)
          .withCommand("server", "/data")
          .withExposedPorts(9000)
          .waitingFor(Wait.forHttp("/minio/health/ready").forPort(9000))
          .withStartupTimeout(Duration.ofMinutes(2));
  private static final GenericContainer<?> MC =
      new GenericContainer<>(image("client"))
          .withNetwork(NETWORK)
          .withCreateContainerCmdModifier(command -> command.withEntrypoint("/bin/sh"))
          .withCommand("-c", "tail -f /dev/null")
          .withEnv(
              Map.of(
                  "MINIO_ROOT_USER",
                  ADMIN_KEY,
                  "MINIO_ROOT_PASSWORD",
                  ADMIN_SECRET,
                  "MINIO_EVIDENCE_BUCKET",
                  EVIDENCE_BUCKET,
                  "MINIO_REPORTS_BUCKET",
                  REPORTS_BUCKET,
                  "MINIO_API_ACCESS_KEY",
                  "fixture-api",
                  "MINIO_API_SECRET_KEY",
                  UUID.randomUUID().toString(),
                  "MINIO_EVIDENCIAS_ACCESS_KEY",
                  "fixture-evidence",
                  "MINIO_EVIDENCIAS_SECRET_KEY",
                  UUID.randomUUID().toString(),
                  "MINIO_RELATORIOS_ACCESS_KEY",
                  REPORT_KEY,
                  "MINIO_RELATORIOS_SECRET_KEY",
                  REPORT_SECRET))
          .withCopyFileToContainer(
              MountableFile.forClasspathResource("minio/provision.sh"), "/provision.sh")
          .withCopyFileToContainer(
              MountableFile.forClasspathResource("minio/api-read.json"), "/policies/api-read.json")
          .withCopyFileToContainer(
              MountableFile.forClasspathResource("minio/evidencias-write.json"),
              "/policies/evidencias-write.json")
          .withCopyFileToContainer(
              MountableFile.forClasspathResource("minio/relatorios-read-write.json"),
              "/policies/relatorios-read-write.json");
  private static S3Client observer;
  private static S3StorageConfiguration settings;
  private static S3ReportStorage storage;
  private static ReportEvidence evidence;
  private static byte[] jpeg;

  private static java.util.concurrent.Future<String> image(String target) {
    return new org.testcontainers.utility.LazyFuture<>() {
      @Override
      protected String resolve() {
        return MinioTestImages.build(target, SERVER_RELEASE, CLIENT_RELEASE);
      }
    };
  }

  @BeforeAll
  static void provision() throws Exception {
    MINIO.start();
    MC.start();
    var provisioned = MC.execInContainer("/bin/sh", "/provision.sh");
    assertEquals(0, provisioned.getExitCode(), "Provisionamento T08 deve completar");
    settings =
        new S3StorageConfiguration(
            URI.create("http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000)),
            Region.US_EAST_1,
            EVIDENCE_BUCKET,
            REPORTS_BUCKET);
    observer =
        settings.createClient(
            StaticCredentialsProvider.create(AwsBasicCredentials.create(ADMIN_KEY, ADMIN_SECRET)));
    // Mesmo caminho de configuração externa da aplicação, sem usar credenciais do ambiente local.
    storage =
        S3StorageConfiguration.open(
            Map.of(
                "MINIO_ENDPOINT",
                settings.endpoint().toString(),
                "MINIO_REGION",
                settings.region().id(),
                "MINIO_EVIDENCE_BUCKET",
                EVIDENCE_BUCKET,
                "MINIO_REPORTS_BUCKET",
                REPORTS_BUCKET,
                "MINIO_RELATORIOS_ACCESS_KEY",
                REPORT_KEY,
                "MINIO_RELATORIOS_SECRET_KEY",
                REPORT_SECRET));
    evidence = ReportFixture.data().alerts().getFirst().evidence();
    jpeg =
        Files.readAllBytes(ReportFixture.ROOT.resolve("evidence").resolve(evidence.storageKey()));
    observer.putObject(
        request ->
            request.bucket(EVIDENCE_BUCKET).key(evidence.storageKey()).contentType("image/jpeg"),
        RequestBody.fromBytes(jpeg));
    assertEquals(evidence.sha256(), hash(jpeg));
    assertEquals(
        "Enabled",
        observer
            .getObjectLockConfiguration(request -> request.bucket(REPORTS_BUCKET))
            .objectLockConfiguration()
            .objectLockEnabledAsString());
  }

  @AfterAll
  static void close() {
    if (storage != null) {
      storage.close();
    }
    if (observer != null) {
      observer.close();
    }
    MC.stop();
    MINIO.stop();
    NETWORK.close();
  }

  @Test
  void resizingValidatedLargeJpegLeavesMinioOriginalUnchanged() throws Exception {
    var image =
        new java.awt.image.BufferedImage(2560, 1440, java.awt.image.BufferedImage.TYPE_INT_RGB);
    var bytes = new java.io.ByteArrayOutputStream();
    javax.imageio.ImageIO.write(image, "jpg", bytes);
    byte[] original = bytes.toByteArray();
    String key = "sessoes/r4/large.jpg";
    var uploaded =
        observer.putObject(
            request -> request.bucket(EVIDENCE_BUCKET).key(key).contentType("image/jpeg"),
            RequestBody.fromBytes(original));
    var large = new ReportEvidence(UUID.randomUUID(), key, hash(original), "received");
    var decoded = storage.readJpeg(large);
    assertEquals(2560, decoded.getWidth());
    var reduced = EvidenceImages.fit(decoded);
    assertEquals(1073, reduced.getWidth());
    assertEquals(604, reduced.getHeight());
    assertThrows(
        IOException.class,
        () ->
            storage.readJpeg(
                new ReportEvidence(large.evidenceId(), key, "0".repeat(64), "received")));
    var retained = observer.getObjectAsBytes(request -> request.bucket(EVIDENCE_BUCKET).key(key));
    assertArrayEquals(original, retained.asByteArray());
    assertEquals(large.sha256(), hash(retained.asByteArray()));
    assertEquals(uploaded.versionId(), retained.response().versionId());
  }

  @Test
  void readsJpegAndStoresGeneralPdf() throws Exception {
    var data = ReportFixture.data();
    var images =
        storage.resolveImages(data.alerts().stream().map(alert -> alert.evidence()).toList());
    assertEquals(1, images.size());
    assertEquals(960, images.get(evidence.storageKey()).getWidth());
    assertEquals(540, images.get(evidence.storageKey()).getHeight());
    byte[] pdf = new GeneralReportRenderer().render(data, images);
    var reportId = UUID.fromString("a0000000-0000-4000-8000-000000000001");
    var stored = storage.storePdf(data.session().id(), reportId, pdf);
    String text = verifyStored(data.session().id(), reportId, stored, pdf, "general");
    for (var name : List.of("Ana Sintética", "Bruno Exemplo", "Carla Sem Alerta")) {
      assertTrue(text.contains(name), name);
    }
  }

  @Test
  void loadsMass50EvidenceAndProcessesBothT51Projections() throws Exception {
    var mass = Mass50Fixture.write(Mass50Fixture.ROOT);
    for (var image : mass.manifest().evidence()) {
      byte[] jpegBytes = Files.readAllBytes(Mass50Fixture.ROOT.resolve(image.file()));
      assertEquals(image.sha256(), hash(jpegBytes));
      observer.putObject(
          request ->
              request.bucket(EVIDENCE_BUCKET).key(image.storageKey()).contentType("image/jpeg"),
          RequestBody.fromBytes(jpegBytes));
    }
    try (var server = new Mass50FixtureServer(Mass50Fixture.ROOT, "synthetic-mass50", 0);
        var api =
            new ReportDataClient(
                new ReportApiConfiguration(
                    server.baseUrl(), Duration.ofSeconds(2), Duration.ofSeconds(10)),
                "synthetic-mass50")) {
      var processor = new DefaultReportProcessor(api, storage);
      for (String type : List.of("general", "individual")) {
        var request =
            new ReportRequest(
                Mass50Fixture.id("report/" + type),
                mass.manifest().sessionId(),
                type.equals("individual") ? mass.manifest().representativeParticipationId() : null,
                type,
                mass.manifest().teacherId(),
                Instant.parse("2026-12-04T15:10:00Z"));
        var stored = processor.generateAndStore(request);
        assertEquals(
            "relatorios/" + request.sessionId() + "/" + request.reportId() + ".pdf",
            stored.storageKey());
        var object =
            observer.getObjectAsBytes(
                query -> query.bucket(REPORTS_BUCKET).key(stored.storageKey()));
        assertEquals("application/pdf", object.response().contentType());
        assertEquals(stored.sha256(), hash(object.asByteArray()));
        try (var document = Loader.loadPDF(object.asByteArray())) {
          assertEquals(stored.pages(), document.getNumberOfPages());
          String text = new PDFTextStripper().getText(document);
          assertTrue(text.contains("Sintético 001"));
          assertEquals(type.equals("general"), text.contains("Sintético 050"));
        }
        Files.createDirectories(Path.of("target/reports"));
        Files.write(
            Path.of("target/reports/" + type + "-report-50-minio.pdf"), object.asByteArray());
      }
    }
  }

  @Test
  void readsJpegAndStoresIndividualPdf() throws Exception {
    var data = ReportFixture.individualData();
    var images =
        storage.resolveImages(data.timeline().stream().map(event -> event.evidence()).toList());
    byte[] pdf =
        new IndividualReportRenderer().render(data.participant().participationId(), data, images);
    var reportId = UUID.fromString("a0000000-0000-4000-8000-000000000002");
    var stored = storage.storePdf(data.session().id(), reportId, pdf);
    String text = verifyStored(data.session().id(), reportId, stored, pdf, "individual");
    assertTrue(text.contains("Ana Sintética"));
    assertTrue(text.contains("LAB-1"));
    assertTrue(text.contains("LAB-4"));
    assertFalse(text.contains("Bruno Exemplo"));
    assertFalse(text.contains("Carla Sem Alerta"));
  }

  private static String verifyStored(
      UUID sessionId, UUID reportId, StoredReport stored, byte[] expected, String name)
      throws Exception {
    String key = "relatorios/" + sessionId + "/" + reportId + ".pdf";
    assertEquals(key, stored.storageKey());
    var downloaded = observer.getObjectAsBytes(request -> request.bucket(REPORTS_BUCKET).key(key));
    byte[] actual = downloaded.asByteArray();
    assertArrayEquals(expected, actual);
    assertEquals("application/pdf", downloaded.response().contentType());
    assertEquals(hash(actual), stored.sha256());
    assertEquals(stored.sha256(), downloaded.response().metadata().get("sha256"));
    assertEquals(Integer.toString(stored.pages()), downloaded.response().metadata().get("pages"));
    assertNotNull(downloaded.response().versionId());
    Path output = Path.of("target/reports");
    Files.createDirectories(output);
    Files.write(output.resolve(name + "-report-minio.pdf"), actual);
    Files.writeString(
        output.resolve(name + "-report-minio.txt"),
        "bucket="
            + REPORTS_BUCKET
            + "\nkey="
            + key
            + "\nsha256="
            + stored.sha256()
            + "\npages="
            + stored.pages()
            + "\ncontent-type=application/pdf\n");
    try (var document = Loader.loadPDF(actual)) {
      assertEquals(document.getNumberOfPages(), stored.pages());
      int images = 0;
      for (var page : document.getPages()) {
        for (var resource : page.getResources().getXObjectNames()) {
          if (page.getResources().getXObject(resource) instanceof PDImageXObject image
              && ReportFixture.isCapture(image)) {
            images++;
            assertEquals(960, image.getWidth());
            assertEquals(540, image.getHeight());
          }
        }
      }
      assertEquals(1, images);
      String text = new PDFTextStripper().getText(document);
      assertTrue(text.contains("Avaliação sintética de Programação"));
      assertTrue(text.contains(evidence.evidenceId().toString()));
      return text;
    }
  }

  @Test
  void missingAvailableJpegAbortsBeforeUpload() throws Exception {
    var missing =
        new ReportEvidence(UUID.randomUUID(), "sessoes/missing.jpg", evidence.sha256(), "received");
    var data = ReportFixture.data();
    var reportId = UUID.randomUUID();
    var failure =
        assertThrows(
            S3Exception.class,
            () -> {
              var images = storage.resolveImages(List.of(missing));
              storage.storePdf(
                  data.session().id(), reportId, new GeneralReportRenderer().render(data, images));
            });
    assertEquals(404, failure.statusCode());
    assertEquals("NoSuchKey", failure.awsErrorDetails().errorCode());
    var absent =
        assertThrows(
            S3Exception.class,
            () ->
                observer.headObject(
                    request ->
                        request
                            .bucket(REPORTS_BUCKET)
                            .key("relatorios/" + data.session().id() + "/" + reportId + ".pdf")));
    assertEquals(404, absent.statusCode());
  }

  @Test
  void rejectsEvidenceWithMismatchedHash() {
    var mismatch =
        new ReportEvidence(
            evidence.evidenceId(), evidence.storageKey(), "0".repeat(64), "received");
    assertThrows(IOException.class, () -> storage.readJpeg(mismatch));
  }

  @Test
  void reportPolicyForbidsWritingOutsidePrefixAndChangingEvidence() {
    denied(
        probe ->
            probe.putObject(
                request -> request.bucket(REPORTS_BUCKET).key("outside/report.pdf"),
                RequestBody.fromString("synthetic-forbidden")));
    denied(
        probe ->
            probe.putObject(
                request -> request.bucket(EVIDENCE_BUCKET).key(evidence.storageKey()),
                RequestBody.fromBytes(jpeg)));
    denied(
        probe ->
            probe.deleteObject(
                request -> request.bucket(EVIDENCE_BUCKET).key(evidence.storageKey())));
  }

  @Test
  void reportPolicyCanReadCurrentPdfOnlyInsidePrefix() throws Exception {
    var data = ReportFixture.data();
    byte[] pdf =
        new GeneralReportRenderer()
            .render(
                data,
                storage.resolveImages(
                    data.alerts().stream().map(alert -> alert.evidence()).toList()));
    var stored = storage.storePdf(data.session().id(), UUID.randomUUID(), pdf);
    try (var probe =
        settings.createClient(
            StaticCredentialsProvider.create(
                AwsBasicCredentials.create(REPORT_KEY, REPORT_SECRET)))) {
      var head =
          probe.headObject(request -> request.bucket(REPORTS_BUCKET).key(stored.storageKey()));
      assertEquals(stored.sha256(), head.metadata().get("sha256"));
      assertEquals(Integer.toString(stored.pages()), head.metadata().get("pages"));
      assertArrayEquals(
          pdf,
          probe
              .getObjectAsBytes(request -> request.bucket(REPORTS_BUCKET).key(stored.storageKey()))
              .asByteArray());
    }
    String outside = "outros/" + UUID.randomUUID() + ".pdf";
    observer.putObject(
        request -> request.bucket(REPORTS_BUCKET).key(outside), RequestBody.fromBytes(pdf));
    denied(probe -> probe.headObject(request -> request.bucket(REPORTS_BUCKET).key(outside)));
    denied(probe -> probe.getObjectAsBytes(request -> request.bucket(REPORTS_BUCKET).key(outside)));
    denied(
        probe ->
            probe.listObjectsV2(request -> request.bucket(REPORTS_BUCKET).prefix("relatorios/")));
    denied(
        probe ->
            probe.deleteObject(request -> request.bucket(REPORTS_BUCKET).key(stored.storageKey())));
  }

  private static void denied(java.util.function.Consumer<S3Client> operation) {
    // Cada sondagem de permissão tem uma conexão própria, sem retry de HEAD negado.
    try (var probe =
        settings.createClient(
            StaticCredentialsProvider.create(
                AwsBasicCredentials.create(REPORT_KEY, REPORT_SECRET)))) {
      assertEquals(
          403, assertThrows(S3Exception.class, () -> operation.accept(probe)).statusCode());
    }
  }

  private static String hash(byte[] bytes) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  }
}
