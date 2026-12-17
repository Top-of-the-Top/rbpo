package vedu.infrastructure.web;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@Order(Ordered.LOWEST_PRECEDENCE)
@RestControllerAdvice
class ApiErrors {
  @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class,
      MissingServletRequestParameterException.class, HandlerMethodValidationException.class,
      MethodArgumentTypeMismatchException.class})
  public ResponseEntity<ApiError> invalid() {
    return ResponseEntity.badRequest().body(new ApiError("INVALID_INPUT"));
  }

  @ExceptionHandler(DataAccessException.class)
  public ResponseEntity<ApiError> unavailable() {
    return ResponseEntity.status(503).body(new ApiError("UNAVAILABLE"));
  }
}
