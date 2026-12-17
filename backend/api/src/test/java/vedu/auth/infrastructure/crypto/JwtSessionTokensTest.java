package vedu.auth.infrastructure.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import vedu.auth.application.dto.RefreshTokenClaims;
import vedu.auth.domain.errors.InvalidRefreshTokenException;

class JwtSessionTokensTest {
  private static final UUID USER = UUID.randomUUID();

  private static JwtSessionTokens jwtService(byte secretSeed, long refreshExpirationMillis) {
    byte[] secret = new byte[32];
    Arrays.fill(secret, secretSeed);

    return new JwtSessionTokens(Base64.getEncoder().encodeToString(secret), 900_000L, refreshExpirationMillis);
  }

  private final JwtSessionTokens service = jwtService((byte) 1, 1_209_600_000L);

  @Test
  void refreshTokenIsParsedBackToUserAndTokenId() {
    String token = service.generateRefreshToken(USER, "token-1");

    RefreshTokenClaims claims = service.parseRefreshToken(token);

    assertThat(claims.userId()).isEqualTo(USER);
    assertThat(claims.tokenId()).isEqualTo("token-1");
  }

  @Test
  void refreshTtlComesFromConfig() {
    assertThat(service.getRefreshTokenTtl()).isEqualTo(Duration.ofDays(14));
  }

  @Test
  void accessTokenIsNotAcceptedAsRefreshToken() {
    String accessToken = service.generateAccessToken(USER, "token-1");

    assertThatThrownBy(() -> service.parseRefreshToken(accessToken))
        .isInstanceOf(InvalidRefreshTokenException.class);
  }

  @Test
  void tokenSignedWithAnotherSecretIsRejected() {
    String foreignToken = jwtService((byte) 2, 1_209_600_000L).generateRefreshToken(USER, "token-1");

    assertThatThrownBy(() -> service.parseRefreshToken(foreignToken))
        .isInstanceOf(InvalidRefreshTokenException.class);
  }

  @Test
  void expiredTokenIsRejected() {
    String expiredToken = jwtService((byte) 1, -1_000L).generateRefreshToken(USER, "token-1");

    assertThatThrownBy(() -> service.parseRefreshToken(expiredToken))
        .isInstanceOf(InvalidRefreshTokenException.class);
  }

  @Test
  void sr13WeakOtpDerivationKeyIsRejected() {
    assertThatThrownBy(() -> new HmacCodes(Base64.getEncoder().encodeToString(new byte[16])))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"sub", "jti", "exp", "type"})
  void sr11ValidSignatureWithoutRequiredClaimDoesNotOpenASession(String missing) {
    byte[] secret = new byte[32];
    Arrays.fill(secret, (byte) 1);
    String partial = Jwts.builder().subject(USER.toString()).id("session-1")
        .expiration(Date.from(Instant.now().plusSeconds(120))).claim("type", "access")
        .claim(missing, null).signWith(Keys.hmacShaKeyFor(secret)).compact();
    assertThatThrownBy(() -> service.parseAccessToken(partial)).isInstanceOf(InvalidRefreshTokenException.class);
  }

  @Test
  void sr11ExpiredAccessIsRejected() {
    var issuer = new JwtSessionTokens(Base64.getEncoder().encodeToString(new byte[32]), -1000L, 60000L);
    var token = issuer.generateAccessToken(USER, "token-1");
    assertThatThrownBy(() -> issuer.parseAccessToken(token)).isInstanceOf(InvalidRefreshTokenException.class);
  }

  @Test
  void sr13SecretDtosNeverExposeSecretsInLogFormatting() {
    var pair = new vedu.auth.application.dto.TokenPair("sensitive-access", "sensitive-refresh");
    var login = new vedu.auth.infrastructure.http.requests.LoginRequest("mira", "sensitive-password");
    assertThat(pair.toString()).doesNotContain("sensitive");
    assertThat(login.toString()).doesNotContain("sensitive");
  }

  @Test
  void garbageIsRejected() {
    assertThatThrownBy(() -> service.parseRefreshToken("not-a-jwt"))
        .isInstanceOf(InvalidRefreshTokenException.class);
  }
}
