package vedu.tasks.infrastructure.attachments;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class StorageTimeoutTest {
  @Test
  void sr20BoundsAStalledObjectReadAfterHeadersHaveArrived() throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    var release = new CountDownLatch(1);
    server.createContext("/", exchange -> {
      try (exchange) {
        exchange.sendResponseHeaders(200, 4096);
        exchange.getResponseBody().write(1);
        exchange.getResponseBody().flush();
        release.await(8, TimeUnit.SECONDS);
      } catch (InterruptedException stopped) {
        Thread.currentThread().interrupt();
      }
    });
    server.start();
    String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
    try (var store = new MinioStore(endpoint, endpoint, "test", "test-only")) {
      long start = System.nanoTime();
      try (var in = store.read(UUID.randomUUID())) {
        assertThrows(IOException.class, in::readAllBytes);
        assertTrue(Duration.ofNanos(System.nanoTime() - start).toSeconds() < 7);
      }
    } finally {
      release.countDown();
      server.stop(0);
    }
  }
}
