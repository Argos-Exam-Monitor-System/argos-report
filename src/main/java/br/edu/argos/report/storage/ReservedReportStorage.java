package br.edu.argos.report.storage;

import static br.edu.argos.report.backend.ReportReservationClient.requireVersion;

import br.edu.argos.report.backend.ReportReservationClient.Finalization;
import br.edu.argos.report.backend.ReportReservationClient.Pdf;
import br.edu.argos.report.messaging.ReservedReportGeneration.CheckLease;
import br.edu.argos.report.resilience.ReportCircuits;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

/** A referência temporária sempre identifica uma versão; o destino aceita somente criação. */
public final class ReservedReportStorage implements AutoCloseable {
  private final S3Client client;
  private final String reportsBucket;
  private final String temporaryBucket;
  private final CircuitBreaker circuit = ReportCircuits.minio();

  public ReservedReportStorage(
      S3Client client, S3StorageConfiguration configuration, String temporaryBucket) {
    this.client = Objects.requireNonNull(client);
    reportsBucket = configuration.reportsBucket();
    if (temporaryBucket == null
        || temporaryBucket.isBlank()
        || temporaryBucket.equals(reportsBucket)
        || temporaryBucket.equals(configuration.evidenceBucket())) {
      throw new IllegalArgumentException("Bucket temporário inválido");
    }
    this.temporaryBucket = temporaryBucket;
  }

  public record ObjectVersion(Pdf pdf, String version) {
    public ObjectVersion {
      Objects.requireNonNull(pdf);
      requireVersion(version);
    }
  }

  public record Temporary(String key, String version, Pdf pdf) {}

  public Optional<ObjectVersion> head(String key) {
    return circuit.executeSupplier(
        () -> {
          try {
            var head = client.headObject(request -> request.bucket(reportsBucket).key(key));
            return Optional.of(
                new ObjectVersion(
                    new Pdf(
                        key,
                        head.metadata().get("sha256"),
                        head.contentLength(),
                        Integer.parseInt(head.metadata().get("pages"))),
                    head.versionId()));
          } catch (S3Exception exception) {
            if (exception.statusCode() == 404) {
              return Optional.empty();
            }
            throw exception;
          }
        });
  }

  public Temporary stage(UUID reportId, String definitiveKey, byte[] bytes) throws IOException {
    var pdf = describe(definitiveKey, bytes);
    String key = "tmp/" + reportId + "/" + UUID.randomUUID() + ".pdf";
    var response =
        circuit.executeSupplier(
            () ->
                client.putObject(
                    put(temporaryBucket, key, pdf).build(), RequestBody.fromBytes(bytes)));
    return new Temporary(key, requireVersion(response.versionId()), pdf);
  }

  public byte[] readTemporary(UUID reportId, Finalization pending) throws IOException {
    if (!pending.temporaryKey().startsWith("tmp/" + reportId + "/")) {
      throw new IOException("A referência temporária pertence a outro relatório");
    }
    var object =
        circuit.executeSupplier(
            () ->
                client.getObjectAsBytes(
                    request ->
                        request
                            .bucket(temporaryBucket)
                            .key(pending.temporaryKey())
                            .versionId(pending.temporaryVersion())));
    byte[] bytes = object.asByteArray();
    if (!pending.temporaryVersion().equals(object.response().versionId())
        || !pending.pdf().equals(describe(pending.pdf().storageKey(), bytes))) {
      throw new IOException("A versão temporária diverge da finalização registrada");
    }
    return bytes;
  }

  public byte[] verifyDefinitive(ObjectVersion expected) throws IOException {
    var object = readDefinitive(expected.pdf());
    if (!expected.version().equals(object.response().versionId())) {
      throw new IOException("O ID da versão definitiva diverge da finalização registrada");
    }
    return object.asByteArray();
  }

  public ObjectVersion reconcile(Pdf expected) throws IOException {
    ResponseBytes<GetObjectResponse> object;
    try {
      object = readDefinitive(expected);
    } catch (SdkClientException uncertain) {
      // A leitura é idempotente. Após a disputa, a primeira conexão pode falhar.
      object = readDefinitive(expected);
    }
    return new ObjectVersion(expected, object.response().versionId());
  }

  private ResponseBytes<GetObjectResponse> readDefinitive(Pdf expected) throws IOException {
    var object =
        circuit.executeSupplier(
            () ->
                client.getObjectAsBytes(
                    request -> request.bucket(reportsBucket).key(expected.storageKey())));
    if (!expected.equals(describe(expected.storageKey(), object.asByteArray()))
        || !expected.sha256().equals(object.response().metadata().get("sha256"))
        || !Integer.toString(expected.pages()).equals(object.response().metadata().get("pages"))) {
      throw new IOException("A versão definitiva diverge da finalização registrada");
    }
    return object;
  }

  public Optional<ObjectVersion> create(Pdf pdf, byte[] bytes, CheckLease check)
      throws InterruptedException {

    try {
      return createWithPut(pdf, bytes);
    } catch (S3Exception failure) {
      // A versão MinIO da Infra devolve NoSuchKey no PUT condicional com Object Lock.
      if (failure.statusCode() != 404
          || failure.awsErrorDetails() == null
          || !"NoSuchKey".equals(failure.awsErrorDetails().errorCode())) {
        throw failure;
      }
      return createWithMultipart(pdf, bytes, check);
    }
  }

  private Optional<ObjectVersion> createWithPut(Pdf pdf, byte[] bytes) {
    return circuit.executeSupplier(
        () -> {
          try {
            var response =
                client.putObject(
                    put(reportsBucket, pdf.storageKey(), pdf).ifNoneMatch("*").build(),
                    RequestBody.fromBytes(bytes));
            return Optional.of(new ObjectVersion(pdf, response.versionId()));
          } catch (S3Exception exception) {
            if (exception.statusCode() == 409 || exception.statusCode() == 412) {
              return Optional.empty();
            }
            throw exception;
          }
        });
  }

  private Optional<ObjectVersion> createWithMultipart(Pdf pdf, byte[] bytes, CheckLease check)
      throws InterruptedException {
    check.verify();
    String upload =
        circuit
            .executeSupplier(
                () ->
                    client.createMultipartUpload(
                        request ->
                            request
                                .bucket(reportsBucket)
                                .key(pdf.storageKey())
                                .contentType("application/pdf")
                                .metadata(metadata(pdf))))
            .uploadId();
    check.verify();
    String etag =
        circuit
            .executeSupplier(
                () ->
                    client.uploadPart(
                        request ->
                            request
                                .bucket(reportsBucket)
                                .key(pdf.storageKey())
                                .uploadId(upload)
                                .partNumber(1),
                        RequestBody.fromBytes(bytes)))
            .eTag();
    check.verify();
    return circuit.executeSupplier(
        () -> {
          try {
            var completed =
                client.completeMultipartUpload(
                    request ->
                        request
                            .bucket(reportsBucket)
                            .key(pdf.storageKey())
                            .uploadId(upload)
                            .ifNoneMatch("*")
                            .overrideConfiguration(http -> http.putHeader("Connection", "close"))
                            .multipartUpload(
                                parts ->
                                    parts.parts(
                                        List.of(
                                            CompletedPart.builder()
                                                .partNumber(1)
                                                .eTag(etag)
                                                .build()))));
            return Optional.of(new ObjectVersion(pdf, completed.versionId()));
          } catch (S3Exception failure) {
            if (failure.statusCode() == 409 || failure.statusCode() == 412) {
              return Optional.empty();
            }
            throw failure;
          }
        });
  }

  private static PutObjectRequest.Builder put(String bucket, String key, Pdf pdf) {
    return PutObjectRequest.builder()
        .bucket(bucket)
        .key(key)
        .contentType("application/pdf")
        .metadata(metadata(pdf));
  }

  private static Map<String, String> metadata(Pdf pdf) {
    return Map.of("sha256", pdf.sha256(), "pages", Integer.toString(pdf.pages()));
  }

  private static Pdf describe(String key, byte[] bytes) throws IOException {
    try (var document = Loader.loadPDF(bytes)) {
      return new Pdf(key, S3ReportStorage.sha256(bytes), bytes.length, document.getNumberOfPages());
    }
  }

  @Override
  public void close() {
    client.close();
  }
}
