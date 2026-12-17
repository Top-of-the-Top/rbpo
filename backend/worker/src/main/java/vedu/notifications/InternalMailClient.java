package vedu.notifications;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import vedu.shared.broker.api.DeliveryLetter;

@Component
class InternalMailClient implements LetterSource {
  private final HttpClient http;
  private final JsonMapper json;
  private final URI base;
  private final String key;

  InternalMailClient(JsonMapper json, @Value("${API_INTERNAL_URL:https://api:8080}") URI base,
                     @Value("${WORKER_API_KEY}") String key, @Value("${API_CA_CERT:}") String authority)
      throws IOException, GeneralSecurityException {
    if (!"https".equals(base.getScheme()) || base.getHost() == null || base.getUserInfo() != null) {
      throw new IllegalArgumentException("Worker requires HTTPS");
    }
    var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2));
    if (!authority.isBlank()) builder.sslContext(trust(Path.of(authority)));
    this.http = builder.build();
    this.json = json;
    this.base = base;
    this.key = key;
  }

  private static SSLContext trust(Path certificate) throws IOException, GeneralSecurityException {
    var keys = KeyStore.getInstance(KeyStore.getDefaultType());
    keys.load(null);
    try (var stream = Files.newInputStream(certificate)) {
      keys.setCertificateEntry("vedu-api", CertificateFactory.getInstance("X.509").generateCertificate(stream));
    }
    var managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    managers.init(keys);
    var context = SSLContext.getInstance("TLS");
    context.init(null, managers.getTrustManagers(), null);
    return context;
  }

  public Optional<DeliveryLetter> load(String kind, UUID id) {
    var request = HttpRequest.newBuilder(base.resolve("/internal/mail/" + kind + "/" + id))
        .header("X-Worker-Key", key)
        .timeout(Duration.ofSeconds(5))
        .POST(HttpRequest.BodyPublishers.noBody()).build();
    try {
      var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
      return switch (response.statusCode()) {
        case 200 -> Optional.of(json.readValue(response.body(), DeliveryLetter.class));
        case 204 -> Optional.empty();
        default -> throw new IllegalStateException("Mailbox unavailable");
      };
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Mailbox interrupted");
    } catch (IOException e) {
      throw new IllegalStateException("Mailbox unavailable");
    }
  }
}
