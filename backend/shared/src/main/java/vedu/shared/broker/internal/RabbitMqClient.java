package vedu.shared.broker.internal;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import vedu.shared.broker.api.BrokerClient;
import vedu.shared.broker.api.BrokerMessage;
import vedu.shared.broker.api.BrokerPublishException;
import vedu.shared.broker.api.SendOtpMessage;

@Service
class RabbitMqClient implements BrokerClient {
  private final RabbitTemplate broker;

  RabbitMqClient(RabbitTemplate rabbitTemplate) {
    this.broker = rabbitTemplate;
  }

  @Override
  public void publish(BrokerMessage message) {
    Objects.requireNonNull(message, "message");
    var confirmation = new CorrelationData();
    try {
      broker.convertAndSend(
          BrokerTopology.EXCHANGE, message.routingKey(), message, amqpMessage -> {
            var properties = amqpMessage.getMessageProperties();
            properties.setMessageId(message.messageId().toString());
            properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            if (message instanceof SendOtpMessage otp) {
              var ttl = Duration.between(Instant.now(), otp.expiresAt()).toMillis();
              if (ttl <= 0) throw new BrokerPublishException("expired challenge", null);
              properties.setExpiration(Long.toString(ttl));
            }
            return amqpMessage;
          }, confirmation);
      var result = confirmation.getFuture().get(5, TimeUnit.SECONDS);
      if (!result.ack() || confirmation.getReturned() != null) {
        throw new BrokerPublishException("message not accepted", null);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new BrokerPublishException("publish interrupted", e);
    } catch (AmqpException | ExecutionException | TimeoutException e) {
      throw new BrokerPublishException("failed to publish " + message.routingKey(), e);
    }
  }
}
