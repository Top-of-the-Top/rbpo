package vedu.auth.application.ports;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import vedu.auth.domain.OneTimeCode;

public interface OneTimeCodeRepository {
  boolean replace(UUID previous, UUID id, OneTimeCode attempt, Duration ttl, int remaining);
  Optional<OneTimeCode> get(UUID id);
  boolean attempt(UUID id, boolean matches);
  void cancel(UUID id);
}
