package vedu.auth.application.ports;

import java.time.Duration;

public interface RateLimiter {
  void acquire(String scope, String key, int limit, Duration window);
  void clear(String scope, String key);
}
