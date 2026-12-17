package vedu.shared.broker.api;

public record DeliveryLetter(String recipient, String subject, String body) {
  @Override
  public String toString() {
    return "DeliveryLetter[redacted]";
  }
}
