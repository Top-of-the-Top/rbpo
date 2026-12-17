package vedu.notifications;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;
import vedu.shared.broker.api.DeliveryLetter;

class MailboxTransportTest {
  @Test
  void sr15OnlyTrustsConfiguredAuthorityAndHandlesEveryDeliveryOutcome(@TempDir Path temp) throws Exception {
    var mapper = JsonMapper.builder().build();
    var expected = new DeliveryLetter("person@example.org", "Topic", "Message");
    var id = UUID.randomUUID();
    var status = new AtomicInteger(200);
    var server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    var certificate = temp.resolve("server.cer");
    server.setHttpsConfigurator(new HttpsConfigurator(serverContext(temp, certificate)));
    server.createContext("/internal/mail/otp/" + id, exchange -> {
      try (exchange) {
        if (!"POST".equals(exchange.getRequestMethod())
            || !"test-only".equals(exchange.getRequestHeaders().getFirst("X-Worker-Key"))) {
          exchange.sendResponseHeaders(401, -1);
        } else if (status.get() == 200) {
          byte[] response = mapper.writeValueAsBytes(expected);
          exchange.sendResponseHeaders(200, response.length);
          exchange.getResponseBody().write(response);
        } else {
          exchange.sendResponseHeaders(status.get(), -1);
        }
      }
    });
    server.start();
    try {
      var endpoint = URI.create("https://127.0.0.1:" + server.getAddress().getPort());
      var untrusted = new InternalMailClient(mapper, endpoint, "test-only", "");
      assertThrows(IllegalStateException.class, () -> untrusted.load("otp", id));
      var client = new InternalMailClient(mapper, endpoint, "test-only", certificate.toString());
      assertEquals(expected, client.load("otp", id).orElseThrow());
      status.set(204);
      assertTrue(client.load("otp", id).isEmpty());
      status.set(503);
      assertThrows(IllegalStateException.class, () -> client.load("otp", id));
      assertThrows(IllegalStateException.class, () -> client.load("assignment", id));
    } finally {
      server.stop(0);
    }
  }

  private static SSLContext serverContext(Path temp, Path certificate) throws Exception {
    Path store = temp.resolve("mailbox.p12");
    String password = UUID.randomUUID().toString();
    var command = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
        "-genkeypair", "-alias", "server", "-keyalg", "EC", "-dname", "CN=localhost",
        "-ext", "SAN=ip:127.0.0.1", "-validity", "1", "-keystore", store.toString(),
        "-storepass:env", "TEST_STORE_PASS", "-storetype", "PKCS12");
    command.environment().put("TEST_STORE_PASS", password);
    var generation = command.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    assertEquals(0, generation.waitFor());
    var keys = KeyStore.getInstance(store.toFile(), password.toCharArray());
    java.nio.file.Files.write(certificate, keys.getCertificate("server").getEncoded());
    var managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    managers.init(keys, password.toCharArray());
    var context = SSLContext.getInstance("TLS");
    context.init(managers.getKeyManagers(), null, null);
    return context;
  }
}
