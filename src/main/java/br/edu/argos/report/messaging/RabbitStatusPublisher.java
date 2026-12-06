package br.edu.argos.report.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

public final class RabbitStatusPublisher implements StatusPublisher {
  public static final String EXCHANGE = "argos.relatorios";
  public static final String RECEIPT_HEADER = "receipt";
  public static final String ROUTING_KEY = "api.relatorios.concluidos";
  private final RabbitTemplate template;
  private final Duration timeout;
  private final ObjectMapper json = ReportJson.mapper();

  public RabbitStatusPublisher(CachingConnectionFactory factory, Duration timeout) {
    this(createTemplate(factory), timeout);
  }

  RabbitStatusPublisher(RabbitTemplate template, Duration timeout) {
    if (timeout.isNegative() || timeout.isZero()) {
      throw new IllegalArgumentException("Timeout deve ser positivo");
    }
    this.template = template;
    this.timeout = timeout;
    template.setMandatory(true);
  }

  private static RabbitTemplate createTemplate(CachingConnectionFactory factory) {
    factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
    factory.setPublisherReturns(true);
    var template = new RabbitTemplate(factory);
    template.setUsePublisherConnection(true);
    return template;
  }

  @Override
  public void publish(ReportStatus status) throws PublicationException {
    var correlation = new CorrelationData(UUID.randomUUID().toString());
    var properties = new MessageProperties();
    properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
    properties.setContentEncoding("UTF-8");
    properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
    properties.setMessageId(status.reportId().toString());
    if (status.receipt() != null) {
      properties.setHeader(RECEIPT_HEADER, status.receipt().toString());
    }
    try {
      template.send(
          EXCHANGE,
          ROUTING_KEY,
          new Message(json.writeValueAsBytes(status), properties),
          correlation);
      var confirm = correlation.getFuture().get(timeout.toMillis(), TimeUnit.MILLISECONDS);
      if (!confirm.ack()) {
        throw new PublicationException("Publicação não confirmada pelo broker");
      }
      if (correlation.getReturned() != null) {
        throw new PublicationException("Publicação não roteada");
      }
    } catch (PublicationException failure) {
      throw failure;
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new PublicationException("Publicação interrompida");
    } catch (Exception failure) {
      throw new PublicationException("Falha ou timeout na confirmação da publicação");
    }
  }
}
