package vedu.auth.infrastructure;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Component;

import vedu.auth.application.ports.OtpSender;
import vedu.shared.broker.api.BrokerClient;
import vedu.shared.broker.api.SendOtpMessage;

@Component
class RabbitOtpSender implements OtpSender {
  private final BrokerClient broker;

  RabbitOtpSender(BrokerClient broker) {
    this.broker = broker;
  }

  public void publish(UUID id, Instant expiresAt) {
    broker.publish(new SendOtpMessage(id, expiresAt));
  }
}
