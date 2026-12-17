package vedu.user.domain;

import java.util.UUID;

public record User(UUID id, String username, String displayName, String encryptedEmail,
                   String passwordHash, long credentialVersion, boolean notificationsEnabled) {
  @Override
  public String toString() {
    return "User[id=" + id + "]";
  }
}
