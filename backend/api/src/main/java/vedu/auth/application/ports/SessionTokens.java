package vedu.auth.application.ports;

import java.time.Duration;
import java.util.UUID;

import vedu.auth.application.dto.AccessClaims;
import vedu.auth.application.dto.RefreshTokenClaims;

public interface SessionTokens {
  String generateAccessToken(UUID userId, String sessionId);
  String generateRefreshToken(UUID userId, String sessionId);
  AccessClaims parseAccessToken(String token);
  RefreshTokenClaims parseRefreshToken(String token);
  Duration getRefreshTokenTtl();
}
