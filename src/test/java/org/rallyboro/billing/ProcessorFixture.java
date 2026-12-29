package org.rallyboro.billing;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

abstract class ProcessorFixture {
  static final String ORIGIN = "https://rally.example";

  record Request(String method, URI uri, Headers headers, String body) {}

  final Queue<Request> requests = new ConcurrentLinkedQueue<>();
  final Queue<String> responses = new ConcurrentLinkedQueue<>();
  private HttpServer server;
  URI api;

  @BeforeEach
  void startProcessor() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          try (exchange) {
            requests.add(
                new Request(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI(),
                    exchange.getRequestHeaders(),
                    new String(exchange.getRequestBody().readAllBytes(), UTF_8)));
            String response = responses.poll();
            if (response == null) {
              exchange.sendResponseHeaders(503, -1);
              return;
            }
            byte[] bytes = response.getBytes(UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
          }
        });
    server.start();
    api = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
  }

  @AfterEach
  void stopProcessor() {
    server.stop(0);
  }
}
