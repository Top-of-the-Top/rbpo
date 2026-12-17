package vedu.auth.domain;

import java.util.UUID;

public record OneTimeCode(Purpose purpose, String username, String encryptedEmail, UUID userId,
                          long credentialVersion, String displayName, String passwordHash) {
  public enum Purpose { REGISTER, LOGIN, CHANGE, RECOVER, NOTICE, UNKNOWN }

  public static OneTimeCode registration(String username, String encryptedEmail, String displayName, String hash) {
    return new OneTimeCode(Purpose.REGISTER, username, encryptedEmail, null, 0, displayName, hash);
  }

  public static OneTimeCode account(Purpose purpose, String username, String email, UUID id, long version) {
    return new OneTimeCode(purpose, username, email, id, version, null, null);
  }

  public boolean canIssueSession() {
    return purpose == Purpose.REGISTER || purpose == Purpose.LOGIN;
  }

  public boolean canSetPassword(UUID actor) {
    return actor == null ? purpose == Purpose.RECOVER : purpose == Purpose.CHANGE && actor.equals(userId);
  }

  @Override
  public String toString() {
    return "OneTimeCode[purpose=" + purpose + "]";
  }
}
