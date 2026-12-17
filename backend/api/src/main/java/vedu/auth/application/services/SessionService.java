package vedu.auth.application.services;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import vedu.auth.application.dto.AccessClaims;
import vedu.auth.application.dto.RefreshTokenRequest;
import vedu.auth.application.dto.TokenPair;
import vedu.auth.application.dto.UserDetails;
import vedu.auth.application.ports.RefreshTokenStore;
import vedu.auth.application.ports.RefreshTokenStore.Session;
import vedu.auth.domain.errors.InvalidRefreshTokenException;
import vedu.user.application.UserService;
import vedu.user.application.UserService.Credentials;

@Service
public class SessionService {
  private final UserService users;
  private final JwtService tokens;
  private final RefreshTokenStore store;

  public SessionService(UserService users, JwtService tokens, RefreshTokenStore store) {
    this.users = users;
    this.tokens = tokens;
    this.store = store;
  }

  public TokenPair issue(UUID userId) {
    return issue(users.byId(userId).orElseThrow(InvalidRefreshTokenException::new));
  }

  TokenPair issue(Credentials account) {
    String sessionId = UUID.randomUUID().toString();
    var subject = new UserDetails(account.id(), account.username());
    var pair = new TokenPair(tokens.generateAccessToken(subject, sessionId), tokens.generateRefreshToken(subject, sessionId));
    store.save(sessionId, new Session(account.id(), account.version()), tokens.getRefreshTokenTtl());
    return pair;
  }

  public TokenPair refresh(RefreshTokenRequest request) {
    var claims = tokens.parseRefreshToken(request.refreshToken());
    var account = store.consume(claims.tokenId()).filter(session -> session.userId().equals(claims.userId()))
        .flatMap(session -> users.byId(claims.userId()).filter(user -> user.version() == session.credentialVersion()))
        .orElseThrow(InvalidRefreshTokenException::new);
    return issue(account);
  }

  public void logout(RefreshTokenRequest request) {
    try {
      store.consume(tokens.parseRefreshToken(request.refreshToken()).tokenId());
    } catch (InvalidRefreshTokenException _) {
      // Logout is idempotent even if the client kept an expired token.
    }
  }

  public Optional<AccessClaims> authenticate(String token) {
    try {
      var claims = tokens.parseAccessToken(token);
      return store.find(claims.details().sessionId())
          .filter(session -> session.userId().equals(claims.userId()))
          .filter(session -> users.current(session.userId(), session.credentialVersion()))
          .map(session -> claims);
    } catch (InvalidRefreshTokenException _) {
      return Optional.empty();
    }
  }
}
