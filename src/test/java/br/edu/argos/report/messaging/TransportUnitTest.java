package br.edu.argos.report.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.rabbitmq.client.Channel;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class TransportUnitTest {
  static ReportRequest request() {
    return new ReportRequest(
        UUID.randomUUID(),
        UUID.randomUUID(),
        null,
        "general",
        UUID.randomUUID(),
        Instant.parse("2026-12-04T15:00:00Z"));
  }

  static ReportProcessor.StoredReport stored(ReportRequest request) {
    return new ReportProcessor.StoredReport(
        "relatorios/" + request.sessionId() + "/" + request.reportId() + ".pdf", "a".repeat(64), 2);
  }

  static Message message(ReportRequest request, Integer count) throws Exception {
    var properties = new MessageProperties();
    properties.setDeliveryTag(7);
    if (count != null) {
      properties.setHeader("x-delivery-count", count);
    }
    return new Message(ReportJson.mapper().writeValueAsBytes(request), properties);
  }

  private static Channel channel(List<String> actions) {
    return (Channel)
        Proxy.newProxyInstance(
            Channel.class.getClassLoader(),
            new Class<?>[] {Channel.class},
            (proxy, method, args) -> {
              if ("basicAck".equals(method.getName())) {
                assertEquals(7L, args[0]);
                assertEquals(false, args[1]);
                actions.add("ack");
              } else if ("basicNack".equals(method.getName())) {
                assertEquals(7L, args[0]);
                assertEquals(false, args[1]);
                assertEquals(true, args[2]);
                actions.add("nack");
              } else {
                throw new AssertionError("Operação inesperada: " + method.getName());
              }
              return null;
            });
  }

  @Test
  void acknowledgesOnlyAfterPersistenceAndConfirmedReady() throws Exception {
    var actions = new ArrayList<String>();
    var request = request();
    new ReportMessageConsumer(
            ignored -> Optional.empty(),
            r -> {
              actions.add("persisted");
              return stored(r);
            },
            status -> actions.add(status.status()),
            wait -> actions.add("wait"))
        .onMessage(message(request, null), channel(actions));
    assertEquals(List.of("processing", "persisted", "ready", "ack"), actions);
  }

  @Test
  void deliveryCounterControlsWaitsAndLastFailedBeforeNack() throws Exception {
    for (Integer count : new Integer[] {null, 0, 1, 2}) {
      var actions = new ArrayList<String>();
      new ReportMessageConsumer(
              ignored -> Optional.empty(),
              r -> {
                throw new Exception("synthetic");
              },
              status -> actions.add(status.status()),
              wait -> actions.add("wait:" + wait.toSeconds()))
          .onMessage(message(request(), count), channel(actions));
      assertEquals(
          List.of(
              "processing",
              count == null || count == 0 ? "wait:5" : count == 1 ? "wait:15" : "failed",
              "nack"),
          actions);
    }
  }

  @Test
  void unconfirmedReadyNeverAcknowledgesRequest() throws Exception {
    var actions = new ArrayList<String>();
    new ReportMessageConsumer(
            ignored -> Optional.empty(),
            TransportUnitTest::stored,
            status -> {
              actions.add(status.status());
              if ("ready".equals(status.status())) {
                throw new PublicationException("synthetic timeout");
              }
            },
            wait -> actions.add("wait:" + wait.toSeconds()))
        .onMessage(message(request(), 0), channel(actions));
    assertEquals(List.of("processing", "ready", "wait:5", "nack"), actions);
  }

  @Test
  void unconfirmedReadyAfterPersistenceOnLastDeliveryNeverPublishesFailed() throws Exception {
    var actions = new ArrayList<String>();
    new ReportMessageConsumer(
            ignored -> Optional.empty(),
            r -> {
              actions.add("persisted");
              return stored(r);
            },
            status -> {
              actions.add(status.status());
              if ("ready".equals(status.status())) {
                throw new PublicationException("synthetic timeout");
              }
            },
            wait -> actions.add("unexpected wait"))
        .onMessage(message(request(), 2), channel(actions));
    assertEquals(List.of("processing", "persisted", "ready", "nack"), actions);
  }

  @Test
  void unconfirmedFailedStillReturnsLastDeliveryAndRequiresRecovery() throws Exception {
    var actions = new ArrayList<String>();
    new ReportMessageConsumer(
            ignored -> Optional.empty(),
            r -> {
              throw new Exception("synthetic");
            },
            status -> {
              actions.add(status.status());
              if ("failed".equals(status.status())) {
                throw new PublicationException("synthetic timeout");
              }
            },
            wait -> actions.add("unexpected wait"))
        .onMessage(message(request(), 2), channel(actions));
    assertEquals(List.of("processing", "failed", "nack"), actions);
  }

  @Test
  void uncertainLookupUsesBrokerRetriesWithoutPublishingOrGenerating() throws Exception {
    for (int count = 0; count < 3; count++) {
      var actions = new ArrayList<String>();
      new ReportMessageConsumer(
              request -> {
                throw new IllegalStateException("synthetic storage failure");
              },
              request -> {
                throw new AssertionError("Unexpected generation");
              },
              status -> actions.add(status.status()),
              wait -> actions.add("wait:" + wait.toSeconds()))
          .onMessage(message(request(), count), channel(actions));
      assertEquals(
          count == 2 ? List.of("nack") : List.of(count == 0 ? "wait:5" : "wait:15", "nack"),
          actions);
    }
  }

  private static RabbitStatusPublisher publisher(Consumer<CorrelationData> confirm) {
    return new RabbitStatusPublisher(
        new RabbitTemplate() {
          @Override
          public void send(String exchange, String key, Message message, CorrelationData data) {
            assertEquals("argos.relatorios", exchange);
            assertEquals("api.relatorios.concluidos", key);
            confirm.accept(data);
          }
        },
        Duration.ofMillis(25));
  }

  @Test
  void negativeConfirmFailsPublication() {
    assertThrows(
        PublicationException.class,
        () ->
            publisher(
                    data ->
                        data.getFuture().complete(new CorrelationData.Confirm(false, "synthetic")))
                .publish(ReportStatus.processing(UUID.randomUUID())));
  }

  @Test
  void confirmTimeoutFailsPublication() {
    assertThrows(
        PublicationException.class,
        () -> publisher(data -> {}).publish(ReportStatus.processing(UUID.randomUUID())));
  }

  @Test
  void returnedMessageFailsEvenWithPositiveConfirm() {
    var publisher =
        publisher(
            data -> {
              data.setReturned(
                  new ReturnedMessage(
                      new Message(new byte[0]),
                      312,
                      "NO_ROUTE",
                      RabbitStatusPublisher.EXCHANGE,
                      RabbitStatusPublisher.ROUTING_KEY));
              data.getFuture().complete(new CorrelationData.Confirm(true, null));
            });
    var failure =
        assertThrows(
            PublicationException.class,
            () -> publisher.publish(ReportStatus.processing(UUID.randomUUID())));
    assertTrue(failure.getMessage().contains("não roteada"));
  }
}
