package vedu.auth.infrastructure.crypto;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

import vedu.auth.application.dto.AccessClaims;
import vedu.auth.application.dto.RefreshTokenClaims;
import vedu.auth.application.dto.SessionDetails;
import vedu.auth.application.ports.SessionTokens;
import vedu.auth.domain.errors.InvalidRefreshTokenException;

@Component
public class JwtSessionTokens implements SessionTokens {
  private final SecretKey key;
  private final Duration accessTtl;
  private final Duration refreshTtl;

  public JwtSessionTokens(@Value("${jwt.secret}") String secretKey,
                    @Value("${jwt.access-token.expiration}") long accessTokenExpiration,
                    @Value("${jwt.refresh-token.expiration}") long refreshTokenExpiration) {
    key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secretKey));
    accessTtl = Duration.ofMillis(accessTokenExpiration);
    refreshTtl = Duration.ofMillis(refreshTokenExpiration);
  }

  public String generateAccessToken(UUID userId, String sessionId) {
    return generateToken(userId, sessionId, accessTtl, "access");
  }

  public String generateRefreshToken(UUID userId, String sessionId) {
    return generateToken(userId, sessionId, refreshTtl, "refresh");
  }

  public Duration getRefreshTokenTtl() {
    return refreshTtl;
  }

  public RefreshTokenClaims parseRefreshToken(String token) {
    var claims = parse(token, "refresh");
    return new RefreshTokenClaims(UUID.fromString(claims.getSubject()), claims.getId());
  }

  public AccessClaims parseAccessToken(String token) {
    var claims = parse(token, "access");
    var details = new SessionDetails(claims.getId(), claims.getExpiration().toInstant());
    return new AccessClaims(UUID.fromString(claims.getSubject()), details);
  }

  private Claims parse(String token, String type) {
    try {
      var claims = Jwts.parser().verifyWith(key).require("type", type).build().parseSignedClaims(token).getPayload();
      if (claims.getId() == null || claims.getSubject() == null || claims.getExpiration() == null) {
        throw new InvalidRefreshTokenException();
      }
      UUID.fromString(claims.getSubject());
      return claims;
    } catch (JwtException | IllegalArgumentException _) {
      throw new InvalidRefreshTokenException();
    }
  }

  private String generateToken(UUID userId, String sessionId, Duration ttl, String type) {
    Instant now = Instant.now();
    return Jwts.builder().subject(userId.toString()).id(sessionId).claim("type", type)
        .issuedAt(Date.from(now)).expiration(Date.from(now.plus(ttl))).signWith(key).compact();
  }
}
