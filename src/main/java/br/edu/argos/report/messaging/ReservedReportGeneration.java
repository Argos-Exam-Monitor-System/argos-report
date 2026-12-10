package br.edu.argos.report.messaging;

import br.edu.argos.report.backend.ReportReservationClient;
import br.edu.argos.report.backend.ReportReservationClient.Acquisition;
import br.edu.argos.report.backend.ReportReservationClient.Completion;
import br.edu.argos.report.backend.ReportReservationClient.Finalization;
import br.edu.argos.report.backend.ReportReservationClient.Lease;
import br.edu.argos.report.backend.ReportReservationClient.Rejected;
import br.edu.argos.report.backend.ReportReservationClient.Unavailable;
import br.edu.argos.report.metrics.ReportMetrics;
import br.edu.argos.report.storage.ReservedReportStorage;
import br.edu.argos.report.storage.ReservedReportStorage.ObjectVersion;
import br.edu.argos.report.storage.ReservedReportStorage.Temporary;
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
      return failWithoutReceipt(request, count, publisher, failure);
    }
    while (true) {
      Acquisition acquisition;
      try {
        acquisition = acquire(request.reportId(), attempt);
      } catch (Rejected rejected) {
        if (retry(rejected)) {
          continue;
        }
        return failWithoutReceipt(request, count, publisher, rejected);
      } catch (RuntimeException | IOException failure) {
        return failWithoutReceipt(request, count, publisher, failure);
      }
      try {
        if ("concluded".equals(acquisition.state())) {
          return publishConcluded(request, key, acquisition.completion(), count, publisher);
        }
        try (var lease = new ReportLease(api, request.reportId(), acquisition.lease())) {
          return finish(
              request,
              key,
              attempt,
              count,
              publisher,
              acquisition.finalization(),
              lease,
              existedBeforeReservation);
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
    if (!reacquires(rejected)) {
      return false;
    }
    if (rejected.is("reservation_occupied")) {
      Thread.sleep(rejected.delay());
    }
    return true;
  }

  private static boolean reacquires(Rejected rejected) {
    return rejected.is("reservation_occupied")
        || rejected.is("reservation_lost")
        || rejected.is("finalization_started");
  }

  /**
   * Falha sem recibo da API (argos-report#13): antes da concessão (HEAD anterior à reserva ou
   * aquisição) ou, já com a concessão, quando a própria autorização de {@code failed} falha. Antes
   * da última entrega, a exceção segue para a espera e o nack ({@code 0412-espera}). Na última
   * ({@code MQ-RT-18}), publica {@code failed} sem recibo, que a API só aceita enquanto a reserva
   * não começou a finalizar nem concluiu ({@code 022-P-02}), e devolve a entrega para a DLQ.
   */
  private static boolean failWithoutReceipt(
      ReportRequest request, int count, StatusPublisher publisher, Exception failure)
      throws Exception {
    if (count < 2) {
      throw failure;
    }
    LOG.warning(
        "Falha sem recibo na última tentativa ("
            + failure.getClass().getSimpleName()
            + "); publicando failed sem recibo.");
    publisher.publish(ReportStatus.failed(request.reportId()));
    return false;
  }

  /**
   * Falha com a concessão e antes de a finalização começar (argos-report#13). Antes da última
   * entrega, ou se a reserva estiver ocupada, perdida ou já finalizando, a exceção segue para a
   * espera e o nack ou para a nova aquisição. Na última ({@code MQ-RT-18}), pede à API a conclusão
   * {@code failed} e a publica com o recibo.
   *
   * <p>Se a resposta se perder, o {@code failed} pode ter sido gravado: repete uma vez com a mesma
   * prova, que devolve o mesmo resultado, e depois consulta a reserva por {@link #reconcileFailed}.
   * Se a API responder concessão perdida ou finalização iniciada, outra titular pode estar gerando,
   * e o serviço volta à aquisição em vez de publicar {@code failed} antes da hora. Outra rejeição
   * publica {@code failed} sem recibo.
   */
  private boolean failBeforeFinalization(
      ReportRequest request,
      String key,
      UUID attempt,
      int count,
      StatusPublisher publisher,
      ReportLease lease,
      Exception failure)
      throws Exception {
    if (count < 2 || failure instanceof Rejected rejected && reacquires(rejected)) {
      throw failure;
    }
    String error = ReportStatus.failed(request.reportId()).error();
    Completion failed;
    try {
      Lease proof = lease.renew();
      try {
        failed = api.failed(request.reportId(), proof, count, error);
      } catch (Rejected rejected) {
        throw rejected;
      } catch (RuntimeException uncertain) {
        // O failed pode ter sido gravado apesar da perda da resposta.
        failed = api.failed(request.reportId(), proof, count, error);
      }
    } catch (Rejected rejected) {
      if (reacquires(rejected)) {
        throw rejected;
      }
      return failWithoutReceipt(request, count, publisher, rejected);
    } catch (RuntimeException uncertain) {
      return reconcileFailed(request, key, attempt, count, publisher, uncertain);
    }
    if (!"failed".equals(failed.status()) || !error.equals(failed.error())) {
      throw new IOException("Recibo incompatível com a falha de geração");
    }
    return publish(request, failed, count, publisher);
  }

  /**
   * Sem resposta do {@code failed}, consulta a reserva por uma única aquisição da mesma tentativa.
   * Com a conclusão gravada, a aquisição devolve {@code concluded}, publicada com o recibo. Se ela
   * falhar ou devolver a concessão (o {@code failed} não foi gravado), publica {@code failed} sem
   * recibo e libera a concessão. Com a reserva ocupada por outra titular, volta à aquisição. Com
   * finalização registrada, não publica nada, como na falha depois do {@code start}.
   */
  private boolean reconcileFailed(
      ReportRequest request,
      String key,
      UUID attempt,
      int count,
      StatusPublisher publisher,
      RuntimeException uncertain)
      throws Exception {
    Acquisition acquisition;
    try {
      acquisition = api.acquire(request.reportId(), attempt);
    } catch (Rejected rejected) {
      if (reacquires(rejected)) {
        throw rejected;
      }
      return failWithoutReceipt(request, count, publisher, uncertain);
    } catch (RuntimeException unavailable) {
      return failWithoutReceipt(request, count, publisher, uncertain);
    }
    if ("concluded".equals(acquisition.state()) && acquisition.completion() != null) {
      return publishConcluded(request, key, acquisition.completion(), count, publisher);
    }
    if (acquisition.lease() != null) {
      new ReportLease(api, request.reportId(), acquisition.lease()).close();
    }
    if (acquisition.finalization() != null) {
      // Um start com a resposta perdida foi gravado: a API recusaria failed (022-P-02).
      throw new IOException("A reserva tem finalização registrada");
    }
    return failWithoutReceipt(request, count, publisher, uncertain);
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

  /**
   * Conclui a reserva concedida. Sem finalização retomada, tudo até o {@code start} aceito pela API
   * pode terminar em {@code failed} na última entrega. Depois dele, a API recusaria {@code failed}
   * ({@code 022-P-02}) e a finalização registrada continua retomável ({@code 0612-reservas}).
   */
  private boolean finish(
      ReportRequest request,
      String key,
      UUID attempt,
      int count,
      StatusPublisher publisher,
      Finalization resumed,
      ReportLease lease,
      boolean existedBeforeReservation)
      throws Exception {
    Optional<ObjectVersion> existing;
    Long renderNanos = null;
    Finalization pending = resumed;
    if (pending == null) {
      Temporary staged;
      try {
        existing = storage.head(key);
        if (existedBeforeReservation && existing.isEmpty()) {
          throw new IOException("O PDF deixou de estar visível durante a aquisição");
        }
        byte[] bytes;
        if (existing.isPresent()) {
          bytes = storage.verifyDefinitive(existing.get());
        } else {
          Rendered rendered = render(request, publisher, lease);
          bytes = rendered.bytes();
          renderNanos = rendered.nanos();
        }
        lease.renew();
        staged = storage.stage(request.reportId(), key, bytes);
        pending =
            api.start(
                request.reportId(), lease.renew(), staged.key(), staged.version(), staged.pdf());
      } catch (InterruptedException interrupted) {
        throw interrupted;
      } catch (Exception failure) {
        return failBeforeFinalization(request, key, attempt, count, publisher, lease, failure);
      }
      if (!pending.temporaryKey().equals(staged.key())
          || !pending.temporaryVersion().equals(staged.version())
          || !pending.pdf().equals(staged.pdf())) {
        throw new IOException("Finalização retornada diverge da versão temporária");
      }
    } else {
      existing = storage.head(key);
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
        storage.verifyDefinitive(definitive);
        metrics.stored(request.type());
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
    metrics.generated(request.type(), definitive.pdf().size(), renderNanos);
    return publish(request, completion, count, publisher);
  }

  /**
   * Gera o PDF com o Jasper; a falha segue para {@link #failBeforeFinalization}. A duração do
   * sucesso só é registrada depois da autorização {@code ready} ({@link ReportMetrics#generated}).
   */
  private Rendered render(ReportRequest request, StatusPublisher publisher, ReportLease lease)
      throws Exception {
    lease.renew();
    publisher.publish(ReportStatus.processing(request.reportId()));
    var sample = metrics.start();
    long started = System.nanoTime();
    try {
      byte[] bytes = renderer.render(request, lease::renew);
      return new Rendered(bytes, System.nanoTime() - started);
    } catch (Rejected | Unavailable | InterruptedException interrupted) {
      throw interrupted;
    } catch (Exception failure) {
      metrics.failed(request.type());
      metrics.finished(request.type(), sample, false);
      throw failure;
    }
  }

  /** PDF gerado e o tempo do Jasper, da consulta T51 até o fim da renderização. */
  private record Rendered(byte[] bytes, long nanos) {}

  /**
   * Publica uma conclusão já autorizada; o {@code ready} só depois de conferir o PDF definitivo.
   */
  private boolean publishConcluded(
      ReportRequest request,
      String key,
      Completion completion,
      int count,
      StatusPublisher publisher)
      throws Exception {
    if ("ready".equals(completion.status())) {
      validateKey(key, completion.pdf().storageKey());
      storage.verifyDefinitive(new ObjectVersion(completion.pdf(), completion.definitiveVersion()));
    }
    return publish(request, completion, count, publisher);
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
