package vedu.auth.application.services;

import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Service;

import vedu.auth.application.dto.Challenge;
import vedu.auth.application.dto.ChangePasswordRequest;
import vedu.auth.application.dto.LoginRequest;
import vedu.auth.application.dto.RegisterRequest;
import vedu.auth.application.dto.SetPasswordRequest;
import vedu.auth.application.dto.TokenPair;
import vedu.auth.application.dto.VerifyRequest;
import vedu.auth.application.ports.Encrypter;
import vedu.auth.application.ports.PasswordHasher;
import vedu.auth.application.ports.RateLimiter;
import vedu.auth.domain.OneTimeCode;
import vedu.auth.domain.OneTimeCode.Purpose;
import vedu.auth.domain.errors.InvalidCodeException;
import vedu.auth.domain.errors.InvalidCredentialsException;
import vedu.auth.domain.errors.UsernameTakenException;
import vedu.user.application.UserService;
import vedu.user.application.UserService.Credentials;

@Service
public class AuthService {
  private final UserService users;
  private final PasswordHasher passwords;
  private final Encrypter encrypter;
  private final SessionService sessions;
  private final OtpService otp;
  private final RateLimiter limits;
  private final String dummyHash;

  public AuthService(UserService users, PasswordHasher passwords, Encrypter encrypter, SessionService sessions,
                     OtpService otp, RateLimiter limits) {
    this.users = users;
    this.passwords = passwords;
    this.encrypter = encrypter;
    this.sessions = sessions;
    this.otp = otp;
    this.limits = limits;
    this.dummyHash = passwords.hash(UUID.randomUUID().toString());
  }

  public Challenge register(RegisterRequest input) {
    if (users.usernameTaken(input.username())) throw new UsernameTakenException();
    String encrypted = encrypter.encrypt(input.email().strip().toLowerCase(Locale.ROOT));
    String hash = passwords.hash(input.password());
    if (users.registered(encrypted)) {
      return otp.start(OneTimeCode.account(Purpose.NOTICE, input.username(), encrypted, null, 0));
    }
    return otp.start(OneTimeCode.registration(input.username(), encrypted, input.displayName().strip(), hash));
  }

  public Challenge login(LoginRequest input) {
    var account = users.byLogin(input.username());
    checkPassword(input.username(), input.password(), account.map(Credentials::hash).orElse(dummyHash));
    return otp.start(forUser(Purpose.LOGIN, account.orElseThrow(InvalidCredentialsException::new)));
  }

  public TokenPair verify(VerifyRequest input) {
    var pending = otp.consume(input.challengeId(), input.code(), Purpose.REGISTER, Purpose.LOGIN);
    if (pending.purpose() == Purpose.REGISTER) {
      var id = users.register(pending.username(), pending.displayName(), pending.encryptedEmail(), pending.passwordHash());
      return sessions.issue(id);
    }
    var user = users.byId(pending.userId()).filter(account -> account.version() == pending.credentialVersion())
        .orElseThrow(InvalidCodeException::new);
    return sessions.issue(user);
  }

  public Challenge recover(String username) {
    var pending = users.byLogin(username).map(user -> forUser(Purpose.RECOVER, user))
        .orElseGet(() -> OneTimeCode.account(Purpose.UNKNOWN, username, null, null, 0));
    return otp.start(pending);
  }

  public Challenge changePassword(UUID actor, ChangePasswordRequest input) {
    var account = users.byId(actor).orElseThrow(InvalidCredentialsException::new);
    checkPassword(account.username(), input.currentPassword(), account.hash());
    return otp.start(forUser(Purpose.CHANGE, account));
  }

  public void setPassword(SetPasswordRequest input, UUID actor) {
    var pending = otp.consume(input.challengeId(), input.code(), actor == null ? Purpose.RECOVER : Purpose.CHANGE);
    if (actor != null && !actor.equals(pending.userId())) throw new InvalidCodeException();
    if (!users.changePassword(pending.userId(), pending.credentialVersion(), passwords.hash(input.newPassword()))) {
      throw new InvalidCodeException();
    }
  }

  private void checkPassword(String username, String password, String hash) {
    limits.acquire("password", username, 5, Duration.ofMinutes(15));
    if (!passwords.matches(password, hash)) throw new InvalidCredentialsException();
    limits.clear("password", username);
  }

  private static OneTimeCode forUser(Purpose purpose, Credentials account) {
    return OneTimeCode.account(purpose, account.username(), account.encryptedEmail(), account.id(), account.version());
  }
}
