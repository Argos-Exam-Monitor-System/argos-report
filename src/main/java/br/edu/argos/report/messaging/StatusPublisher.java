package br.edu.argos.report.messaging;

/** Retorna somente após o broker confirmar uma publicação roteada. */
@FunctionalInterface
public interface StatusPublisher {
  void publish(ReportStatus status) throws PublicationException;
}
