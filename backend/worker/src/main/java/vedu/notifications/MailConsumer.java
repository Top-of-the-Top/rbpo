package vedu.notifications;

import com.rabbitmq.client.Channel;
import java.io.IOException;
import java.time.Instant;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import vedu.shared.broker.api.BrokerMessage;
import vedu.shared.broker.api.EmailJob;
import vedu.shared.broker.api.SendAssignmentMessage;
import vedu.shared.broker.api.SendEmailMessage;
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
    send(event, channel, tag);
  }

  @RabbitListener(queues = "vedu.email", ackMode = "MANUAL")
  void assignment(EmailJob message, Channel channel,
                  @Header(AmqpHeaders.DELIVERY_TAG) long tag) throws IOException {
    switch (message) {
      case SendAssignmentMessage event -> send(event, channel, tag);
      case SendEmailMessage legacy when "otp".equalsIgnoreCase(legacy.template().strip()) ->
          channel.basicAck(tag, false);
      case SendEmailMessage legacy -> channel.basicReject(tag, false);
    }
  }

  private void send(BrokerMessage event, Channel channel, long tag) throws IOException {
    try {
      switch (event) {
        case SendAssignmentMessage assignment ->
            source.load("assignment", assignment.messageId()).ifPresent(delivery::send);
        case SendOtpMessage otp -> {
          if (otp.expiresAt().isAfter(Instant.now())) {
            source.load("otp", otp.messageId())
                .filter(_ -> otp.expiresAt().isAfter(Instant.now()))
                .ifPresent(delivery::send);
          }
        }
      }
    } catch (RuntimeException failure) {
      // RabbitMQ 4.3 counts basic.reject, not basic.nack, towards the delivery limit.
      channel.basicReject(tag, event instanceof SendAssignmentMessage && !(failure instanceof InvalidRecipient));
      return;
    }
    channel.basicAck(tag, false);
  }
}
