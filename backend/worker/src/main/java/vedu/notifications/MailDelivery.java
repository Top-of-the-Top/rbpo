package vedu.notifications;

import vedu.shared.broker.api.DeliveryLetter;

interface MailDelivery {
  void send(DeliveryLetter letter);
}

final class InvalidRecipient extends RuntimeException {}
