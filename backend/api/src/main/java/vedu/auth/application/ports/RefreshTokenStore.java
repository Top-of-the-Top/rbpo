package vedu.auth.application.ports;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenStore {
  record Session(UUID userId, long credentialVersion) {}

  void save(String tokenId, Session session, Duration ttl);
  Optional<Session> find(String tokenId);
  Map<String, Session> findAll(List<String> sessionIds);
  Optional<Session> consume(String tokenId);
}
