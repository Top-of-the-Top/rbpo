package vedu.notifications;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class InternalMailClientTest {
  @Test
  void sr15UsesDefaultTrustOnlyWhenNoPrivateAuthorityIsConfigured() {
    var mapper = JsonMapper.builder().build();
    var endpoint = URI.create("https://api:8080");
    assertDoesNotThrow(() -> new InternalMailClient(mapper, endpoint, "test", ""));
    assertThrows(java.io.IOException.class,
        () -> new InternalMailClient(mapper, endpoint, "test", "/nonexistent/vedu/ca.pem"));
  }

  @Test
  void sr15RefusesUnencryptedInternalConnectionBeforeSendingCredentials() {
    var mapper = JsonMapper.builder().build();
    assertThrows(IllegalArgumentException.class,
        () -> new InternalMailClient(mapper, URI.create("http://api:8080"), "test", ""));
  }
}
