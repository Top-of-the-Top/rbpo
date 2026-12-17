package vedu.tasks.infrastructure.notifications;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vedu.auth.application.ports.OtpDelivery;
import vedu.shared.broker.api.*;
import vedu.user.application.UserService;

class MailboxTest {
  private final OtpDelivery otp = mock(OtpDelivery.class);
  private final AssignmentRows rows = mock(AssignmentRows.class);
  private final UserService users = mock(UserService.class);
  private final MailboxController mailbox = new MailboxController(otp, rows, users);
  private final UUID id = UUID.randomUUID();

  @Test
  void sr12DuplicateRegistrationCannotSendAnOtpOrBeCached() {
    when(otp.resolve(id)).thenReturn(Optional.of(new OtpDelivery.Letter("person@example.org", null)));
    var response = mailbox.code(id);
    assertEquals("no-store", response.getHeaders().getCacheControl());
    assertTrue(response.getBody().body().contains("Код не требуется"));
    when(otp.resolve(id)).thenReturn(Optional.of(new OtpDelivery.Letter("person@example.org", "example")));
    assertTrue(mailbox.code(id).getBody().body().contains("example"));
  }

  @Test
  void sr18RechecksRecipientBeforeReturningTaskTitle() {
    assertEquals(204, mailbox.assignment(id).getStatusCode().value());
    verifyNoInteractions(users);
    var recipient = UUID.randomUUID();
    when(rows.recipient(id)).thenReturn(Optional.of(new AssignmentRows.Recipient(recipient, "Example task")));
    assertEquals(204, mailbox.assignment(id).getStatusCode().value());
    when(users.notificationAddress(recipient)).thenReturn(Optional.of("person@example.org"));
    var mail = mailbox.assignment(id);
    assertEquals("no-store", mail.getHeaders().getCacheControl());
    assertTrue(mail.getBody().body().contains("Example task"));
    assertEquals("person@example.org", mail.getBody().recipient());
  }

  @Test
  void publisherStopsAtFirstFailureAndOnlyConfirmsAcceptedEvents() {
    var broker = mock(BrokerClient.class);
    var publisher = new AssignmentPublisher(rows, broker);
    var first = new SendAssignmentMessage(id, Instant.now());
    var second = new SendAssignmentMessage(UUID.randomUUID(), Instant.now());
    when(rows.claim()).thenReturn(Optional.of(first)).thenReturn(Optional.of(second)).thenReturn(Optional.empty());
    doThrow(new BrokerPublishException("unavailable", null)).when(broker).publish(second);
    publisher.publish();
    var order = inOrder(rows, broker);
    order.verify(rows).claim();
    order.verify(broker).publish(first);
    order.verify(rows).published(first.messageId());
    order.verify(rows).claim();
    order.verify(broker).publish(second);
    verifyNoMoreInteractions(rows, broker);
  }

  @Test
  void publisherLimitsWorkPerTickAndKeepsStableEventIds() {
    var broker = mock(BrokerClient.class);
    var publisher = new AssignmentPublisher(rows, broker);
    var event = new SendAssignmentMessage(id, Instant.now());
    when(rows.claim()).thenReturn(Optional.of(event));
    publisher.publish();
    verify(rows, times(50)).claim();
    verify(broker, times(50)).publish(event);
    verify(rows, times(50)).published(id);
  }
}
