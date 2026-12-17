package vedu.shared.broker.api;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SendOtpMessage(UUID messageId, Instant occurredAt, Instant expiresAt)
    implements BrokerMessage {
  public SendOtpMessage {
    Objects.requireNonNull(messageId);
    Objects.requireNonNull(occurredAt);
    Objects.requireNonNull(expiresAt);
  }

  public SendOtpMessage(UUID challengeId, Instant expiresAt) {
    this(challengeId, Instant.now(), expiresAt);
  }

  public String routingKey() {
    return "otp.send";
  }
}
