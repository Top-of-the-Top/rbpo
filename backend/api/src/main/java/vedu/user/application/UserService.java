package vedu.user.application;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import vedu.auth.application.ports.Encrypter;
import vedu.user.domain.User;

@Service
public class UserService {
  public record Profile(UUID id, String username, String displayName, boolean notificationsEnabled) {}

  public record Credentials(UUID id, String username, String encryptedEmail, String hash, long version) {
    private Credentials(User user) {
      this(user.id(), user.username(), user.encryptedEmail(), user.passwordHash(), user.credentialVersion());
    }

    @Override
    public String toString() {
      return "Credentials[id=" + id + "]";
    }
  }

  private final UserRepository repository;
  private final Encrypter encrypter;

  public UserService(UserRepository repository, Encrypter encrypter) {
    this.repository = repository;
    this.encrypter = encrypter;
  }

  public Optional<Credentials> byLogin(String username) {
    return repository.findByUsername(username).map(Credentials::new);
  }

  public Optional<Credentials> byId(UUID userId) {
    return repository.findById(userId).map(Credentials::new);
  }

  public boolean usernameTaken(String username) {
    return repository.existsByUsername(username);
  }

  public boolean registered(String encryptedEmail) {
    return repository.existsByEncryptedEmail(encryptedEmail);
  }

  public UUID register(String username, String displayName, String encryptedEmail, String passwordHash) {
    var id = UUID.randomUUID();
    repository.create(new User(id, username, displayName, encryptedEmail, passwordHash, 0, true));
    return id;
  }

  public boolean changePassword(UUID id, long version, String passwordHash) {
    return repository.changePassword(id, version, passwordHash);
  }

  public boolean current(UUID id, long version) {
    return repository.current(id, version);
  }

  public Optional<String> notificationAddress(UUID id) {
    return repository.findById(id).filter(User::notificationsEnabled)
        .map(user -> encrypter.decrypt(user.encryptedEmail()));
  }

  public Profile profile(UUID id) {
    var user = repository.findById(id).orElseThrow();
    return new Profile(user.id(), user.username(), user.displayName(), user.notificationsEnabled());
  }

  public Profile preferences(UUID id, boolean enabled) {
    repository.setNotificationsEnabled(id, enabled);
    return profile(id);
  }
}
