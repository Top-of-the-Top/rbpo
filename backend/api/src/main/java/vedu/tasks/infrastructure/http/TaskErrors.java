package vedu.tasks.infrastructure.http;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vedu.tasks.domain.TaskException;
import vedu.infrastructure.web.ApiError;

@RestControllerAdvice
class TaskErrors {
  @ExceptionHandler(TaskException.class)
  ResponseEntity<ApiError> task(TaskException ex) {
    int status = switch (ex.code()) {
      case "NOT_FOUND" -> 404;
      case "FORBIDDEN_ACTION" -> 403;
      case "STALE_VERSION", "INVALID_TRANSITION", "TASK_CLOSED" -> 409;
      default -> 400;
    };
    return ResponseEntity.status(status).body(new ApiError(ex.code()));
  }
}
