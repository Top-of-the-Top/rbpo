package vedu.auth.application.ports;

import java.util.Optional;
import java.util.UUID;

public interface OtpDelivery {
  Optional<Letter> resolve(UUID challengeId);

  record Letter(String email, String code) {
    @Override
    public String toString() {
      return "Letter[redacted]";
    }
  }
}
