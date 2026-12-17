package vedu.notifications;

import jakarta.mail.SendFailedException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import vedu.shared.broker.api.DeliveryLetter;

@Component
class SmtpDelivery implements MailDelivery {
  private final JavaMailSender mail;
  private final String sender;

  SmtpDelivery(JavaMailSender mail, @Value("${MAIL_FROM:no-reply@vedu.local}") String sender) {
    this.mail = mail;
    this.sender = sender;
  }

  public void send(DeliveryLetter letter) {
    try {
      var address = new InternetAddress(letter.recipient(), true);
      address.validate();
      if (!address.getAddress().equals(letter.recipient()) || address.isGroup()
          || letter.recipient().chars().anyMatch(Character::isISOControl)) {
        throw new InvalidRecipient();
      }
      var message = new SimpleMailMessage();
      message.setFrom(sender);
      message.setTo(address.getAddress());
      message.setSubject(letter.subject());
      message.setText(letter.body());
      mail.send(message);
    } catch (AddressException e) {
      throw new InvalidRecipient();
    } catch (MailSendException e) {
      for (var cause : e.getMessageExceptions()) {
        if (cause instanceof SendFailedException rejected && rejected.getInvalidAddresses() != null
            && rejected.getInvalidAddresses().length > 0) throw new InvalidRecipient();
      }
      throw e;
    }
  }
}
