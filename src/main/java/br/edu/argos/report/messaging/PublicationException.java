package br.edu.argos.report.messaging;

/** Falha de transporte, sem payloads ou credenciais na mensagem de erro. */
public final class PublicationException extends Exception {
  public PublicationException(String message) {
    super(message);
  }
}
