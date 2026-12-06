package br.edu.argos.report.messaging;

import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;

/** Transporte sem autoativação: nenhum bean ou processador real é registrado nesta etapa. */
public final class ReportRabbitTransport {
  public static final String REQUEST_QUEUE = "api.relatorios.gerar";

  private ReportRabbitTransport() {}

  public static SimpleMessageListenerContainer container(
      ConnectionFactory factory,
      ReportProcessor.Lookup lookup,
      ReportProcessor processor,
      StatusPublisher publisher) {
    return container(factory, new ReportMessageConsumer(lookup, processor, publisher));
  }

  public static SimpleMessageListenerContainer container(
      ConnectionFactory factory, ReservedReportGeneration generation, StatusPublisher publisher) {
    return container(factory, new ReportMessageConsumer(generation, publisher));
  }

  private static SimpleMessageListenerContainer container(
      ConnectionFactory factory, ReportMessageConsumer consumer) {
    var container = new SimpleMessageListenerContainer(factory);
    container.setQueueNames(REQUEST_QUEUE);
    container.setAcknowledgeMode(AcknowledgeMode.MANUAL);
    container.setPrefetchCount(1);
    container.setConcurrentConsumers(1);
    container.setAutoStartup(false);
    container.setAutoDeclare(false);
    container.setMessageListener(consumer);
    return container;
  }
}
