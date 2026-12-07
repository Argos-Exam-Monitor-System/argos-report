package br.edu.argos.report;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Encaminha TCP de uma porta de loopback para o MinIO. Ao ser parado, fecha as conexões abertas e
 * recusa as novas, como o {@code docker stop} da issue #13, sem afetar o MinIO dos outros testes.
 */
final class TcpRelay implements AutoCloseable {
  private final ServerSocket server;
  private final String host;
  private final int port;
  private final Set<Socket> sockets = new HashSet<>();
  private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();
  private boolean stopped;

  TcpRelay(URI target) throws IOException {
    host = target.getHost();
    port = target.getPort();
    server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    threads.submit(this::accept);
  }

  URI endpoint() {
    return URI.create("http://127.0.0.1:" + server.getLocalPort());
  }

  private void accept() {
    while (true) {
      Socket client;
      Socket upstream;
      try {
        client = server.accept();
      } catch (IOException closed) {
        return;
      }
      try {
        upstream = new Socket(host, port);
      } catch (IOException unreachable) {
        quietly(client);
        continue;
      }
      synchronized (this) {
        if (stopped) {
          quietly(client);
          quietly(upstream);
          return;
        }
        sockets.add(client);
        sockets.add(upstream);
      }
      threads.submit(() -> pipe(client, upstream));
      threads.submit(() -> pipe(upstream, client));
    }
  }

  private static void pipe(Socket from, Socket to) {
    try {
      from.getInputStream().transferTo(to.getOutputStream());
    } catch (IOException closed) {
      // O outro lado fechou ou o relay foi parado.
    } finally {
      quietly(from);
      quietly(to);
    }
  }

  /** Para de aceitar conexões e derruba as abertas, inclusive as do pool do cliente S3. */
  synchronized void stop() {
    stopped = true;
    quietly(server);
    sockets.forEach(TcpRelay::quietly);
    sockets.clear();
  }

  @Override
  public void close() {
    stop();
    threads.shutdownNow();
  }

  private static void quietly(AutoCloseable closeable) {
    try {
      closeable.close();
    } catch (Exception ignored) {
      // Fechamento de teste.
    }
  }
}
