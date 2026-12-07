package br.edu.argos.report.messaging;

import br.edu.argos.report.backend.ReportReservationClient;
import br.edu.argos.report.backend.ReportReservationClient.Acquisition;
import br.edu.argos.report.backend.ReportReservationClient.Completion;
import br.edu.argos.report.backend.ReportReservationClient.Finalization;
import br.edu.argos.report.backend.ReportReservationClient.Rejected;
import br.edu.argos.report.backend.ReportReservationClient.Unavailable;
import br.edu.argos.report.metrics.ReportMetrics;
import br.edu.argos.report.storage.ReservedReportStorage;
import br.edu.argos.report.storage.ReservedReportStorage.ObjectVersion;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import software.amazon.awssdk.core.exception.SdkClientException;

public final class ReservedReportGeneration {
  private static final Logger LOG = Logger.getLogger(ReservedReportGeneration.class.getName());
  private final ReportReservationClient api;
  private final ReservedReportStorage storage;
  private final Renderer renderer;
  private final ReportMetrics metrics;

  public ReservedReportGeneration(
      ReportReservationClient api,
      ReservedReportStorage storage,
      Renderer renderer,
      ReportMetrics metrics) {
    this.api = Objects.requireNonNull(api);
    this.storage = Objects.requireNonNull(storage);
    this.renderer = Objects.requireNonNull(renderer);
    this.metrics = Objects.requireNonNull(metrics);
  }

  boolean process(ReportRequest request, int count, StatusPublisher publisher) throws Exception {
    UUID attempt = UUID.randomUUID();
    String key = ReportProcessor.StoredReport.keyFor(request.sessionId(), request.reportId());
    boolean existedBeforeReservation;
    try {
      existedBeforeReservation = storage.head(key).isPresent();
    } catch (RuntimeException failure) {
      return failWithoutReservation(request, count, publisher, failure);
    }
    while (true) {
      Acquisition acquisition;
      try {
        acquisition = acquire(request.reportId(), attempt);
      } catch (Rejected rejected) {
        if (retry(rejected)) {
          continue;
        }
        return failWithoutReservation(request, count, publisher, rejected);
      } catch (RuntimeException | IOException failure) {
        return failWithoutReservation(request, count, publisher, failure);
      }
      try {
        if ("concluded".equals(acquisition.state())) {
          Completion completion = acquisition.completion();
          if ("ready".equals(completion.status())) {
            validateKey(key, completion.pdf().storageKey());
            storage.verifyDefinitive(
                new ObjectVersion(completion.pdf(), completion.definitiveVersion()));
          }
          return publish(request, completion, count, publisher);
        }
        try (var lease = new ReportLease(api, request.reportId(), acquisition.lease())) {
          Completion completion =
              finish(
                  request,
                  key,
                  count,
                  publisher,
                  acquisition.finalization(),
                  lease,
                  existedBeforeReservation);
          return publish(request, completion, count, publisher);
        }
      } catch (Rejected rejected) {
        if (!retry(rejected)) {
          throw rejected;
        }
      }
    }
  }

  /** Volta à aquisição na reserva ocupada (após o {@code Retry-After}) ou perdida. */
  private static boolean retry(Rejected rejected) throws InterruptedException {
    if (rejected.is("reservation_occupied")) {
      Thread.sleep(rejected.delay());
      return true;
    }
    return rejected.is("reservation_lost") || rejected.is("finalization_started");
  }

  /**
   * Falha no HEAD anterior à reserva ou ao adquiri-la, sem concessão e portanto sem recibo
   * (argos-report#13). Antes da última entrega, a exceção segue para a espera e o nack ({@code
   * 0412-espera}). Na última ({@code MQ-RT-18}), publica {@code failed} sem recibo, que a API só
   * aceita enquanto a reserva não começou a finalizar ({@code 022-P-02}), e devolve a entrega para
   * a DLQ.
   */
  private static boolean failWithoutReservation(
      ReportRequest request, int count, StatusPublisher publisher, Exception failure)
      throws Exception {
    if (count < 2) {
      throw failure;
    }
    LOG.warning(
        "Relatório sem reserva na última tentativa ("
            + failure.getClass().getSimpleName()
            + "); publicando failed sem recibo.");
    publisher.publish(ReportStatus.failed(request.reportId()));
    return false;
  }

  private Acquisition acquire(UUID reportId, UUID attempt)
      throws InterruptedException, IOException {
    Acquisition acquisition;
    try {
      acquisition = api.acquire(reportId, attempt);
    } catch (Unavailable uncertain) {
      // A concessão pode ter sido persistida apesar da perda da resposta.
      acquisition = api.acquire(reportId, attempt);
    }
    if (!"concluded".equals(acquisition.state())
        && (!"granted".equals(acquisition.state()) || acquisition.lease() == null)) {
      throw new IOException("Resposta de aquisição inválida");
    }
    return acquisition;
  }

  private Completion finish(
      ReportRequest request,
      String key,
      int count,
      StatusPublisher publisher,
      Finalization pending,
      ReportLease lease,
      boolean existedBeforeReservation)
      throws Exception {
    Optional<ObjectVersion> existing = storage.head(key);
    if (pending == null) {
      if (existedBeforeReservation && existing.isEmpty()) {
        throw new IOException("O PDF deixou de estar visível durante a aquisição");
      }
      byte[] bytes;
      if (existing.isPresent()) {
        bytes = storage.verifyDefinitive(existing.get());
      } else {
        lease.renew();
        publisher.publish(ReportStatus.processing(request.reportId()));
        var sample = metrics.start();
        try {
          bytes = renderer.render(request, lease::renew);
          metrics.finished(request.type(), sample, true);
        } catch (Rejected | Unavailable | InterruptedException interrupted) {
          throw interrupted;
        } catch (Exception failure) {
          metrics.failed(request.type());
          metrics.finished(request.type(), sample, false);
          if (count < 2) {
            throw failure;
          }
          String error = ReportStatus.failed(request.reportId()).error();
          Completion failed = api.failed(request.reportId(), lease.renew(), count, error);
          if (!"failed".equals(failed.status()) || !error.equals(failed.error())) {
            throw new IOException("Recibo incompatível com a falha de geração");
          }
          return failed;
        }
      }
      lease.renew();
      var staged = storage.stage(request.reportId(), key, bytes);
      pending =
          api.start(
              request.reportId(), lease.renew(), staged.key(), staged.version(), staged.pdf());
      if (!pending.temporaryKey().equals(staged.key())
          || !pending.temporaryVersion().equals(staged.version())
          || !pending.pdf().equals(staged.pdf())) {
        throw new IOException("Finalização retornada diverge da versão temporária");
      }
    }
    validateKey(key, pending.pdf().storageKey());
    ObjectVersion definitive;
    if (existing.isPresent()) {
      definitive = existing.get();
      if (!pending.pdf().equals(definitive.pdf())) {
        throw new IOException("Metadados definitivos divergem da finalização");
      }
      storage.verifyDefinitive(definitive);
    } else {
      byte[] bytes = storage.readTemporary(request.reportId(), pending);
      lease.renew();
      Optional<ObjectVersion> created;
      try {
        created = storage.create(pending.pdf(), bytes, lease::renew);
      } catch (SdkClientException uncertain) {
        // Uma resposta de escrita incerta só pode concluir se os bytes definitivos conferirem.
        created = Optional.empty();
      }
      if (created.isPresent()) {
        definitive = created.get();
        metrics.stored(request.type(), bytes.length);
        storage.verifyDefinitive(definitive);
      } else {
        definitive = storage.reconcile(pending.pdf());
      }
    }
    Completion completion =
        api.ready(request.reportId(), lease.renew(), pending, definitive.version());
    if (!"ready".equals(completion.status())
        || !pending.finalizationId().equals(completion.finalizationId())
        || !definitive.version().equals(completion.definitiveVersion())
        || !pending.pdf().equals(completion.pdf())) {
      throw new IOException("Recibo incompatível com a finalização");
    }
    return completion;
  }

  private boolean publish(
      ReportRequest request, Completion completion, int count, StatusPublisher publisher)
      throws Exception {
    if ("ready".equals(completion.status())) {
      var pdf = completion.pdf();
      publisher.publish(
          ReportStatus.authorizedReady(request.reportId(), pdf, completion.receipt()));
      return true;
    }
    publisher.publish(
        ReportStatus.authorizedFailed(
            request.reportId(), completion.error(), completion.receipt()));
    return count < 2;
  }

  private static void validateKey(String expected, String actual) throws IOException {
    if (!expected.equals(actual)) {
      throw new IOException("Chave de PDF incompatível com o pedido");
    }
  }

  @FunctionalInterface
  public interface Renderer {
    byte[] render(ReportRequest request, CheckLease check) throws Exception;
  }

  @FunctionalInterface
  public interface CheckLease {
    void verify() throws InterruptedException;
  }
}
