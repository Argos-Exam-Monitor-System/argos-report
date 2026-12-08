package br.edu.argos.report.messaging;

import br.edu.argos.report.backend.ReportReservationClient;
import br.edu.argos.report.backend.ReportReservationClient.Lease;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/** Renova enquanto I/O ou Jasper estão em execução e cerca cada novo efeito com a API. */
final class ReportLease implements AutoCloseable {
  private static final Logger LOG = Logger.getLogger(ReportLease.class.getName());
  private final ReportReservationClient api;
  private final UUID reportId;
  private final ScheduledExecutorService heartbeat =
      Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("report-lease").factory());
  private Lease lease;
  private RuntimeException renewalFailure;

  ReportLease(ReportReservationClient api, UUID reportId, Lease lease) {
    this.api = api;
    this.reportId = reportId;
    this.lease = lease;
    heartbeat.scheduleWithFixedDelay(this::backgroundRenew, 10, 10, TimeUnit.SECONDS);
  }

  synchronized Lease renew() throws InterruptedException {
    if (renewalFailure != null) {
      throw renewalFailure;
    }
    if (Thread.currentThread().isInterrupted()) {
      throw new InterruptedException();
    }
    Lease renewed = api.renew(reportId, lease);
    if (!lease.token().equals(renewed.token()) || lease.version() != renewed.version()) {
      throw new IllegalStateException("A renovação retornou outra concessão");
    }
    lease = renewed;
    return lease;
  }

  private synchronized void backgroundRenew() {
    try {
      renew();
    } catch (InterruptedException stopped) {
      Thread.currentThread().interrupt();
    } catch (RuntimeException failure) {
      renewalFailure = failure;
    }
  }

  @Override
  public void close() {
    heartbeat.shutdownNow();
    release();
  }

  private synchronized void release() {
    try {
      api.release(reportId, lease);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
    } catch (RuntimeException rejected) {
      LOG.fine("Concessão não liberada; a validade permanece a cargo da API");
    }
  }
}
