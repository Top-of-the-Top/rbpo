package vedu.auth.application.ports;

import java.time.Instant;
import java.util.UUID;

public interface OtpSender {
  void publish(UUID challengeId, Instant expiresAt);
}
