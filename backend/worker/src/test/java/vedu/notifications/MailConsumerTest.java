package vedu.notifications;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.rabbitmq.client.Channel;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vedu.shared.broker.api.*;

class MailConsumerTest {
  private final LetterSource source = mock(LetterSource.class);
  private final MailDelivery smtp = mock(MailDelivery.class);
  private final Channel channel = mock(Channel.class);
  private final UUID id = UUID.randomUUID();
  private final MailConsumer consumer = new MailConsumer(source, smtp);
  private final SendAssignmentMessage task = new SendAssignmentMessage(id, Instant.now());
  private final DeliveryLetter letter = new DeliveryLetter("person@example.org", "Hello", "Test");

  @Test
  void acknowledgesOnlyAfterSmtpAccepted() throws Exception {
    when(source.load("assignment", id)).thenReturn(Optional.of(letter));
    consumer.assignment(task, channel, 42);
    var order = inOrder(smtp, channel);
    order.verify(smtp).send(letter);
    order.verify(channel).basicAck(42, false);
  }

  @Test
  void sr18SkipsRevokedRecipient() throws Exception {
    when(source.load("assignment", id)).thenReturn(Optional.empty());
    consumer.assignment(task, channel, 43);
    verifyNoInteractions(smtp);
    verify(channel).basicAck(43, false);
  }

  @Test
  void sr13ExpiredOtpIsNotResolved() throws Exception {
    consumer.otp(new SendOtpMessage(id, Instant.now().minusSeconds(1)), channel, 44);
    verifyNoInteractions(source, smtp);
    verify(channel).basicAck(44, false);
  }

  @Test
  void rejectsFailedCodeWithoutRetryAndRetriesTemporaryEmailFailure() throws Exception {
    when(source.load(any(), any())).thenReturn(Optional.of(letter));
    doThrow(new IllegalStateException()).when(smtp).send(letter);
    consumer.otp(new SendOtpMessage(id, Instant.now().plusSeconds(120)), channel, 45);
    consumer.assignment(task, channel, 46);
    verify(channel).basicReject(45, false);
    verify(channel).basicReject(46, true);
    verifyNoMoreInteractions(channel);
  }

  @Test
  void permanentFailureDeadLettersImmediately() throws Exception {
    when(source.load(any(), any())).thenReturn(Optional.of(letter));
    doThrow(new InvalidRecipient()).when(smtp).send(letter);
    consumer.assignment(task, channel, 47);
    verify(channel).basicReject(47, false);
  }

  @Test
  void sr13DoesNotSendCodeThatExpiredDuringMailboxLookup() throws Exception {
    var start = Instant.now();
    var end = start.plusSeconds(5);
    var event = new SendOtpMessage(id, start, end);
    when(source.load("otp", id)).thenReturn(Optional.of(letter));
    try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
      clock.when(Instant::now).thenReturn(start, end);
      consumer.otp(event, channel, 48);
    }
    verify(source).load("otp", id);
    verifyNoInteractions(smtp);
    verify(channel).basicAck(48, false);
  }

  @Test
  void sr13FreshOtpIsAcknowledgedOnlyAfterSmtpAcceptsTheLetter() throws Exception {
    when(source.load("otp", id)).thenReturn(Optional.of(letter));
    consumer.otp(new SendOtpMessage(id, Instant.now().plusSeconds(90)), channel, 49);
    var order = inOrder(source, smtp, channel);
    order.verify(source).load("otp", id);
    order.verify(smtp).send(letter);
    order.verify(channel).basicAck(49, false);
  }

  @Test
  void sr13LegacyOtpIsConsumedWithoutSendingOrDeadLettering() throws Exception {
    var legacy = SendEmailMessage.of("person@example.org", "otp", Map.of());
    consumer.assignment(legacy, channel, 50);
    verifyNoInteractions(source, smtp);
    verify(channel).basicAck(50, false);
  }

  @Test
  void sr13LegacyNotificationIsQuarantinedInsteadOfSilentlyDiscarded() throws Exception {
    var legacy = SendEmailMessage.of("person@example.org", "notification", Map.of());
    consumer.assignment(legacy, channel, 51);
    verifyNoInteractions(source, smtp);
    verify(channel).basicReject(51, false);
    verifyNoMoreInteractions(channel);
  }
}
