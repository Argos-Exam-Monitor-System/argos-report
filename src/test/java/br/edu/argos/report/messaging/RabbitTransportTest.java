package br.edu.argos.report.messaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.api.ChannelAwareMessageListener;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.MountableFile;

/** Broker real e topologia T08; processamento/persistência controlados apenas neste teste. */
class RabbitTransportTest {
  private static final String INPUT = ReportRabbitTransport.REQUEST_QUEUE;
  private static final String OUTPUT = RabbitStatusPublisher.ROUTING_KEY;
  private static final String PASSWORD = UUID.randomUUID().toString();
  private static final RabbitMQContainer BROKER =
      new RabbitMQContainer("rabbitmq:3.13.7-management-alpine")
          .withAdminUser("fixture-admin")
          .withAdminPassword(UUID.randomUUID().toString())
          .withCopyFileToContainer(
              MountableFile.forClasspathResource("rabbitmq/definitions.json"),
              "/tmp/definitions.json");
  private static Connection admin;
  private static Connection api;
  private Channel observer;
  private Channel sender;
  private CachingConnectionFactory reportFactory;
  private SimpleMessageListenerContainer listener;

  @BeforeAll
  static void startBroker() throws Exception {
    // Falha se Docker estiver indisponível; nunca ocultar integração como teste ignorado.
    BROKER.start();
    command("rabbitmqctl", "import_definitions", "/tmp/definitions.json");
    user(
        "fixture-api",
        "^argos\\.api$",
        "^(api\\.eventos\\.processar|api\\.evidencias\\.recebidas|api\\.relatorios\\.concluidos)$");
    user("fixture-evidence", "^argos\\.evidencias$", "^$");
    user("fixture-report", "^argos\\.relatorios$", "^api\\.relatorios\\.gerar$");
    admin = connect(BROKER.getAdminUsername(), BROKER.getAdminPassword());
    api = connect("fixture-api", PASSWORD);
  }

  private static void command(String... args) throws Exception {
    var result = BROKER.execInContainer(args);
    assertEquals(0, result.getExitCode(), "Provisionamento T08 deve completar");
  }

  private static void user(String user, String write, String read) throws Exception {
    command("rabbitmqctl", "add_user", user, PASSWORD);
    command("rabbitmqctl", "set_permissions", "-p", "/", user, "^$", write, read);
  }

  private static Connection connect(String user, String password) throws Exception {
    var factory = new ConnectionFactory();
    factory.setHost(BROKER.getHost());
    factory.setPort(BROKER.getAmqpPort());
    factory.setUsername(user);
    factory.setPassword(password);
    return factory.newConnection();
  }

  @BeforeEach
  void prepare() throws Exception {
    observer = admin.createChannel();
    sender = api.createChannel();
    sender.confirmSelect();
    for (String queue : List.of(INPUT, OUTPUT, INPUT + ".dlq", OUTPUT + ".dlq")) {
      observer.queuePurge(queue);
    }
    reportFactory = new CachingConnectionFactory(BROKER.getHost(), BROKER.getAmqpPort());
    reportFactory.setUsername("fixture-report");
    reportFactory.setPassword(PASSWORD);
  }

  @AfterEach
  void closeChannels() throws Exception {
    if (listener != null) {
      listener.stop();
      listener.destroy();
      listener = null;
    }
    reportFactory.destroy();
    // Restaurar binding removido exclusivamente por testes de publicação não roteada.
    observer.queueBind(OUTPUT, RabbitStatusPublisher.EXCHANGE, OUTPUT);
    observer.close();
    sender.close();
  }

  @AfterAll
  static void stopBroker() throws Exception {
    if (api != null) {
      api.close();
    }
    if (admin != null) {
      admin.close();
    }
    BROKER.stop();
  }

  private byte[] send(ReportRequest request) throws Exception {
    byte[] body = ReportJson.mapper().writeValueAsBytes(request);
    sender.basicPublish(
        "argos.api",
        INPUT,
        true,
        new AMQP.BasicProperties.Builder()
            .contentType("application/json")
            .deliveryMode(2)
            .messageId(request.reportId().toString())
            .build(),
        body);
    sender.waitForConfirmsOrDie(5000);
    return body;
  }

  private GetResponse receive(String queue, int seconds) throws Exception {
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
    while (System.nanoTime() < until) {
      var message = observer.basicGet(queue, true);
      if (message != null) {
        return message;
      }
      Thread.sleep(25);
    }
    throw new AssertionError("Mensagem não recebida: " + queue);
  }

  private JsonNode status(String expected) throws Exception {
    var message = receive(OUTPUT, 10);
    assertEquals(2, message.getProps().getDeliveryMode());
    assertEquals("application/json", message.getProps().getContentType());
    var json = ReportJson.mapper().readTree(message.getBody());
    assertEquals(expected, json.get("status").asText());
    assertEquals(json.get("report_id").asText(), message.getProps().getMessageId());
    return json;
  }

  @Test
  void successWaitsForPersistenceAndUsesManualAckWithPrefetchOne() throws Exception {
    var entered = new CountDownLatch(1);
    var persist = new CountDownLatch(1);
    var calls = new AtomicInteger();
    var publisher = new RabbitStatusPublisher(reportFactory, Duration.ofSeconds(5));
    ReportProcessor controlled =
        request -> {
          calls.incrementAndGet();
          entered.countDown();
          if (!persist.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Persistência controlada não liberada");
          }
          return TransportUnitTest.stored(request);
        };
    listener =
        ReportRabbitTransport.container(
            reportFactory, ignored -> Optional.empty(), controlled, publisher);
    assertFalse(listener.isAutoStartup());
    assertEquals(AcknowledgeMode.MANUAL, listener.getAcknowledgeMode());
    listener.start();
    var request = TransportUnitTest.request();
    send(request);
    try {
      assertTrue(entered.await(10, TimeUnit.SECONDS));
      var processing = status("processing");
      assertEquals(2, processing.size());
      assertEquals(request.reportId().toString(), processing.get("report_id").asText());
      assertNull(observer.basicGet(OUTPUT, true), "ready não pode anteceder persistência");
      send(TransportUnitTest.request());
      Thread.sleep(200);
      assertEquals(1, calls.get(), "Prefetch 1 mantém o segundo pedido aguardando");
      assertEquals(1, observer.queueDeclarePassive(INPUT).getMessageCount());
    } finally {
      persist.countDown();
    }
    var ready = status("ready");
    assertEquals(5, ready.size());
    assertEquals(TransportUnitTest.stored(request).storageKey(), ready.get("storage_key").asText());
    assertEquals("a".repeat(64), ready.get("sha256").asText());
    assertEquals(2, ready.get("pages").asInt());
    status("processing");
    status("ready");
    listener.stop();
    assertNull(observer.basicGet(INPUT, true));
    assertNull(observer.basicGet(INPUT + ".dlq", true));
  }

  private void threeFailures(boolean loseFailed) throws Exception {
    var publisher = new RabbitStatusPublisher(reportFactory, Duration.ofSeconds(5));
    var counts = new ArrayList<Integer>();
    var rawCounts = new ArrayList<String>();
    var arrivalTimes = new ArrayList<Long>();
    var confirmations = new ArrayList<String>();
    var attempted = new CountDownLatch(3);
    ReportProcessor controlled =
        request -> {
          throw new IllegalStateException("synthetic failure");
        };
    StatusPublisher observedPublisher =
        status -> {
          if (loseFailed && "failed".equals(status.status())) {
            try {
              observer.queueUnbind(OUTPUT, RabbitStatusPublisher.EXCHANGE, OUTPUT);
            } catch (Exception failure) {
              throw new AssertionError(failure);
            }
          }
          publisher.publish(status);
          synchronized (confirmations) {
            confirmations.add(status.status());
          }
        };
    listener =
        ReportRabbitTransport.container(
            reportFactory, ignored -> Optional.empty(), controlled, observedPublisher);
    var consumer =
        new ReportMessageConsumer(ignored -> Optional.empty(), controlled, observedPublisher);
    listener.setMessageListener(
        (ChannelAwareMessageListener)
            (message, channel) -> {
              synchronized (counts) {
                counts.add(ReportMessageConsumer.deliveryCount(message));
                rawCounts.add(
                    String.valueOf(
                        message.getMessageProperties().getHeaders().get("x-delivery-count")));
                arrivalTimes.add(System.nanoTime());
              }
              consumer.onMessage(message, channel);
              attempted.countDown();
            });
    listener.start();
    var request = TransportUnitTest.request();
    byte[] body = send(request);
    assertTrue(attempted.await(40, TimeUnit.SECONDS));
    var dead = receive(INPUT + ".dlq", 10);
    assertArrayEquals(body, dead.getBody());
    assertEquals(request.reportId().toString(), dead.getProps().getMessageId());
    assertEquals(List.of(0, 1, 2), counts);
    assertTrue(arrivalTimes.get(1) - arrivalTimes.get(0) >= TimeUnit.SECONDS.toNanos(5));
    assertTrue(arrivalTimes.get(2) - arrivalTimes.get(1) >= TimeUnit.SECONDS.toNanos(15));
    var deaths = (List<?>) dead.getProps().getHeaders().get("x-death");
    var death = (Map<?, ?>) deaths.getFirst();
    assertEquals("delivery_limit", death.get("reason").toString());
    assertEquals(INPUT, death.get("queue").toString());
    assertEquals(1L, ((Number) death.get("count")).longValue());
    for (int i = 0; i < 3; i++) {
      status("processing");
    }
    if (loseFailed) {
      assertEquals(List.of("processing", "processing", "processing"), confirmations);
      assertNull(observer.basicGet(OUTPUT, true));
    } else {
      var failed = status("failed");
      assertEquals(3, failed.size());
      assertNotNull(failed.get("error"));
      assertEquals(List.of("processing", "processing", "processing", "failed"), confirmations);
    }
    assertNull(observer.basicGet(INPUT, true), "Sem quarta entrega nem republicação");
    Path evidence = Path.of("target/transport");
    Files.createDirectories(evidence);
    Files.writeString(
        evidence.resolve(loseFailed ? "failed-unrouted.txt" : "three-failures.txt"),
        "image=rabbitmq:3.13.7-management-alpine\n"
            + "x-delivery-count="
            + rawCounts
            + "\n"
            + "intervals-ms="
            + TimeUnit.NANOSECONDS.toMillis(arrivalTimes.get(1) - arrivalTimes.get(0))
            + ","
            + TimeUnit.NANOSECONDS.toMillis(arrivalTimes.get(2) - arrivalTimes.get(1))
            + "\n"
            + "confirmed="
            + confirmations
            + "\n"
            + "dlq.reason="
            + death.get("reason")
            + "\n");
  }

  @Test
  void threeFailuresWaitFiveAndFifteenSecondsThenBrokerDeadLetters() throws Exception {
    threeFailures(false);
  }

  @Test
  void lastFailedUnroutedLeavesOnlyDeadLetterAndRequiresRecovery() throws Exception {
    threeFailures(true);
  }

  @Test
  void reportPermissionsForbidRepublishingRequests() throws Exception {
    try (var connection = connect("fixture-report", PASSWORD)) {
      var channel = connection.createChannel();
      channel.confirmSelect();
      channel.basicPublish(
          "argos.api", INPUT, true, null, "synthetic-forbidden".getBytes(StandardCharsets.UTF_8));
      assertThrows(Exception.class, () -> channel.waitForConfirmsOrDie(5000));
      assertFalse(channel.isOpen());
      var reason = (AMQP.Channel.Close) channel.getCloseReason().getReason();
      assertEquals(403, reason.getReplyCode());
    }
    assertNull(observer.basicGet(INPUT, true));
  }
}
