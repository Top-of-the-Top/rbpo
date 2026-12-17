package vedu.shared.broker.api;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record SendAssignmentMessage(UUID messageId, Instant occurredAt) implements BrokerMessage, EmailJob {
  public SendAssignmentMessage {
    Objects.requireNonNull(messageId);
    Objects.requireNonNull(occurredAt);
  }

  public String routingKey() {
    return "email.send";
  }
}
