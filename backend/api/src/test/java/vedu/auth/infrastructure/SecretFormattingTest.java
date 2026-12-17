package vedu.auth.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import vedu.auth.application.dto.Registration;
import vedu.auth.application.ports.OtpDelivery;
import vedu.auth.domain.OneTimeCode;
import vedu.auth.infrastructure.http.requests.*;
import vedu.user.application.UserService.Credentials;
import vedu.user.domain.User;

class SecretFormattingTest {
  @Test
  void sr13AccountAndDeliveryRecordsDoNotIncludeCredentialsInDiagnostics() {
    var id = UUID.randomUUID();
    var records = List.of(
        new RegisterRequest("alice", "Alice", "p@example.org", "private-password"),
        new Registration("alice", "Alice", "p@example.org", "private-password"),
        new ChangePasswordRequest("private-current"),
        new SetPasswordRequest(id, "123456", "private-new"),
        new RecoverRequest("private-login"),
        new RefreshTokenRequest("private-token"),
        new VerifyRequest(id, "123456"),
        new OtpDelivery.Letter("p@example.org", "123456"),
        OneTimeCode.registration("alice", "private-email", "Alice", "private-hash"),
        new User(id, "alice", "Alice", "private-email", "private-hash", 0, true),
        new Credentials(id, "alice", "private-email", "private-hash", 0));
    for (var value : records) {
      assertThat(value.toString()).as(value.getClass().getSimpleName())
          .doesNotContain("private-", "p@example.org", "123456");
    }
  }
}
