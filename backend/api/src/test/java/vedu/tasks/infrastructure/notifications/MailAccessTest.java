package vedu.tasks.infrastructure.notifications;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class MailAccessTest {
  @LocalServerPort int port;
  @Value("${security.worker-key}") String key;

  @Test
  void sr13MailboxRejectsPublicTrafficAndReturnsNoSecretsForUnknownJobs() throws Exception {
    try (var http = HttpClient.newHttpClient()) {
      for (String kind : new String[]{"otp", "assignment"}) {
        var request = HttpRequest.newBuilder(URI.create(
            "http://127.0.0.1:" + port + "/internal/mail/" + kind + "/" + UUID.randomUUID()))
            .POST(HttpRequest.BodyPublishers.noBody());
        assertEquals(401, http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode());
        request.header("X-Worker-Key", "invalid");
        assertEquals(401, http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode());
        request.setHeader("X-Worker-Key", key);
        var result = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(204, result.statusCode());
        assertEquals("", result.body());
      }
      var schema = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/v3/api-docs"))
          .GET().build(), HttpResponse.BodyHandlers.ofString());
      assertEquals(200, schema.statusCode());
      assertFalse(schema.body().contains("/internal/"));
      assertTrue(schema.body().contains("/attachments/{attachmentId}/parts"));
    }
  }
}
