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
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "argos.report.consumer.enabled", havingValue = "true")
class ReportConsumerConfiguration {
  @Bean
  ReportApiConfiguration reportApiSettings(Environment settings) {
    return new ReportApiConfiguration(
        URI.create(required(settings, "ARGOS_API_URL", "REPORT_API_BASE_URL")),
        Duration.ofMillis(settings.getProperty("REPORT_API_CONNECT_TIMEOUT_MS", Long.class, 4000L)),
        Duration.ofMillis(settings.getProperty("REPORT_API_READ_TIMEOUT_MS", Long.class, 15000L)));
  }

  @Bean
  ReportDataClient reportDataClient(ReportApiConfiguration api, Environment settings) {
    return new ReportDataClient(
        api, required(settings, "ARGOS_REPORT_DATA_API_KEY", "REPORT_API_KEY"));
  }

  @Bean
  ReportReservationClient reportReservationClient(
      ReportApiConfiguration api, Environment settings) {
    String key = required(settings, ReportReservationClient.KEY_ENV);
    if (key.equals(required(settings, "ARGOS_REPORT_DATA_API_KEY", "REPORT_API_KEY"))) {
      throw new IllegalArgumentException("T51 e reserva exigem chaves distintas");
    }
    return new ReportReservationClient(api, Map.of(ReportReservationClient.KEY_ENV, key));
  }

  @Bean
  S3StorageConfiguration reportStorageSettings(Environment settings) {
    return new S3StorageConfiguration(
        URI.create(required(settings, "MINIO_ENDPOINT")),
        Region.of(settings.getProperty("MINIO_REGION", "us-east-1")),
        required(settings, "MINIO_EVIDENCE_BUCKET"),
        required(settings, "MINIO_REPORTS_BUCKET"));
  }

  @Bean
  StaticCredentialsProvider reportStorageCredentials(Environment settings) {
    return StaticCredentialsProvider.create(
        AwsBasicCredentials.create(
            required(settings, "MINIO_ACCESS_KEY", "MINIO_RELATORIOS_ACCESS_KEY"),
            required(settings, "MINIO_SECRET_KEY", "MINIO_RELATORIOS_SECRET_KEY")));
  }

  @Bean
  S3ReportStorage reportEvidenceStorage(
      S3StorageConfiguration settings, StaticCredentialsProvider credentials) {
    return new S3ReportStorage(settings.createClient(credentials), settings);
  }

  @Bean
  ReservedReportStorage reservedReportStorage(
      S3StorageConfiguration storage, StaticCredentialsProvider credentials, Environment settings) {
    return new ReservedReportStorage(
        storage.createClient(credentials),
        storage,
        settings.getProperty("MINIO_REPORTS_TEMP_BUCKET", "argos-relatorios-temporarios"));
  }

  @Bean
  CachingConnectionFactory reportRabbitConnection(Environment settings) {
    var factory =
        new CachingConnectionFactory(
            required(settings, "spring.rabbitmq.host"),
            settings.getProperty("spring.rabbitmq.port", Integer.class, 5672));
    factory.setUsername(required(settings, "spring.rabbitmq.username"));
    factory.setPassword(required(settings, "spring.rabbitmq.password"));
    return factory;
  }

  @Bean
  SimpleMessageListenerContainer reportListener(
      CachingConnectionFactory connection,
      ReportDataClient data,
      S3ReportStorage evidence,
      ReservedReportStorage storage,
      ReportReservationClient api,
      ReportMetrics metrics) {
    var processor = new DefaultReportProcessor(data, evidence, metrics);
    var generation = new ReservedReportGeneration(api, storage, processor::renderPdf, metrics);
    var listener =
        ReportRabbitTransport.container(
            connection, generation, new RabbitStatusPublisher(connection, Duration.ofSeconds(10)));
    listener.setAutoStartup(true);
    return listener;
  }

  private static String required(Environment settings, String name, String... aliases) {
    String value = settings.getProperty(name);
    if (value != null && !value.isBlank()) {
      return value;
    }
    for (String alias : aliases) {
      value = settings.getProperty(alias);
      if (value != null && !value.isBlank()) {
        return value;
      }
    }
    throw new IllegalArgumentException("Configuração obrigatória ausente: " + name);
  }
}
