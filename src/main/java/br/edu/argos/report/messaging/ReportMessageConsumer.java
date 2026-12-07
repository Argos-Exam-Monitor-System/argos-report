package br.edu.argos.report.messaging;

import br.edu.argos.report.messaging.ReportProcessor.StoredReport;
import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Objects;
import java.util.logging.Logger;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import software.amazon.awssdk.services.s3.model.S3Exception;

public final class ReportMessageConsumer implements ChannelAwareMessageListener {
  private static final Logger LOG = Logger.getLogger(ReportMessageConsumer.class.getName());
  private final Delivery delivery;
  private final RetryWait retryWait;

  public ReportMessageConsumer(
      ReportProcessor.Lookup lookup, ReportProcessor processor, StatusPublisher publisher) {
    this(lookup, processor, publisher, duration -> Thread.sleep(duration.toMillis()));
  }

  ReportMessageConsumer(
      ReportProcessor.Lookup lookup,
      ReportProcessor processor,
      StatusPublisher publisher,
      RetryWait retryWait) {
    Objects.requireNonNull(lookup);
    this.delivery =
        (request, count) -> processWithoutReservation(request, count, lookup, processor, publisher);
    this.retryWait = retryWait;
  }

  ReportMessageConsumer(ReservedReportGeneration generation, StatusPublisher publisher) {
    this(generation, publisher, duration -> Thread.sleep(duration));
  }

  ReportMessageConsumer(
      ReservedReportGeneration generation, StatusPublisher publisher, RetryWait retryWait) {
    this.delivery = (request, count) -> generation.process(request, count, publisher);
    this.retryWait = retryWait;
  }

  @Override
  public void onMessage(Message message, Channel channel) throws Exception {
    long tag = message.getMessageProperties().getDeliveryTag();
    ReportRequest request;
    try {
      request = ReportJson.mapper().readValue(message.getBody(), ReportRequest.class);
      Objects.requireNonNull(request);
    } catch (Exception invalid) {
      // Sem identidade confiável não é possível publicar um status contratual.
      channel.basicReject(tag, false);
      return;
    }
    int count = deliveryCount(message);
    boolean acknowledge;
    try {
      acknowledge = delivery.process(request, count);
    } catch (InterruptedException interrupted) {
      throw interrupted;
    } catch (Exception failure) {
      String failureType =
          failure instanceof S3Exception s3
              ? "S3 HTTP " + s3.statusCode()
              : failure.getClass().getSimpleName();
      var origin =
          Arrays.stream(failure.getStackTrace())
              .filter(frame -> frame.getClassName().startsWith("br.edu.argos.report."))
              .findFirst()
              .map(StackTraceElement::toString)
              .orElse("transporte");
      LOG.warning(
          "Entrega de relatório inconclusiva na tentativa "
              + (count + 1)
              + " ("
              + failureType
              + ", "
              + origin
              + ").");
      requeue(channel, tag, count);
      return;
    }
    if (acknowledge) {
      channel.basicAck(tag, false);
    } else {
      channel.basicNack(tag, false, true);
    }
  }

  private static boolean processWithoutReservation(
      ReportRequest request,
      int count,
      ReportProcessor.Lookup lookup,
      ReportProcessor processor,
      StatusPublisher publisher)
      throws Exception {
    var existing = lookup.find(request);
    StoredReport stored;
    if (existing.isPresent()) {
      stored = existing.get();
    } else {
      try {
        publisher.publish(ReportStatus.processing(request.reportId()));
        stored = processor.generateAndStore(request);
        if (!StoredReport.keyFor(request.sessionId(), request.reportId())
            .equals(stored.storageKey())) {
          throw new IllegalArgumentException("Chave do PDF incompatível com o pedido");
        }
      } catch (Exception failure) {
        if (count < 2) {
          throw failure;
        }
        publisher.publish(ReportStatus.failed(request.reportId()));
        return false;
      }
    }
    publisher.publish(ReportStatus.ready(request.reportId(), stored));
    return true;
  }

  private void requeue(Channel channel, long tag, int count)
      throws IOException, InterruptedException {
    if (count < 2) {
      retryWait.await(Duration.ofSeconds(count == 0 ? 5 : 15));
    }
    channel.basicNack(tag, false, true);
  }

  static int deliveryCount(Message message) {
    Object value = message.getMessageProperties().getHeaders().get("x-delivery-count");
    return value instanceof Number number ? number.intValue() : 0;
  }

  @FunctionalInterface
  private interface Delivery {
    boolean process(ReportRequest request, int count) throws Exception;
  }

  @FunctionalInterface
  interface RetryWait {
    void await(Duration duration) throws InterruptedException;
  }
}
