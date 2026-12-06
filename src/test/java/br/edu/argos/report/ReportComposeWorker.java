package br.edu.argos.report;

import br.edu.argos.report.backend.ReportApiConfiguration;
import br.edu.argos.report.backend.ReportDataClient;
import br.edu.argos.report.backend.ReportReservationClient;
import br.edu.argos.report.messaging.RabbitStatusPublisher;
import br.edu.argos.report.messaging.ReportRabbitTransport;
import br.edu.argos.report.messaging.ReservedReportGeneration;
import br.edu.argos.report.metrics.ReportMetrics;
import br.edu.argos.report.storage.ReservedReportStorage;
import br.edu.argos.report.storage.S3ReportStorage;
import br.edu.argos.report.storage.S3StorageConfiguration;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Map;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;

/**
 * Executável exclusivo da matriz Compose. Cada processo cria seus próprios clientes e consumidor.
 */
public final class ReportComposeWorker {
  static final Map<String, String> ENV = System.getenv();
  static final Duration WAIT = Duration.ofSeconds(60);

  private ReportComposeWorker() {}

  public static void main(String[] args) throws Exception {
    Path directory = Path.of(args[0]);
    var gate = new Gate(directory, args[1]);
    var configuration = s3Settings();
    var credentials = credentials("MINIO_RELATORIOS_ACCESS_KEY", "MINIO_RELATORIOS_SECRET_KEY");
    var apiSettings =
        new ReportApiConfiguration(
            URI.create(setting("T48_BACKEND")), Duration.ofSeconds(4), Duration.ofSeconds(15));
    var mq = new CachingConnectionFactory("127.0.0.1", rabbitPort());
    mq.setUsername(setting("RABBITMQ_RELATORIOS_USER"));
    mq.setPassword(setting("RABBITMQ_RELATORIOS_PASSWORD"));
    var registry = new SimpleMeterRegistry();
    try (var api = new ReportReservationClient(apiSettings, ENV);
        var data = new ReportDataClient(apiSettings, setting("ARGOS_REPORT_DATA_API_KEY"));
        var evidence = new S3ReportStorage(configuration.createClient(credentials), configuration);
        var storage =
            new ReservedReportStorage(
                configuration.createClient(credentials, gate),
                configuration,
                setting("MINIO_REPORTS_TEMP_BUCKET"))) {
      var metrics = new ReportMetrics(registry);
      var processor = new DefaultReportProcessor(data, evidence, metrics);
      var generation =
          new ReservedReportGeneration(
              api,
              storage,
              (request, check) -> {
                Files.writeString(
                    directory.resolve("generated"),
                    request.reportId() + "\n",
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
                return processor.renderPdf(request, check);
              },
              metrics);
      var listener =
          ReportRabbitTransport.container(
              mq, generation, new RabbitStatusPublisher(mq, Duration.ofSeconds(10)));
      if (listener.isAutoStartup()) {
        throw new IllegalStateException("O consumidor precisa de partida explicita no teste");
      }
      Files.writeString(
          directory.resolve("prepared"), Long.toString(ProcessHandle.current().pid()));
      await(directory.resolve("start"), WAIT);
      try {
        listener.start();
        while (!Files.exists(directory.resolve("stop"))) {
          Thread.sleep(25);
        }
      } finally {
        listener.stop();
        listener.destroy();
      }
    } finally {
      mq.destroy();
      registry.close();
    }
    System.exit(0);
  }

  static S3StorageConfiguration s3Settings() {
    return new S3StorageConfiguration(
        URI.create(setting("T48_MINIO")),
        Region.US_EAST_1,
        setting("MINIO_EVIDENCE_BUCKET"),
        setting("MINIO_REPORTS_BUCKET"));
  }

  static StaticCredentialsProvider credentials(String access, String secret) {
    return StaticCredentialsProvider.create(
        AwsBasicCredentials.create(setting(access), setting(secret)));
  }

  static String setting(String key) {
    String value = ENV.get(key);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("Configuração isolada ausente: " + key);
    }
    return value;
  }

  static int rabbitPort() {
    return Integer.parseInt(setting("T48_RABBIT_PORT"));
  }

  static void await(Path signal, Duration limit) throws InterruptedException {
    long end = System.nanoTime() + limit.toNanos();
    while (!Files.exists(signal)) {
      if (System.nanoTime() >= end) {
        throw new IllegalStateException("Sinal ausente: " + signal);
      }
      Thread.sleep(20);
    }
  }

  private record Gate(Path directory, String role) implements ExecutionInterceptor {
    @Override
    public void beforeTransmission(
        Context.BeforeTransmission context, ExecutionAttributes attributes) {
      // O PUT simples no MinIO fixado devolve 404. Pause a operação que efetiva o commit.
      if ("race".equals(role)
          && context.request() instanceof CompleteMultipartUploadRequest request
          && "*".equals(request.ifNoneMatch())) {
        write("entered", Long.toString(System.currentTimeMillis()));
        try {
          await(directory.resolve("release"), Duration.ofSeconds(9));
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException(interrupted);
        }
      }
    }

    @Override
    public void afterTransmission(
        Context.AfterTransmission context, ExecutionAttributes attributes) {
      if ("race".equals(role)
          && context.request() instanceof HeadObjectRequest
          && context.httpResponse().statusCode() == 404) {
        write("head-404", System.currentTimeMillis() + "\n");
      }
      if ("race".equals(role) && context.request() instanceof CompleteMultipartUploadRequest) {
        write(
            "commit-http", context.httpResponse().statusCode() + "," + System.currentTimeMillis());
      }
    }

    private void write(String name, String value) {
      try {
        Files.writeString(
            directory.resolve(name), value, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
      } catch (java.io.IOException error) {
        throw new java.io.UncheckedIOException(error);
      }
    }
  }
}
