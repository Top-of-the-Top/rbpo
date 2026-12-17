package vedu.auth.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import vedu.auth.application.dto.*;
import vedu.auth.application.ports.*;
import vedu.auth.application.ports.RefreshTokenStore.Session;
import vedu.auth.application.services.*;
import vedu.auth.domain.OneTimeCode;
import vedu.auth.domain.errors.*;
import vedu.auth.infrastructure.crypto.JwtSessionTokens;
import vedu.user.application.EmailCipher;
import vedu.user.infrastructure.crypto.AesGcmEmailCipher;
import vedu.user.application.UserRepository;
import vedu.user.application.UserService;
import vedu.user.domain.User;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
  private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
  private static final String PASSWORD = "password123";
  private final EmailCipher encrypter = new AesGcmEmailCipher(KEY, KEY);
  private final JwtSessionTokens jwtService = new JwtSessionTokens(KEY, 900_000L, 1_209_600_000L);
  private final Registration registration = new Registration("bob", "Bob", "  Bob@Example.COM ", PASSWORD);
  private final User user = new User(UUID.randomUUID(), "bob", "Bob", encrypter.encrypt("bob@example.com"),
      "bcrypt-hash", 0, true);
  private final UUID subject = user.id();
  private final Session session = new Session(user.id(), 0);

  @Mock UserRepository users;
  @Mock PasswordHasher passwords;
  @Mock RefreshTokenStore tokens;
  @Mock RateLimiter limits;
  @Mock OneTimeCodeRepository codes;
  @Mock OtpSender sender;

  private AuthService auth;
  private OtpService otp;
  private SessionService sessions;

  @BeforeEach
  void setUp() {
    var accounts = new UserService(users, encrypter);
    sessions = new SessionService(accounts, jwtService, tokens);
    otp = new OtpService(codes, ignored -> "123456", sender, limits, encrypter);
    auth = new AuthService(accounts, passwords, encrypter, sessions, otp, limits);
  }

  private OneTimeCode pending() {
    var capture = ArgumentCaptor.forClass(OneTimeCode.class);
    verify(codes).replace(isNull(), any(), capture.capture(), eq(Duration.ofMinutes(5)), eq(5));
    return capture.getValue();
  }

  private void accept(UUID id, OneTimeCode data) {
    when(codes.get(id)).thenReturn(Optional.of(data));
    when(codes.attempt(id, true)).thenReturn(true);
  }

  private void start() {
    when(codes.replace(isNull(), any(), any(), any(), anyInt())).thenReturn(true);
  }

  @Test
  void sr08RegisterPersistsEncryptedNormalizedEmailAndHashOnlyAfterConfirmation() {
    start();
    when(passwords.hash(PASSWORD)).thenReturn(user.passwordHash());
    var challenge = auth.register(registration);
    verify(users, never()).create(any());
    verifyNoInteractions(tokens);
    var attempt = pending();
    assertThat(attempt.passwordHash()).isEqualTo(user.passwordHash());
    assertThat(encrypter.decrypt(attempt.encryptedEmail())).isEqualTo("bob@example.com");

    accept(challenge.challengeId(), attempt);
    var saved = ArgumentCaptor.forClass(User.class);
    when(users.findById(any())).thenAnswer(call -> Optional.of(new User(call.getArgument(0), "bob", "Bob",
        attempt.encryptedEmail(), attempt.passwordHash(), 0, true)));

    var pair = auth.verify(challenge.challengeId(), "123456");
    verify(users).create(saved.capture());
    assertThat(saved.getValue().username()).isEqualTo("bob");
    assertThat(saved.getValue().encryptedEmail()).isEqualTo(user.encryptedEmail());
    assertThat(saved.getValue().passwordHash()).isEqualTo(user.passwordHash());
    var claims = jwtService.parseRefreshToken(pair.refreshToken());
    assertThat(claims.userId()).isEqualTo(saved.getValue().id());
    verify(tokens).save(claims.tokenId(), new Session(claims.userId(), 0), Duration.ofDays(14));
    assertThat(pair.accessToken()).isNotBlank();
  }

  @Test
  void registerRejectsTakenUsername() {
    when(users.existsByUsername("bob")).thenReturn(true);
    assertThatThrownBy(() -> auth.register(registration)).isInstanceOf(UsernameTakenException.class);
    verify(users, never()).create(any());
  }

  @Test
  void sr12TakenEmailRegardlessOfCaseNotifiesOwnerButCannotAuthenticate() {
    start();
    when(users.existsByEncryptedEmail(user.encryptedEmail())).thenReturn(true);
    var challenge = auth.register(registration);
    var data = pending();
    when(codes.get(challenge.challengeId())).thenReturn(Optional.of(data));
    var letter = otp.resolve(challenge.challengeId()).orElseThrow();
    assertThat(letter.email()).isEqualTo("bob@example.com");
    assertThat(letter.code()).isNull();
    assertThatThrownBy(() -> auth.verify(challenge.challengeId(), "123456"))
        .isInstanceOf(InvalidCodeException.class);
    verify(users, never()).create(any());
    verifyNoInteractions(tokens);
  }

  @Test
  void sr11LoginIssuesTokensOnlyAfterCode() {
    start();
    when(users.findByUsername("bob")).thenReturn(Optional.of(user));
    when(passwords.matches(PASSWORD, user.passwordHash())).thenReturn(true);
    var challenge = auth.login("bob", PASSWORD);
    verifyNoInteractions(tokens);
    accept(challenge.challengeId(), pending());
    when(users.findById(user.id())).thenReturn(Optional.of(user));
    var pair = auth.verify(challenge.challengeId(), "123456");
    var claims = jwtService.parseRefreshToken(pair.refreshToken());
    assertThat(claims.userId()).isEqualTo(user.id());
    verify(tokens).save(claims.tokenId(), session, Duration.ofDays(14));
  }

  @Test
  void loginRejectsWrongPassword() {
    when(users.findByUsername("bob")).thenReturn(Optional.of(user));
    assertThatThrownBy(() -> auth.login("bob", "wrong"))
        .isInstanceOf(InvalidCredentialsException.class);
  }

  @Test
  void loginRejectsUnknownUserWithSameError() {
    when(users.findByUsername("ghost")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> auth.login("ghost", PASSWORD))
        .isInstanceOf(InvalidCredentialsException.class);
  }

  @Test
  void sr14LostResendRaceMustNotPublishASecondMessage() {
    var previous = UUID.randomUUID();
    var pending = OneTimeCode.registration("bob", user.encryptedEmail(), "Bob", user.passwordHash());
    when(codes.get(previous)).thenReturn(Optional.of(pending));
    when(codes.replace(eq(previous), any(), eq(pending), any(), anyInt())).thenReturn(false);
    assertThatThrownBy(() -> otp.resend(previous)).isInstanceOf(InvalidCodeException.class);
    verifyNoInteractions(sender);
  }

  @Test
  void sr14PublishedFailureCancelsPendingAttempt() {
    start();
    doThrow(new IllegalStateException()).when(sender).publish(any(), any());
    assertThatThrownBy(() -> auth.register(registration)).isInstanceOf(IllegalStateException.class);
    verify(codes).cancel(any());
    verifyNoInteractions(tokens);
  }

  private String request() {
    return jwtService.generateRefreshToken(subject, "old-id");
  }

  @Test
  void refreshConsumesOldTokenAndIssuesNewPair() {
    when(tokens.consume("old-id")).thenReturn(Optional.of(session));
    when(users.findById(user.id())).thenReturn(Optional.of(user));
    var pair = sessions.refresh(request());
    var claims = jwtService.parseRefreshToken(pair.refreshToken());
    assertThat(claims.tokenId()).isNotEqualTo("old-id");
    verify(tokens).save(claims.tokenId(), session, Duration.ofDays(14));
  }

  @Test
  void refreshRejectsAlreadyUsedToken() {
    when(tokens.consume("old-id")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> sessions.refresh(request())).isInstanceOf(InvalidRefreshTokenException.class);
    verify(tokens, never()).save(anyString(), any(), any());
  }

  @Test
  void refreshRejectsTokenOfDeletedUser() {
    when(tokens.consume("old-id")).thenReturn(Optional.of(session));
    when(users.findById(user.id())).thenReturn(Optional.empty());
    assertThatThrownBy(() -> sessions.refresh(request())).isInstanceOf(InvalidRefreshTokenException.class);
  }

  @Test
  void logoutConsumesRefreshToken() {
    sessions.logout(request());
    verify(tokens).consume("old-id");
  }

  @Test
  void logoutWithInvalidTokenSucceedsSilently() {
    assertThatCode(() -> sessions.logout("not-a-jwt")).doesNotThrowAnyException();
    verify(tokens, never()).consume(anyString());
  }
}
