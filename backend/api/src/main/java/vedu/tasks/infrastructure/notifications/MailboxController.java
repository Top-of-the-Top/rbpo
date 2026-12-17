package vedu.tasks.infrastructure.notifications;

import io.swagger.v3.oas.annotations.Hidden;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vedu.auth.application.ports.OtpDelivery;
import vedu.shared.broker.api.DeliveryLetter;
import vedu.user.application.UserService;

@Hidden
@RestController
@RequestMapping("/internal/mail")
class MailboxController {
  private final OtpDelivery otp;
  private final AssignmentRows assignments;
  private final UserService users;

  MailboxController(OtpDelivery otp, AssignmentRows assignments, UserService users) {
    this.otp = otp;
    this.assignments = assignments;
    this.users = users;
  }

  @PostMapping("/otp/{id}")
  ResponseEntity<DeliveryLetter> code(@PathVariable UUID id) {
    return response(otp.resolve(id).map(letter -> letter.code() == null
        ? new DeliveryLetter(letter.email(), "Регистрация в Vedu",
            "На этот адрес уже зарегистрирована учётная запись Vedu. Код не требуется.")
        : new DeliveryLetter(letter.email(), "Код подтверждения Vedu",
            "Ваш одноразовый код Vedu — " + letter.code() + ". Никому не сообщайте его.")));
  }

  @PostMapping("/assignment/{id}")
  ResponseEntity<DeliveryLetter> assignment(@PathVariable UUID id) {
    return response(assignments.recipient(id).flatMap(recipient ->
        users.notificationAddress(recipient.userId()).map(address ->
            new DeliveryLetter(address, "Вам назначена задача в Vedu",
                "Вам назначена задача «" + recipient.title() + "». Откройте доску своей команды в Vedu."))));
  }

  private static ResponseEntity<DeliveryLetter> response(Optional<DeliveryLetter> result) {
    return result.map(letter -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(letter))
        .orElseGet(() -> ResponseEntity.noContent().build());
  }
}
