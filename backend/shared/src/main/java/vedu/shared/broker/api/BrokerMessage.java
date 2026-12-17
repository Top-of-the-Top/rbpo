package vedu.shared.broker.api;

import java.time.Instant;
import java.util.UUID;

public sealed interface BrokerMessage permits SendOtpMessage, SendAssignmentMessage {
  UUID messageId();

  Instant occurredAt();

  String routingKey();
}
