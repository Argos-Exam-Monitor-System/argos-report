package br.edu.argos.report.messaging;

import java.util.Optional;
import java.util.UUID;

/** Só retorna após persistir o PDF. */
@FunctionalInterface
public interface ReportProcessor {
  StoredReport generateAndStore(ReportRequest request) throws Exception;

  @FunctionalInterface
  interface Lookup {
    Optional<StoredReport> find(ReportRequest request);
  }

  record StoredReport(String storageKey, String sha256, int pages) {
    public static String keyFor(UUID sessionId, UUID reportId) {
      return "relatorios/" + sessionId + "/" + reportId + ".pdf";
    }

    public StoredReport {
      if (storageKey == null
          || storageKey.isBlank()
          || sha256 == null
          || !sha256.matches("[a-fA-F0-9]{64}")
          || pages < 1) {
        throw new IllegalArgumentException("Metadados de persistência inválidos");
      }
    }
  }
}
