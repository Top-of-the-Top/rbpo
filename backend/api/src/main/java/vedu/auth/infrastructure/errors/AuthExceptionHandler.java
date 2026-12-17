package vedu.auth.infrastructure.errors;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import vedu.auth.application.errors.RateLimitedException;
import vedu.auth.domain.errors.*;
import vedu.auth.infrastructure.http.AuthController;
import vedu.infrastructure.web.ApiError;
import vedu.shared.broker.api.BrokerPublishException;
import vedu.user.application.RegistrationConflictException;

@RestControllerAdvice(assignableTypes = AuthController.class)
public class AuthExceptionHandler {
  @ExceptionHandler(UsernameTakenException.class)
  public ResponseEntity<ApiError> taken() {
    return ResponseEntity.status(409).body(new ApiError("USERNAME_TAKEN"));
  }

  @ExceptionHandler(RegistrationConflictException.class)
  public ResponseEntity<ApiError> concurrentRegistration() {
    return ResponseEntity.status(409).body(new ApiError("REGISTRATION_CONFLICT"));
  }

  @ExceptionHandler(InvalidCredentialsException.class)
  public ResponseEntity<ApiError> credentials() {
    return ResponseEntity.status(401).body(new ApiError("INVALID_CREDENTIALS"));
  }

  @ExceptionHandler(InvalidRefreshTokenException.class)
  public ResponseEntity<ApiError> refresh() {
    return ResponseEntity.status(401).body(new ApiError("INVALID_REFRESH_TOKEN"));
  }

  @ExceptionHandler(InvalidCodeException.class)
  public ResponseEntity<ApiError> code() {
    return ResponseEntity.status(400).body(new ApiError("INVALID_CODE"));
  }

  @ExceptionHandler(RateLimitedException.class)
  public ResponseEntity<ApiError> rate() {
    return ResponseEntity.status(429).body(new ApiError("RATE_LIMITED"));
  }

  @ExceptionHandler(BrokerPublishException.class)
  public ResponseEntity<ApiError> unavailable() {
    return ResponseEntity.status(503).body(new ApiError("UNAVAILABLE"));
  }
}
