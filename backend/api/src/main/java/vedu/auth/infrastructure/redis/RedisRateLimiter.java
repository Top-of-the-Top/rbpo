package vedu.auth.infrastructure.redis;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import vedu.auth.application.ports.RateLimiter;
import vedu.auth.application.errors.RateLimitedException;

@Component
class RedisRateLimiter implements RateLimiter {
  private static final DefaultRedisScript<Long> COUNT = new DefaultRedisScript<>("""
      local count = redis.call('INCR', KEYS[1])
      if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end
      return count
      """, Long.class);

  private final StringRedisTemplate redis;
  private final String prefix;

  RedisRateLimiter(StringRedisTemplate redis, @Value("${security.rate-prefix:rate}") String prefix) {
    this.prefix = prefix;
    this.redis = redis;
  }

  public void acquire(String scope, String key, int limit, Duration window) {
    Long count = redis.execute(COUNT, List.of(key(scope, key)), Long.toString(window.toMillis()));
    if (count == null || count > limit) throw new RateLimitedException();
  }

  public void clear(String scope, String key) {
    redis.delete(key(scope, key));
  }

  private String key(String scope, String key) {
    return prefix + ":" + scope + ":" + UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
  }
}
