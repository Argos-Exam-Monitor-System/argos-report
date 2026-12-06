package br.edu.argos.report;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Servidor de fixtures T51 de teste; não é um importador nem substitui a API real. */
public final class Mass50FixtureServer implements AutoCloseable {
  private final HttpServer server;
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
  private final Map<String, byte[]> routes = new HashMap<>();
  private final String key;

  Mass50FixtureServer(Path root, String key, int port) throws IOException {
    if (key == null || key.isBlank()) {
      throw new IllegalArgumentException("REPORT_FIXTURE_API_KEY obrigatória");
    }
    this.key = key;
    var manifest =
        Mass50Fixture.JSON.readValue(
            root.resolve("manifest.json").toFile(), Mass50Fixture.Manifest.class);
    String base = "/api/v1/internal/sessions/" + manifest.sessionId();
    routes.put(base + "/report-data", Files.readAllBytes(root.resolve("session-report-data.json")));
    for (var id : manifest.participationIds()) {
      routes.put(
          base + "/participations/" + id + "/report-data",
          Files.readAllBytes(root.resolve("individual/" + id + ".json")));
    }
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
    server.setExecutor(executor);
    server.createContext("/", this::respond);
    server.start();
  }

  URI baseUrl() {
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
  }

  private void respond(HttpExchange exchange) throws IOException {
    try (exchange) {
      if (!key.equals(exchange.getRequestHeaders().getFirst("X-API-Key"))) {
        exchange.sendResponseHeaders(403, -1);
        return;
      }
      if (!"GET".equals(exchange.getRequestMethod())) {
        exchange.sendResponseHeaders(405, -1);
        return;
      }
      byte[] body = routes.get(exchange.getRequestURI().toString());
      if (body == null) {
        exchange.sendResponseHeaders(404, -1);
        return;
      }
      exchange.getResponseHeaders().set("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
    }
  }

  public static void main(String[] args) throws Exception {
    if (args.length != 2) {
      throw new IllegalArgumentException("Uso: Mass50FixtureServer <diretório da massa> <porta>");
    }
    var server =
        new Mass50FixtureServer(
            Path.of(args[0]), System.getenv("REPORT_FIXTURE_API_KEY"), Integer.parseInt(args[1]));
    Runtime.getRuntime().addShutdownHook(new Thread(server::close));
    System.out.println("Servidor de fixtures T51: " + server.baseUrl());
    new CountDownLatch(1).await();
  }

  @Override
  public void close() {
    server.stop(0);
    executor.close();
  }
}
