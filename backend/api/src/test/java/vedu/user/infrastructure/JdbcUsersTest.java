package vedu.user.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import vedu.user.application.UserRepository;
import vedu.user.domain.User;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Transactional
class JdbcUsersTest {
  @Autowired UserRepository users;

  @Test
  void sr23IdentifierCollisionIsNotAMeaningfulRegistrationConflict() {
    UUID id = UUID.randomUUID();
    User owner = account(id);
    users.create(owner);
    User other = account(id);
    assertThatThrownBy(() -> users.create(other)).isInstanceOf(DuplicateKeyException.class);
    assertThat(users.findById(id)).contains(owner);
    assertThat(users.findByUsername(other.username())).isEmpty();
  }

  private static User account(UUID id) {
    var tag = UUID.randomUUID().toString();
    return new User(id, tag, "User", tag, "hash", 0, true);
  }
}
