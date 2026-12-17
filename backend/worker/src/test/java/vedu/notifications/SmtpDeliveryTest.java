package vedu.notifications;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import jakarta.mail.Address;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.InternetAddress;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import vedu.shared.broker.api.DeliveryLetter;

class SmtpDeliveryTest {
  private final JavaMailSender mail = mock(JavaMailSender.class);
  private final SmtpDelivery sender = new SmtpDelivery(mail, "no-reply@example.org");
  private final DeliveryLetter letter = new DeliveryLetter("person@example.org", "Задача", "Проверьте доску");

  @Test
  void sendsOnePlainTextMessageToTheResolvedRecipient() {
    sender.send(letter);
    var captured = ArgumentCaptor.forClass(SimpleMailMessage.class);
    verify(mail).send(captured.capture());
    var message = captured.getValue();
    assertEquals("no-reply@example.org", message.getFrom());
    assertArrayEquals(new String[]{letter.recipient()}, message.getTo());
    assertEquals(letter.subject(), message.getSubject());
    assertEquals(letter.body(), message.getText());
    assertNull(message.getCc());
    assertNull(message.getBcc());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "invalid", "a@example.org,b@example.org", "Name <a@example.org>",
      "Group:a@example.org;", "a@example.org\r\nBcc: other@example.org"})
  void sr13RejectsInvalidAddressesAndHeaderInjectionBeforeSmtp(String address) {
    var invalid = new DeliveryLetter(address, letter.subject(), letter.body());
    assertThrows(InvalidRecipient.class, () -> sender.send(invalid));
    verifyNoInteractions(mail);
  }

  @Test
  void invalidRecipientIsPermanentButUnsentAddressesMayBeRetried() throws Exception {
    var addresses = new Address[]{new InternetAddress(letter.recipient())};
    var invalid = new SendFailedException("rejected", null, null, null, addresses);
    var unsent = new SendFailedException("unavailable", null, null, addresses, null);
    var transientError = new MailSendException(Map.of("message", unsent));
    doThrow(new MailSendException(Map.of("message", invalid)), transientError)
        .when(mail).send(any(SimpleMailMessage.class));
    assertThrows(InvalidRecipient.class, () -> sender.send(letter));
    assertSame(transientError, assertThrows(MailSendException.class, () -> sender.send(letter)));
  }
}
