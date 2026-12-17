package vedu.shared.broker.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import vedu.shared.broker.api.BrokerPublishException;
import vedu.shared.broker.api.SendAssignmentMessage;

class RabbitMqClientTest {

  private final RabbitTemplate template = mock(RabbitTemplate.class);
  private final RabbitMqClient client = new RabbitMqClient(template);

  @Test
  void publishesToTopicExchangeWithMessageRoutingKey() {
    var message = new SendAssignmentMessage(UUID.randomUUID(), Instant.now());

    doAnswer(call -> {
      CorrelationData data = call.getArgument(4);
      data.getFuture().complete(new CorrelationData.Confirm(true, null));
      return null;
    }).when(template).convertAndSend(any(String.class), any(String.class), any(Object.class),
                                     any(MessagePostProcessor.class), any(CorrelationData.class));

    client.publish(message);

    verify(template).convertAndSend(
        eq(BrokerTopology.EXCHANGE), eq("email.send"), eq(message), any(MessagePostProcessor.class), any(CorrelationData.class));
  }

  @Test
  void wrapsBrokerFailureIntoPublishException() {
    var message = new SendAssignmentMessage(UUID.randomUUID(), Instant.now());
    doThrow(new AmqpConnectException(new RuntimeException("down")))
        .when(template)
        .convertAndSend(any(String.class), any(String.class), any(Object.class), any(MessagePostProcessor.class), any(CorrelationData.class));

    assertThatThrownBy(() -> client.publish(message))
        .isInstanceOf(BrokerPublishException.class)
        .hasCauseInstanceOf(AmqpConnectException.class);
  }

  @Test
  void rejectsNullMessage() {
    assertThatThrownBy(() -> client.publish(null)).isInstanceOf(NullPointerException.class);
  }
}
