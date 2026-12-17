package vedu.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "security.worker-key=test-only-internal-request-header",
    "security.require-tls=true", "springdoc.api-docs.enabled=false", "springdoc.swagger-ui.enabled=false"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ProductionWebTest {
  @LocalServerPort int port;
  @Autowired MockMvc web;

  @Test
  void sr15RefusesCleartextAndForgedProxyHeadersEvenOnInternalRoutes() throws Exception {
    try (var client = HttpClient.newHttpClient()) {
      for (String path : new String[]{"/api/auth/login", "/internal/mail/otp/invalid"}) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .timeout(Duration.ofSeconds(15)).header("X-Forwarded-Proto", "https")
            .POST(HttpRequest.BodyPublishers.noBody()).build();
        var result = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).isEqualTo(403);
        assertThat(result.body()).contains("HTTPS_REQUIRED");
      }
    }
  }

  @Test
  void sr15TokensOutsideAuthorizationAreIgnored() throws Exception {
    var result = web.perform(get("/api/user?access_token=not-a-credential").secure(true))
        .andExpect(status().isUnauthorized()).andExpect(header().exists("Strict-Transport-Security")).andReturn();
    assertThat(result.getResponse().getContentAsString()).doesNotContain("not-a-credential");
  }

  @Test
  void sr15CrossOriginRestrictedAndDocumentationClosedByDefault() throws Exception {
    web.perform(get("/api/user").secure(true).header("Origin", "https://unrelated.example"))
        .andExpect(status().isForbidden());
    web.perform(get("/v3/api-docs").secure(true)).andExpect(status().isUnauthorized());
    web.perform(get("/swagger-ui/index.html").secure(true)).andExpect(status().isUnauthorized());
  }

  @Test
  void sr15RejectsDuplicateWorkerIdentity() throws Exception {
    web.perform(post("/internal/mail/otp/invalid").secure(true)
        .header("X-Worker-Key", "test-only-internal-request-header", "second"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void sr14ChunkedBodyCannotBypassTheSizeLimit() throws Exception {
    web.perform(post("/api/graphql").secure(true).header("Transfer-Encoding", "chunked"))
        .andExpect(status().is(413));
  }

  @Test
  void sr14OversizedHttpRequestsNeverReachGraphql() throws Exception {
    web.perform(post("/api/graphql").secure(true).content("a".repeat(262145)))
        .andExpect(status().is(413));
  }
}
