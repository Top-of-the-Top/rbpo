package vedu.user.infrastructure;

import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import vedu.user.application.RegistrationConflictException;
import vedu.user.application.UserRepository;
import vedu.user.domain.User;

@Repository
class JdbcUsers implements UserRepository {
  private static final String SELECT = """
      SELECT id, username, display_name, encrypted_email, password_hash, credential_version, notifications_enabled
      FROM users
      """;
  private final JdbcClient db;

  JdbcUsers(JdbcClient db) {
    this.db = db;
  }

  public boolean existsByUsername(String username) {
    return db.sql("SELECT EXISTS(SELECT 1 FROM users WHERE username=?)")
        .param(username).query(Boolean.class).single();
  }

  public boolean existsByEncryptedEmail(String encryptedEmail) {
    return db.sql("SELECT EXISTS(SELECT 1 FROM users WHERE encrypted_email=?)")
        .param(encryptedEmail).query(Boolean.class).single();
  }

  public Optional<User> findByUsername(String username) {
    return db.sql(SELECT + "WHERE username=?").param(username).query(User.class).optional();
  }

  public Optional<User> findById(UUID id) {
    return db.sql(SELECT + "WHERE id=?").param(id).query(User.class).optional();
  }

  public void create(User user) {
    int created = db.sql("""
        INSERT INTO users (id, username, display_name, encrypted_email, password_hash, credential_version,
                           notifications_enabled, created_at, updated_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, now(), now())
        ON CONFLICT DO NOTHING
        """).params(user.id(), user.username(), user.displayName(), user.encryptedEmail(),
            user.passwordHash(), user.credentialVersion(), user.notificationsEnabled()).update();
    if (created == 1) return;
    if (existsByUsername(user.username()) || existsByEncryptedEmail(user.encryptedEmail())) {
      throw new RegistrationConflictException();
    }
    throw new DuplicateKeyException("Unexpected account identifier conflict");
  }

  public boolean changePassword(UUID id, long expectedVersion, String passwordHash) {
    return db.sql("""
        UPDATE users SET password_hash=?, credential_version=credential_version+1, updated_at=now()
        WHERE id=? AND credential_version=?
        """).params(passwordHash, id, expectedVersion).update() == 1;
  }

  public void setNotificationsEnabled(UUID id, boolean enabled) {
    db.sql("UPDATE users SET notifications_enabled=?, updated_at=now() WHERE id=?").params(enabled, id).update();
  }

  public boolean current(UUID id, long version) {
    return db.sql("SELECT EXISTS(SELECT 1 FROM users WHERE id=? AND credential_version=?)")
        .params(id, version).query(Boolean.class).single();
  }
}
