package vedu.auth.infrastructure.redis;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import vedu.auth.application.ports.RefreshTokenStore;

@Component
public class RedisRefreshTokenStore implements RefreshTokenStore {
  private static final String PREFIX = "session:";

  private final StringRedisTemplate redis;

  public RedisRefreshTokenStore(StringRedisTemplate redis) {
    this.redis = redis;
  }

  public void save(String tokenId, Session session, Duration ttl) {
    redis.opsForValue().set(PREFIX + tokenId, session.userId() + ":" + session.credentialVersion(), ttl);
  }

  public Optional<Session> find(String tokenId) {
    return parse(redis.opsForValue().get(PREFIX + tokenId));
  }

  public Map<String, Session> findAll(List<String> sessionIds) {
    if (sessionIds.isEmpty()) return Map.of();
    var values = redis.opsForValue().multiGet(sessionIds.stream().map(id -> PREFIX + id).toList());
    var result = new HashMap<String, Session>();
    if (values == null) return result;
    for (int i = 0; i < sessionIds.size(); i++) {
      var id = sessionIds.get(i);
      parse(values.get(i)).ifPresent(session -> result.put(id, session));
    }
    return result;
  }

  public Optional<Session> consume(String tokenId) {
    return parse(redis.opsForValue().getAndDelete(PREFIX + tokenId));
  }

  private static Optional<Session> parse(String value) {
    if (value == null) return Optional.empty();
    String[] fields = value.split(":");
    return Optional.of(new Session(UUID.fromString(fields[0]), Long.parseLong(fields[1])));
  }
}
