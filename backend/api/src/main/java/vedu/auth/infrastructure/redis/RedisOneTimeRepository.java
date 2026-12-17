package vedu.auth.infrastructure.redis;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.ObjectMapper;

import vedu.auth.application.ports.OneTimeCodeRepository;
import vedu.auth.domain.OneTimeCode;

@Repository
public class RedisOneTimeRepository implements OneTimeCodeRepository {
  private static final DefaultRedisScript<Long> REPLACE = new DefaultRedisScript<>("""
      if #KEYS == 2 and redis.call('DEL', KEYS[2]) == 0 then return 0 end
      redis.call('HSET', KEYS[1], 'data', ARGV[1], 'remaining', ARGV[2])
      return redis.call('PEXPIRE', KEYS[1], ARGV[3])
      """, Long.class);
  private static final DefaultRedisScript<Long> ATTEMPT = new DefaultRedisScript<>("""
      if redis.call('EXISTS', KEYS[1]) == 0 then return 0 end
      if ARGV[1] == 'ok' then return redis.call('DEL', KEYS[1]) end
      if redis.call('HINCRBY', KEYS[1], 'remaining', -1) <= 0 then redis.call('DEL', KEYS[1]) end
      return 0
      """, Long.class);
  private static final String PREFIX = "challenge:";
  private final StringRedisTemplate redis;
  private final ObjectMapper json;

  public RedisOneTimeRepository(StringRedisTemplate redis, ObjectMapper json) {
    this.redis = redis;
    this.json = json;
  }

  public boolean replace(UUID previous, UUID id, OneTimeCode attempt, Duration ttl, int remaining) {
    var keys = previous == null ? List.of(PREFIX + id) : List.of(PREFIX + id, PREFIX + previous);
    return Long.valueOf(1).equals(redis.execute(REPLACE, keys, json.writeValueAsString(attempt),
        Integer.toString(remaining), Long.toString(ttl.toMillis())));
  }

  public Optional<OneTimeCode> get(UUID id) {
    String data = redis.<String,String>opsForHash().get(PREFIX + id, "data");
    return Optional.ofNullable(data).map(value -> json.readValue(value, OneTimeCode.class));
  }

  public boolean attempt(UUID id, boolean matches) {
    return Long.valueOf(1).equals(redis.execute(ATTEMPT, List.of(PREFIX + id), matches ? "ok" : "fail"));
  }

  public void cancel(UUID id) {
    redis.delete(PREFIX + id);
  }
}
