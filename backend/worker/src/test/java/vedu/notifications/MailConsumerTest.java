package vedu.notifications;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.rabbitmq.client.Channel;
import java.time.Instant;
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
}
