package vedu.user.application;

import java.util.Optional;
import java.util.UUID;

import vedu.user.domain.User;

public interface UserRepository {
  boolean existsByUsername(String username);
  boolean existsByEncryptedEmail(String encryptedEmail);
  Optional<User> findByUsername(String username);
  Optional<User> findById(UUID id);
  void create(User user);
  boolean changePassword(UUID id, long expectedVersion, String passwordHash);
  void setNotificationsEnabled(UUID id, boolean enabled);
  boolean current(UUID id, long version);
}
