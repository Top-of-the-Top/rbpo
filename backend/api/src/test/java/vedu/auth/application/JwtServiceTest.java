package vedu.auth.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import vedu.auth.application.dto.RefreshTokenClaims;
import vedu.auth.application.dto.UserDetails;
import vedu.auth.application.services.JwtService;
import vedu.auth.domain.errors.InvalidRefreshTokenException;

class JwtServiceTest {
  private static final UserDetails USER = new UserDetails(UUID.randomUUID(), "bob");

  static JwtService jwtService(byte secretSeed, long refreshExpirationMillis) {
    byte[] secret = new byte[32];
    Arrays.fill(secret, secretSeed);

    return new JwtService(Base64.getEncoder().encodeToString(secret), 900_000L, refreshExpirationMillis);
  }

  private final JwtService service = jwtService((byte) 1, 1_209_600_000L);

  @Test
  void refreshTokenIsParsedBackToUserAndTokenId() {
    String token = service.generateRefreshToken(USER, "token-1");

    RefreshTokenClaims claims = service.parseRefreshToken(token);

    assertThat(claims.userId()).isEqualTo(USER.id());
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
  void sr11ExpiredAccessIsRejected() {
    var issuer = new JwtService(Base64.getEncoder().encodeToString(new byte[32]), -1000L, 60000L);
    var token = issuer.generateAccessToken(USER, "token-1");
    assertThatThrownBy(() -> issuer.parseAccessToken(token)).isInstanceOf(InvalidRefreshTokenException.class);
  }

  @Test
  void sr13SecretDtosNeverExposeSecretsInLogFormatting() {
    var pair = new vedu.auth.application.dto.TokenPair("sensitive-access", "sensitive-refresh");
    var login = new vedu.auth.application.dto.LoginRequest("mira", "sensitive-password");
    assertThat(pair.toString()).doesNotContain("sensitive");
    assertThat(login.toString()).doesNotContain("sensitive");
  }

  @Test
  void garbageIsRejected() {
    assertThatThrownBy(() -> service.parseRefreshToken("not-a-jwt"))
        .isInstanceOf(InvalidRefreshTokenException.class);
  }
}
