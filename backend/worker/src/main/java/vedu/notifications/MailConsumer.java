package vedu.notifications;

import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import vedu.shared.broker.api.SendAssignmentMessage;
import vedu.shared.broker.api.SendOtpMessage;

@Component
class MailConsumer {
  private final LetterSource source;
  private final MailDelivery delivery;

  MailConsumer(LetterSource source, MailDelivery delivery) {
    this.source = source;
    this.delivery = delivery;
  }

  @RabbitListener(queues = "vedu.otp", ackMode = "MANUAL")
  void otp(SendOtpMessage event, Channel channel,
           @Header(AmqpHeaders.DELIVERY_TAG) long tag) throws IOException {
    if (!event.expiresAt().isAfter(Instant.now())) {
      channel.basicAck(tag, false);
      return;
    }
    send("otp", event.messageId(), channel, tag, false);
  }

  @RabbitListener(queues = "vedu.email", ackMode = "MANUAL")
  void assignment(SendAssignmentMessage event, Channel channel,
                  @Header(AmqpHeaders.DELIVERY_TAG) long tag) throws IOException {
    send("assignment", event.messageId(), channel, tag, true);
  }

  private void send(String kind, UUID id, Channel channel, long tag, boolean retry) throws IOException {
    try {
      source.load(kind, id).ifPresent(delivery::send);
    } catch (RuntimeException failure) {
      // RabbitMQ 4.3 counts basic.reject, not basic.nack, towards the delivery limit.
      channel.basicReject(tag, retry && !(failure instanceof InvalidRecipient));
      return;
    }
    channel.basicAck(tag, false);
  }
}
