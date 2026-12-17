package vedu.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import vedu.auth.application.dto.TokenPair;
import vedu.auth.application.ports.OtpDelivery;
import vedu.auth.application.ports.RefreshTokenStore;
import vedu.auth.application.ports.SessionTokens;
import vedu.user.application.UserService;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AuthFlowTest {
  @LocalServerPort int port;
  @Autowired OtpDelivery mail;
  @Autowired ObjectMapper mapper;
  @Autowired StringRedisTemplate redis;
  @Autowired JdbcTemplate db;
  @Autowired SessionTokens jwt;
  @Autowired UserService profiles;
  @Autowired RefreshTokenStore sessions;
  @Autowired RequestMappingHandlerMapping requestMappingHandlerMapping;

  private final HttpClient client = HttpClient.newHttpClient();
  private final String username = "member-" + UUID.randomUUID();
  private final String email = username + "@example.org";

  @Test
  void sr08Sr11Sr13RegistrationAndRotationNeverStoreRawSecrets() throws Exception {
    UUID id = register(username);
    String code = code(id);
    String stored = redis.<String,String>opsForHash().get("challenge:" + id, "data");
    var data = mapper.readTree(stored);
    assertThat(data.has("code")).isFalse();
    assertThat(data.get("passwordHash").asString()).startsWith("$2");
    assertThat(data.get("encryptedEmail").asString()).isNotEqualTo(email);

    var tokens = verify(id, code);
    assertThat(mail.resolve(id)).isEmpty();
    assertThat(send("/api/auth/verify", verification(id, code), null).statusCode()).isEqualTo(400);
    var claims = jwt.parseRefreshToken(tokens.refreshToken());
    assertThat(redis.opsForValue().get("session:" + claims.tokenId())).isEqualTo(claims.userId() + ":0");
    assertThat(sessions.findAll(java.util.List.of("absent", claims.tokenId())))
        .containsOnlyKeys(claims.tokenId()).containsEntry(claims.tokenId(), new RefreshTokenStore.Session(claims.userId(), 0));
    assertThat(db.queryForObject("SELECT password_hash FROM users WHERE id=?", String.class, claims.userId()))
        .startsWith("$2");
    assertThat(send("/api/user", null, tokens.refreshToken()).statusCode()).isEqualTo(401);
    var old = refresh(tokens);
    var rotated = send("/api/auth/refresh", old, null);
    assertThat(rotated.statusCode()).isEqualTo(200);
    var replacement = mapper.readValue(rotated.body(), TokenPair.class);
    assertThat(sessions.findAll(java.util.List.of(claims.tokenId()))).isEmpty();
    assertThat(send("/api/auth/refresh", old, null).statusCode()).isEqualTo(401);
    assertThat(send("/api/user", null, tokens.accessToken()).statusCode()).isEqualTo(401);
    assertThat(send("/api/user", null, replacement.accessToken()).statusCode()).isEqualTo(200);
    assertThat(send("/api/auth/logout", refresh(replacement), null).statusCode()).isEqualTo(204);
    assertThat(send("/api/auth/logout", refresh(replacement), null).statusCode()).isEqualTo(204);
    assertThat(send("/api/user", null, replacement.accessToken()).statusCode()).isEqualTo(401);
    assertThat(send("/api/auth/refresh", refresh(replacement), null).statusCode()).isEqualTo(401);
  }

  @Test
  void sr11OnlyOneConcurrentRefreshCanConsumeSession() throws Exception {
    var request = refresh(createUser());
    Callable<Integer> operation = () -> send("/api/auth/refresh", request, null).statusCode();
    try (var pool = Executors.newFixedThreadPool(2)) {
      var left = pool.submit(operation);
      var right = pool.submit(operation);
      assertThat(java.util.List.of(left.get(), right.get())).containsExactlyInAnyOrder(200, 401);
    }
  }

  @Test
  void sr23RejectsControlCharactersBeforeStorage() throws Exception {
    String nul = String.valueOf((char) 92) + "u0000";
    String body = "{\"username\":\"bad" + nul + "\",\"password\":\"testing-password\"}";
    assertThat(send("/api/auth/login", body, null).statusCode()).isEqualTo(400);
    assertThat(send("/api/auth/recover", body, null).statusCode()).isEqualTo(400);
    var display = """
        {"username":"%s","email":"%s","displayName":"bad%s","password":"testing-password"}
        """.formatted(username, email, nul);
    assertThat(send("/api/auth/register", display, null).statusCode()).isEqualTo(400);
  }

  @Test
  void sr10Sr12LoginProtectsUnknownAccountsAndLocksPassword() throws Exception {
    createUser();
    var unknown = login("ghost-" + username, "bad-password");
    assertThat(unknown.statusCode()).isEqualTo(401);
    for (int i = 0; i < 5; i++) {
      var wrong = login(username, "bad-password");
      assertThat(wrong.statusCode()).isEqualTo(401);
      assertThat(wrong.body()).isEqualTo(unknown.body());
    }
    assertThat(login(username, "testing-password").statusCode()).isEqualTo(429);
    UUID taken = register("new-" + username);
    assertThat(mail.resolve(taken).orElseThrow().code()).isNull();
    assertThat(send("/api/auth/verify", verification(taken, "000000"), null).statusCode()).isEqualTo(400);
  }

  @Test
  void sr10Sr14ResendInvalidatesPreviousAndLimitsAttempts() throws Exception {
    UUID first = register(username);
    String original = code(first);
    UUID second = challenge(send("/api/auth/resend", challengeBody(first), null));
    assertThat(mail.resolve(first)).isEmpty();
    assertThat(send("/api/auth/verify", verification(first, original), null).statusCode()).isEqualTo(400);
    UUID third = challenge(send("/api/auth/resend", challengeBody(second), null));
    assertThat(send("/api/auth/resend", challengeBody(third), null).statusCode()).isEqualTo(429);
    var correct = code(third);
    String wrong = "000000".equals(correct) ? "000001" : "000000";
    for (int i = 0; i < 5; i++) {
      assertThat(send("/api/auth/verify", verification(third, wrong), null).statusCode()).isEqualTo(400);
    }
    assertThat(mail.resolve(third)).isEmpty();
    assertThat(send("/api/auth/verify", verification(third, correct), null).statusCode()).isEqualTo(400);
  }

  @Test
  void sr10ExpiredAndConcurrentlyUsedCodesAreRejected() throws Exception {
    UUID first = register(username);
    String old = code(first);
    redis.expire("challenge:" + first, Duration.ZERO);
    assertThat(send("/api/auth/verify", verification(first, old), null).statusCode()).isEqualTo(400);
    UUID next = register(username);
    String challenge = verification(next, code(next));
    Callable<Integer> operation = () -> send("/api/auth/verify", challenge, null).statusCode();
    try (var pool = Executors.newFixedThreadPool(2)) {
      var left = pool.submit(operation);
      var right = pool.submit(operation);
      assertThat(java.util.List.of(left.get(), right.get())).containsExactlyInAnyOrder(200, 400);
    }
  }

  @Test
  void sr11RecoveryCodeCannotAuthorizeLoginAndInvalidatesEarlierSessions() throws Exception {
    var initial = createUser();
    UUID pendingLogin = challenge(login(username, "testing-password"));
    String previousCode = code(pendingLogin);
    String recover = "{\"username\":\"" + username + "\"}";
    UUID missing = challenge(send("/api/auth/recover", recover.replace(username, "x-" + username), null));
    assertThat(mail.resolve(missing)).isEmpty();
    UUID challenge = challenge(send("/api/auth/recover", recover, null));
    String attempt = verification(challenge, code(challenge));
    assertThat(send("/api/auth/verify", attempt, null).statusCode()).isEqualTo(400);
    String reset = attempt.replace("}", ",\"newPassword\":\"replacement-password\"}");
    assertThat(send("/api/auth/recover/set", reset, null).statusCode()).isEqualTo(204);
    assertThat(send("/api/auth/recover/set", reset, null).statusCode()).isEqualTo(400);
    assertThat(send("/api/auth/verify", verification(pendingLogin, previousCode), null).statusCode()).isEqualTo(400);
    assertThat(send("/api/user", null, initial.accessToken()).statusCode()).isEqualTo(401);
    assertThat(send("/api/auth/refresh", refresh(initial), null).statusCode()).isEqualTo(401);
    assertThat(login(username, "testing-password").statusCode()).isEqualTo(401);
    UUID fresh = challenge(login(username, "replacement-password"));
    assertThat(verify(fresh, code(fresh)).accessToken()).isNotBlank();
  }

  @Test
  void sr11AuthenticatedPasswordChangeRequiresCurrentPasswordAndOwnCode() throws Exception {
    var token = createUser().accessToken();
    var path = "/api/auth/change-password";
    String body = "{\"currentPassword\":\"testing-password\"}";
    assertThat(send(path, body, null).statusCode()).isEqualTo(401);
    assertThat(send(path, body.replace("testing", "unknown"), token).statusCode()).isEqualTo(401);
    UUID id = challenge(send(path, body, token));
    var completion = verification(id, code(id)).replace("}", ",\"newPassword\":\"replacement-password\"}");
    assertThat(send("/api/auth/recover/set", completion, null).statusCode()).isEqualTo(400);
    assertThat(send(path + "/confirm", completion, token).statusCode()).isEqualTo(204);
    assertThat(send("/api/user", null, token).statusCode()).isEqualTo(401);
    assertThat(login(username, "testing-password").statusCode()).isEqualTo(401);
    assertThat(login(username, "replacement-password").statusCode()).isEqualTo(202);
  }

  @Test
  void sr11AnotherAccountCannotConsumeAChangeCodeIntendedForTheOwner() throws Exception {
    var owner = createUser().accessToken();
    String other = "guest-" + UUID.randomUUID();
    var registered = challenge(send("/api/auth/register", """
        {"username":"%s","email":"%s@example.org","displayName":"Guest","password":"testing-password"}
        """.formatted(other, other), null));
    String guest = verify(registered, code(registered)).accessToken();
    String path = "/api/auth/change-password";
    UUID id = challenge(send(path, "{\"currentPassword\":\"testing-password\"}", owner));
    String update = verification(id, code(id)).replace("}", ",\"newPassword\":\"replacement-password\"}");
    assertThat(send(path + "/confirm", update, guest).statusCode()).isEqualTo(400);
    assertThat(send(path + "/confirm", update, owner).statusCode()).isEqualTo(204);
    assertThat(send("/api/user", null, guest).statusCode()).isEqualTo(200);
    assertThat(send("/api/user", null, owner).statusCode()).isEqualTo(401);
  }

  @Test
  void sr11ChangedCredentialsInvalidateOtherOutstandingRecoveryCodes() throws Exception {
    createUser();
    String recover = "{\"username\":\"" + username + "\"}";
    UUID first = challenge(send("/api/auth/recover", recover, null));
    UUID second = challenge(send("/api/auth/recover", recover, null));
    String firstChange = verification(first, code(first)).replace("}", ",\"newPassword\":\"first-password\"}");
    String secondChange = verification(second, code(second)).replace("}", ",\"newPassword\":\"other-password\"}");
    assertThat(send("/api/auth/recover/set", firstChange, null).statusCode()).isEqualTo(204);
    assertThat(send("/api/auth/recover/set", secondChange, null).statusCode()).isEqualTo(400);
    assertThat(login(username, "other-password").statusCode()).isEqualTo(401);
    assertThat(login(username, "first-password").statusCode()).isEqualTo(202);
  }

  @Test
  void sr12ConfirmationDoesNotDiscloseWhichRegistrationFieldConflicts() throws Exception {
    UUID sameEmail = register("new-" + username);
    UUID sameUsername = challenge(send("/api/auth/register", """
        {"username":"%s","email":"other-%s","displayName":"Guest","password":"testing-password"}
        """.formatted(username, email), null));
    createUser();
    for (UUID id : java.util.List.of(sameEmail, sameUsername)) {
      var conflict = send("/api/auth/verify", verification(id, code(id)), null);
      assertThat(conflict.statusCode()).isEqualTo(409);
      assertThat(conflict.body()).isEqualTo("{\"code\":\"REGISTRATION_CONFLICT\"}");
    }
  }

  @Test
  void onlyOneRegistrationCanClaimTheSameLoginAndEmail() throws Exception {
    UUID first = register(username);
    UUID second = register(username);
    String left = verification(first, code(first));
    String right = verification(second, code(second));
    try (var pool = Executors.newFixedThreadPool(2)) {
      var leftResponse = pool.submit(() -> send("/api/auth/verify", left, null));
      var rightResponse = pool.submit(() -> send("/api/auth/verify", right, null));
      var responses = java.util.List.of(leftResponse.get(), rightResponse.get());
      assertThat(responses.stream().map(HttpResponse::statusCode)).containsExactlyInAnyOrder(200, 409);
      var conflict = responses.stream().filter(r -> r.statusCode() == 409).findFirst().orElseThrow();
      assertThat(conflict.body()).isEqualTo("{\"code\":\"REGISTRATION_CONFLICT\"}");
    }
    assertThat(db.queryForObject("SELECT count(*) FROM users WHERE username=?", Integer.class, username)).isOne();
  }

  @Test
  void sr15AmbiguousAuthorizationIsRejectedRegardlessOfHeaderOrder() throws Exception {
    var access = "Bearer " + createUser().accessToken();
    for (var first : java.util.List.of(access, "Bearer invalid")) {
      var req = request("/api/user").header("Authorization", first)
          .header("Authorization", first.equals(access) ? "Bearer invalid" : access).build();
      var response = client.send(req, HttpResponse.BodyHandlers.ofString());
      assertThat(response.statusCode()).isEqualTo(401);
      assertThat(response.body()).isEqualTo("{\"code\":\"UNAUTHORIZED\"}");
    }
  }

  @Test
  void sr11AndSr23PrivateApisRequireBearer() throws Exception {
    assertThat(send("/api/graphql", "{\"query\":\"{ viewer { id } }\"}", null).statusCode()).isEqualTo(401);
    var error = send("/api/user", null, "garbage");
    assertThat(error.statusCode()).isEqualTo(401);
    assertThat(error.body()).contains("UNAUTHORIZED").doesNotContain("garbage", "trace");
    assertThat(send("/internal/mail/otp/" + UUID.randomUUID(), "{}", null).statusCode()).isEqualTo(401);
  }

  @Test
  void sr23ProfileAndPreferenceHaveEquivalentRestAndGraphqlRepresentations() throws Exception {
    String token = createUser().accessToken();
    UUID userId = jwt.parseAccessToken(token).userId();
    assertThat(profiles.notificationAddress(userId)).contains(email);
    assertThat(send("/api/user", null, token).body()).contains(username).doesNotContain("email", "password");
    String query = "{\"query\":\"mutation { updateNotificationPreferences(enabled:false) { id notificationsEnabled } }\"}";
    assertThat(send("/api/graphql", query, token).body()).contains("\"notificationsEnabled\":false");
    assertThat(profiles.notificationAddress(userId)).isEmpty();
    assertThat(send("/api/user", null, token).body()).contains("\"notificationsEnabled\":false");
    var req = request("/api/user/notifications").header("Authorization", "Bearer " + token)
        .header("Content-Type","application/json")
        .PUT(HttpRequest.BodyPublishers.ofString("{\"notificationsEnabled\":true}")).build();
    assertThat(client.send(req, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
    assertThat(profiles.notificationAddress(userId)).contains(email);
    var viewer = send("/api/graphql", "{\"query\":\"{viewer { username notificationsEnabled }}\"}", token);
    assertThat(viewer.body()).contains(username, "\"notificationsEnabled\":true");
    String aliases = IntStream.range(0, 12).mapToObj(i -> "a" + i + ":viewer{id}").collect(Collectors.joining(" "));
    assertThat(send("/api/graphql", "{\"query\":\"{" + aliases + "}\"}", token).body())
        .contains("errors").doesNotContain("\"a1\"");
  }

  @Test
  void swaggerContainsOnlyPublicContracts() throws Exception {
    var spec = send("/v3/api-docs", null, null);
    assertThat(spec.statusCode()).isEqualTo(200);
    assertThat(spec.body()).contains("/api/auth/verify","/api/user","bearerAuth","Challenge", "ApiError")
        .doesNotContain("/internal/");
    var document = mapper.readTree(spec.body());
    var report = Path.of("build/reports/openapi.json");
    Files.createDirectories(report.getParent());
    Files.writeString(report, document.toPrettyString());
    JsonNode paths = document.get("paths");
    assertThat(paths.get("/api/auth/register").get("post").get("responses").has("202")).isTrue();
    assertThat(paths.get("/api/user").get("get").get("security").toString()).contains("bearerAuth");
    requestMappingHandlerMapping.getHandlerMethods().forEach((mapping, _) -> {
      for (String path : mapping.getPatternValues()) {
        if (!path.startsWith("/api/")) continue;
        for (var method : mapping.getMethodsCondition().getMethods()) {
          var operation = paths.path(path).path(method.name().toLowerCase(java.util.Locale.ROOT));
          var responses = operation.path("responses");
          assertThat(responses.propertyNames()).as("%s %s", method, path)
              .anyMatch(status -> status.startsWith("2"));
          if (method != org.springframework.web.bind.annotation.RequestMethod.DELETE) {
            var success = responses.propertyNames().stream().filter(key -> key.startsWith("2")).findFirst().orElseThrow();
            if (!"204".equals(success)) {
              assertThat(responses.get(success).has("content")).as("%s %s", method, path).isTrue();
            }
          }
          if (path.startsWith("/api/teams/")) {
            assertThat(responses.propertyNames()).as("%s %s", method, path).contains("401", "404");
          }
        }
      }
    });
    assertThat(send("/swagger-ui/index.html", null, null).statusCode()).isEqualTo(200);
  }

  private UUID register(String login) throws Exception {
    return challenge(send("/api/auth/register", """
        {"username":"%s","email":"%s","displayName":"Member","password":"testing-password"}
        """.formatted(login, email), null));
  }

  private UUID challenge(HttpResponse<String> response) {
    assertThat(response.statusCode()).isEqualTo(202);
    assertThat(response.body()).contains("challengeId", "expiresAt").doesNotContain("Token");
    return UUID.fromString(mapper.readTree(response.body()).get("challengeId").asString());
  }

  private String code(UUID id) {
    String code = mail.resolve(id).orElseThrow().code();
    assertThat(code).matches("[0-9]{6}");
    return code;
  }

  private TokenPair createUser() throws Exception {
    UUID id = register(username);
    return verify(id, code(id));
  }

  private TokenPair verify(UUID id, String code) throws Exception {
    var response = send("/api/auth/verify", verification(id, code), null);
    assertThat(response.statusCode()).isEqualTo(200);
    return mapper.readValue(response.body(), TokenPair.class);
  }

  private HttpResponse<String> login(String name, String password) throws Exception {
    return send("/api/auth/login", "{\"username\":\"" + name + "\",\"password\":\"" + password + "\"}", null);
  }

  private static String challengeBody(UUID id) {
    return "{\"challengeId\":\"" + id + "\"}";
  }

  private static String verification(UUID id, String code) {
    return "{\"challengeId\":\"" + id + "\",\"code\":\"" + code + "\"}";
  }

  private static String refresh(TokenPair pair) {
    return "{\"refreshToken\":\"" + pair.refreshToken() + "\"}";
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(15));
  }

  private HttpResponse<String> send(String path, String json, String token) throws Exception {
    var request = request(path);
    if (json != null) request.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(json));
    if (token != null) request.header("Authorization", "Bearer " + token);
    return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }
}
