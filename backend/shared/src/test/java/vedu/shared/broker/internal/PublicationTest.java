package vedu.shared.broker.internal;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import vedu.shared.broker.api.*;

class PublicationTest {
  private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
  private final RabbitMqClient client = new RabbitMqClient(rabbit);
  private final UUID id = UUID.randomUUID();

  @Test
  void sr13OnlyIdentifierBasedMessagesArePublishable() {
    assertThat(BrokerMessage.class.getPermittedSubclasses())
        .containsExactlyInAnyOrder(SendAssignmentMessage.class, SendOtpMessage.class);
    assertThat(BrokerMessage.class.isAssignableFrom(SendEmailMessage.class)).isFalse();
  }

  @Test
  void sr13LegacyPayloadCanBeReadButIsNotPrintable() {
    var converter = new BrokerConfig().messageConverter();
    var message = new Message("""
        {"to":"legacy@example.org","template":"otp","params":{"code":"sample"}}
        """.getBytes());
    var headers = message.getMessageProperties();
    headers.setContentType("application/json");
    headers.setHeader("__TypeId__", "ru.veduteam.vedu.shared.broker.api.SendEmailMessage");
    var legacy = converter.fromMessage(message);
    assertThat(legacy).isInstanceOf(SendEmailMessage.class);
    assertThat(legacy.toString()).doesNotContain("legacy@example.org", "sample");
    assertThat(new DeliveryLetter("legacy@example.org", "subject", "sample").toString())
        .doesNotContain("legacy@example.org", "sample");
  }

  @Test
  void sr13PerMessageOtpTtlCannotExtendTheChallengeOrPublishAnExpiredCode() {
    var test = new SendOtpMessage(id, Instant.now().plusSeconds(120));
    confirmWithProperties();
    client.publish(test);
    assertThatThrownBy(() -> client.publish(new SendOtpMessage(id, Instant.EPOCH)))
        .isInstanceOf(BrokerPublishException.class);
  }

  @Test
  void assignmentsArePersistentAndDoNotInheritTheOtpExpiration() {
    confirmWithProperties();
    client.publish(new SendAssignmentMessage(id, Instant.now()));
  }

  private void confirmWithProperties() {
    doAnswer(call -> {
      MessagePostProcessor decorate = call.getArgument(3);
      var properties = decorate.postProcessMessage(new Message(new byte[0])).getMessageProperties();
      assertThat(properties.getMessageId()).isEqualTo(id.toString());
      assertThat(properties.getDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
      if (call.getArgument(2) instanceof SendOtpMessage) {
        assertThat(Long.parseLong(properties.getExpiration())).isBetween(1L, 120000L);
      } else {
        assertThat(properties.getExpiration()).isNull();
      }
      correlation(call).getFuture().complete(new CorrelationData.Confirm(true, null));
      return null;
    }).when(rabbit).convertAndSend(anyString(), anyString(), any(Object.class),
        any(MessagePostProcessor.class), any(CorrelationData.class));
  }

  @Test
  void interruptedWaitRestoresThreadFlagAndFailsPublication() {
    try {
      Thread.currentThread().interrupt();
      assertThatThrownBy(() -> client.publish(new SendAssignmentMessage(id, Instant.now())))
          .isInstanceOf(BrokerPublishException.class).hasCauseInstanceOf(InterruptedException.class);
      assertThat(Thread.currentThread().isInterrupted()).isTrue();
    } finally {
      Thread.interrupted();
    }
  }

  @Test
  void connectionFailureBeforeConfirmIsNotAnAcknowledgement() {
    doAnswer(call -> {
      correlation(call).getFuture().completeExceptionally(new IllegalStateException());
      return null;
    }).when(rabbit).convertAndSend(anyString(), anyString(), any(Object.class),
        any(MessagePostProcessor.class), any(CorrelationData.class));
    assertThatThrownBy(() -> client.publish(new SendAssignmentMessage(id, Instant.now())))
        .isInstanceOf(BrokerPublishException.class);
  }

  private static CorrelationData correlation(InvocationOnMock call) {
    return call.getArgument(4);
  }
}
