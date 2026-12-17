package vedu.shared.broker.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import vedu.shared.broker.api.BrokerPublishException;
import vedu.shared.broker.api.SendAssignmentMessage;

class MailTopologyTest {
  @Test
  void retryIsBoundedAndDeadLettersDoNotReenterEmailQueue() {
    var queue = new BrokerConfig().emailQueue();
    assertThat(queue.getArguments())
        .containsEntry("x-queue-type", "quorum")
        .containsEntry("x-delivery-limit", 3)
        .containsEntry("x-delayed-retry-type", "failed")
        .containsEntry("x-dead-letter-routing-key", "vedu.email.dlq");
  }

  @Test
  void failsIfBrokerNacksOrReturnsAnUnroutableMessage() {
    var template = mock(RabbitTemplate.class);
    var client = new RabbitMqClient(template);
    var message = new SendAssignmentMessage(UUID.randomUUID(), Instant.now());
    for (boolean returned : new boolean[]{true, false}) {
      doAnswer(call -> {
        CorrelationData data = call.getArgument(4);
        if (returned) data.setReturned(mock(ReturnedMessage.class));
        data.getFuture().complete(new CorrelationData.Confirm(returned, null));
        return null;
      }).when(template).convertAndSend(anyString(), anyString(), any(Object.class),
                                       any(MessagePostProcessor.class), any(CorrelationData.class));
      assertThatThrownBy(() -> client.publish(message)).isInstanceOf(BrokerPublishException.class);
    }
  }
}
