package vedu.tasks.infrastructure.attachments;

import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import software.amazon.awssdk.core.exception.SdkException;
import vedu.tasks.domain.attachments.UploadFailure;
import vedu.infrastructure.web.ApiError;

@Order(0)
@RestControllerAdvice(assignableTypes = AttachmentController.class)
class AttachmentErrors {
  @ExceptionHandler(UploadFailure.class)
  ResponseEntity<ApiError> failure(UploadFailure e) {
    int status = switch (e.code()) {
      case NOT_FOUND -> 404;
      case FORBIDDEN_ACTION -> 403;
      case INVALID_INPUT, INTEGRITY_FAILURE -> 400;
      case PAYLOAD_TOO_LARGE -> 413;
      case UPLOAD_CLOSED, ATTACHMENT_LIMIT -> 409;
      case UNAVAILABLE -> 503;
    };
    return ResponseEntity.status(status).body(new ApiError(e.code().name()));
  }

  @ExceptionHandler(SdkException.class)
  ResponseEntity<ApiError> unavailable() {
    return ResponseEntity.status(503).body(new ApiError("UNAVAILABLE"));
  }
}
