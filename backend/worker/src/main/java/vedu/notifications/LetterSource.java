package vedu.notifications;

import java.util.Optional;
import java.util.UUID;
import vedu.shared.broker.api.DeliveryLetter;

interface LetterSource {
  Optional<DeliveryLetter> load(String kind, UUID id);
}
