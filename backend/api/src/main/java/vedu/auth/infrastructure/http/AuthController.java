package vedu.auth.infrastructure.http;

import java.security.Principal;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import vedu.auth.application.dto.Challenge;
import vedu.auth.application.dto.Registration;
import vedu.auth.application.dto.TokenPair;
import vedu.auth.infrastructure.http.requests.*;
import vedu.auth.application.services.AuthService;
import vedu.auth.application.services.OtpService;
import vedu.auth.application.services.SessionService;

@Tag(name = "Вход и сессии")
@RestController
@RequestMapping("/api/auth")
public class AuthController {
  private final AuthService auth;
  private final OtpService otp;
  private final SessionService sessions;

  public AuthController(AuthService auth, OtpService otp, SessionService sessions) {
    this.auth = auth;
    this.otp = otp;
    this.sessions = sessions;
  }

  @Operation(summary = "Начать регистрацию с подтверждением почты")
  @PostMapping("/register")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Challenge register(@Valid @RequestBody RegisterRequest request) {
    return auth.register(new Registration(request.username(), request.displayName(), request.email(), request.password()));
  }

  @Operation(summary = "Проверить пароль и отправить код")
  @PostMapping("/login")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Challenge login(@Valid @RequestBody LoginRequest request) {
    return auth.login(request.username(), request.password());
  }

  @Operation(summary = "Подтвердить регистрацию или вход кодом из письма")
  @PostMapping("/verify")
  public TokenPair verify(@Valid @RequestBody VerifyRequest request) {
    return auth.verify(request.challengeId(), request.code());
  }

  @Operation(summary = "Заменить попытку подтверждения и отправить новый код")
  @PostMapping("/resend")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Challenge resend(@Valid @RequestBody ChallengeRequest request) {
    return otp.resend(request.challengeId());
  }

  @Operation(summary = "Заменить активную пару токенов")
  @PostMapping("/refresh")
  public TokenPair refresh(@Valid @RequestBody RefreshTokenRequest request) {
    return sessions.refresh(request.refreshToken());
  }

  @Operation(summary = "Завершить сессию")
  @PostMapping("/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void logout(@Valid @RequestBody RefreshTokenRequest request) {
    sessions.logout(request.refreshToken());
  }

  @Operation(summary = "Запросить восстановление пароля по логину")
  @PostMapping("/recover")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Challenge recover(@Valid @RequestBody RecoverRequest request) {
    return auth.recover(request.username());
  }

  @Operation(summary = "Завершить восстановление и отозвать все сессии")
  @PostMapping("/recover/set")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void recoverPassword(@Valid @RequestBody SetPasswordRequest request) {
    auth.setPassword(null, request.challengeId(), request.code(), request.newPassword());
  }

  @Operation(summary = "Проверить текущий пароль и отправить код смены пароля")
  @PostMapping("/change-password")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Challenge changePassword(Principal actor, @Valid @RequestBody ChangePasswordRequest request) {
    return auth.changePassword(UUID.fromString(actor.getName()), request.currentPassword());
  }

  @Operation(summary = "Подтвердить смену пароля и отозвать все сессии")
  @PostMapping("/change-password/confirm")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void confirmPasswordChange(Principal actor, @Valid @RequestBody SetPasswordRequest request) {
    auth.setPassword(UUID.fromString(actor.getName()), request.challengeId(), request.code(), request.newPassword());
  }
}
