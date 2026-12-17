package vedu.shared.broker.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessageProperties;
import vedu.shared.broker.api.SendAssignmentMessage;
import vedu.shared.broker.api.SendOtpMessage;

class MailContractTest {
  @Test
  void sr13NeverQueuesCodeAddressOrMailBody() {
    var config = new BrokerConfig();
    var converter = config.messageConverter();
    var challenge = UUID.randomUUID();
    var otp = new SendOtpMessage(challenge, Instant.now().plusSeconds(120));
    var mail = new SendAssignmentMessage(UUID.randomUUID(), Instant.now());
    for (var event : new vedu.shared.broker.api.BrokerMessage[]{otp, mail}) {
      var message = converter.toMessage(event, new MessageProperties());
      assertThat(converter.fromMessage(message)).isEqualTo(event);
      assertThat(new String(message.getBody())).doesNotContain("code", "recipient", "email", "body");
    }
    assertThat(otp.messageId()).isEqualTo(challenge);
    assertThat(config.otpQueue().getArguments())
        .containsEntry("x-message-ttl", 300000)
        .doesNotContainKey("x-dead-letter-exchange");
  }
}
