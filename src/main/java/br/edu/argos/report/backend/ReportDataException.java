package br.edu.argos.report.backend;

/** Diagnóstico seguro: não retém corpo, cabeçalhos ou causas de bibliotecas HTTP/JSON. */
public final class ReportDataException extends RuntimeException {
  public enum Kind {
    TRANSIENT,
    AUTHORIZATION,
    NOT_FOUND,
    CONTRACT
  }

  private final Kind kind;
  private final Integer httpStatus;

  ReportDataException(Kind kind, Integer httpStatus) {
    super(
        "Falha na consulta T51: "
            + kind
            + (httpStatus == null ? "" : " (HTTP " + httpStatus + ")"));
    this.kind = kind;
    this.httpStatus = httpStatus;
  }

  public Kind kind() {
    return kind;
  }

  public Integer httpStatus() {
    return httpStatus;
  }
}
