package br.edu.argos.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import br.edu.argos.report.storage.ReservedReportStorage;
import br.edu.argos.report.storage.S3ReportStorage;
import br.edu.argos.report.storage.S3StorageConfiguration;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import java.net.URI;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Future;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.LazyFuture;
import org.testcontainers.utility.MountableFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketVersioningStatus;

/** Infraestrutura isolada e credenciais de provisionamento exclusivas dos testes de fluxo. */
final class ReportFlowEnvironment implements AutoCloseable {
  static final String EVIDENCE_BUCKET = "argos-evidence";
  static final String REPORTS_BUCKET = "argos-relatorios";
  static final String TEMPORARY_BUCKET = "argos-relatorios-temporarios";
  private final String adminSecret = UUID.randomUUID().toString();
  private final String evidenceSecret = UUID.randomUUID().toString();
  private final String reportSecret = UUID.randomUUID().toString();
  private final String rabbitSecret = UUID.randomUUID().toString();
  private final Network network = Network.newNetwork();
  private final GenericContainer<?> minio =
      new GenericContainer<>(image("server"))
          .withNetwork(network)
          .withNetworkAliases("minio")
          .withEnv("MINIO_ROOT_USER", "fixture-admin")
          .withEnv("MINIO_ROOT_PASSWORD", adminSecret)
          .withCommand("server", "/data")
          .withExposedPorts(9000)
          .waitingFor(Wait.forHttp("/minio/health/ready").forPort(9000))
          .withStartupTimeout(Duration.ofMinutes(2));
  private final GenericContainer<?> mc =
      new GenericContainer<>(image("client"))
          .withNetwork(network)
          .withCreateContainerCmdModifier(command -> command.withEntrypoint("/bin/sh"))
          .withCommand("-c", "tail -f /dev/null")
          .withEnv(
              Map.of(
                  "MINIO_ROOT_USER",
                  "fixture-admin",
                  "MINIO_ROOT_PASSWORD",
                  adminSecret,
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
                  evidenceSecret,
                  "MINIO_RELATORIOS_ACCESS_KEY",
                  "fixture-report",
                  "MINIO_RELATORIOS_SECRET_KEY",
                  reportSecret))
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
  private final RabbitMQContainer rabbit =
      new RabbitMQContainer("rabbitmq:3.13.7-management-alpine")
          .withAdminUser("fixture-admin")
          .withAdminPassword(UUID.randomUUID().toString())
          .withCopyFileToContainer(
              MountableFile.forClasspathResource("rabbitmq/definitions.json"),
              "/tmp/definitions.json");
  private S3StorageConfiguration settings;
  S3ReportStorage storage;
  S3ReportStorage evidenceIdentityStorage;
  S3Client objects;
  Connection queueAdmin;
  Connection queueApi;

  private static Future<String> image(String target) {
    return new LazyFuture<>() {
      @Override
      protected String resolve() {
        return MinioTestImages.build(
            target, "RELEASE.2025-09-06T17-38-46Z", "RELEASE.2024-10-29T15-34-59Z");
      }
    };
  }

  void start() throws Exception {
    minio.start();
    mc.start();
    assertEquals(0, mc.execInContainer("/bin/sh", "/provision.sh").getExitCode());
    settings =
        new S3StorageConfiguration(
            URI.create("http://" + minio.getHost() + ":" + minio.getMappedPort(9000)),
            Region.US_EAST_1,
            EVIDENCE_BUCKET,
            REPORTS_BUCKET);
    objects =
        settings.createClient(
            StaticCredentialsProvider.create(
                AwsBasicCredentials.create("fixture-admin", adminSecret)));
    storage =
        new S3ReportStorage(
            settings.createClient(
                StaticCredentialsProvider.create(
                    AwsBasicCredentials.create("fixture-report", reportSecret))),
            settings);
    evidenceIdentityStorage =
        new S3ReportStorage(
            settings.createClient(
                StaticCredentialsProvider.create(
                    AwsBasicCredentials.create("fixture-evidence", evidenceSecret))),
            settings);
    var evidence = ReportFixture.data().alerts().getFirst().evidence();
    objects.putObject(
        request ->
            request.bucket(EVIDENCE_BUCKET).key(evidence.storageKey()).contentType("image/jpeg"),
        RequestBody.fromBytes(
            Files.readAllBytes(
                ReportFixture.ROOT.resolve("evidence").resolve(evidence.storageKey()))));

    objects.createBucket(request -> request.bucket(TEMPORARY_BUCKET));
    objects.putBucketVersioning(
        request ->
            request
                .bucket(TEMPORARY_BUCKET)
                .versioningConfiguration(
                    versioning -> versioning.status(BucketVersioningStatus.ENABLED)));
    var policy =
        """
        {"Version":"2012-10-17","Statement":[{"Effect":"Allow",
          "Action":["s3:PutObject","s3:GetObjectVersion"],
          "Resource":["arn:aws:s3:::argos-relatorios-temporarios/tmp/*"]}]}
        """;
    assertEquals(
        0,
        mc.execInContainer(
                "/bin/sh",
                "-ec",
                "printf '%s' \"$1\" >/tmp/staging-policy.json; "
                    + "mc admin policy create local fixture-staging /tmp/staging-policy.json; "
                    + "mc admin policy attach local fixture-staging --user fixture-report",
                "sh",
                policy)
            .getExitCode());

    rabbit.start();
    rabbitCommand("rabbitmqctl", "import_definitions", "/tmp/definitions.json");
    user(
        "fixture-api",
        "^argos\\.api$",
        "^(api\\.eventos\\.processar|api\\.evidencias\\.recebidas|api\\.relatorios\\.concluidos)$");
    user("fixture-evidence", "^argos\\.evidencias$", "^$");
    user("fixture-report", "^argos\\.relatorios$", "^api\\.relatorios\\.gerar$");
    queueAdmin = connect(rabbit.getAdminUsername(), rabbit.getAdminPassword());
    queueApi = connect("fixture-api", rabbitSecret);
  }

  private void rabbitCommand(String... args) throws Exception {
    assertEquals(0, rabbit.execInContainer(args).getExitCode());
  }

  private void user(String name, String write, String read) throws Exception {
    rabbitCommand("rabbitmqctl", "add_user", name, rabbitSecret);
    rabbitCommand("rabbitmqctl", "set_permissions", "-p", "/", name, "^$", write, read);
  }

  private Connection connect(String user, String password) throws Exception {
    var factory = new ConnectionFactory();
    factory.setHost(rabbit.getHost());
    factory.setPort(rabbit.getAmqpPort());
    factory.setUsername(user);
    factory.setPassword(password);
    return factory.newConnection();
  }

  ReservedReportStorage reservedStorage(ExecutionInterceptor... interceptors) {
    var credentials =
        StaticCredentialsProvider.create(
            AwsBasicCredentials.create("fixture-report", reportSecret));
    return new ReservedReportStorage(
        settings.createClient(credentials, interceptors), settings, TEMPORARY_BUCKET);
  }

  URI minioEndpoint() {
    return settings.endpoint();
  }

  /** Identidade de Relatórios num endpoint intermediário, como o {@link TcpRelay}. */
  ReservedReportStorage reservedStorageAt(URI endpoint) {
    var relayed =
        new S3StorageConfiguration(endpoint, Region.US_EAST_1, EVIDENCE_BUCKET, REPORTS_BUCKET);
    var credentials =
        StaticCredentialsProvider.create(
            AwsBasicCredentials.create("fixture-report", reportSecret));
    return new ReservedReportStorage(relayed.createClient(credentials), relayed, TEMPORARY_BUCKET);
  }

  /**
   * Identidade de Relatórios apontada para um MinIO que subiu e foi parado, como o {@code docker
   * stop} da issue #13: a conexão é recusada antes de qualquer resposta HTTP.
   */
  ReservedReportStorage stoppedStorage() {
    URI endpoint;
    try (var stopped =
        new GenericContainer<>(minio.getDockerImageName())
            .withEnv("MINIO_ROOT_USER", "fixture-admin")
            .withEnv("MINIO_ROOT_PASSWORD", UUID.randomUUID().toString())
            .withCommand("server", "/data")
            .withExposedPorts(9000)
            .waitingFor(Wait.forHttp("/minio/health/ready").forPort(9000))
            .withStartupTimeout(Duration.ofMinutes(2))) {
      stopped.start();
      endpoint = URI.create("http://" + stopped.getHost() + ":" + stopped.getMappedPort(9000));
    }
    var stoppedSettings =
        new S3StorageConfiguration(endpoint, Region.US_EAST_1, EVIDENCE_BUCKET, REPORTS_BUCKET);
    var credentials =
        StaticCredentialsProvider.create(
            AwsBasicCredentials.create("fixture-report", reportSecret));
    return new ReservedReportStorage(
        stoppedSettings.createClient(credentials), stoppedSettings, TEMPORARY_BUCKET);
  }

  CachingConnectionFactory reportConnection() {
    var factory = new CachingConnectionFactory(rabbit.getHost(), rabbit.getAmqpPort());
    factory.setUsername("fixture-report");
    factory.setPassword(rabbitSecret);
    return factory;
  }

  @Override
  public void close() throws Exception {
    if (queueApi != null) {
      queueApi.close();
    }
    if (queueAdmin != null) {
      queueAdmin.close();
    }
    if (storage != null) {
      storage.close();
    }
    if (evidenceIdentityStorage != null) {
      evidenceIdentityStorage.close();
    }
    if (objects != null) {
      objects.close();
    }
    rabbit.stop();
    mc.stop();
    minio.stop();
    network.close();
  }
}
