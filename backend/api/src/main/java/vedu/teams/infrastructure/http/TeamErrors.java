package vedu.teams.infrastructure.http;

import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import vedu.teams.application.TeamException;
import vedu.infrastructure.web.ApiError;

@RestControllerAdvice
class TeamErrors {
  record Blocked(String code, List<UUID> blockingTaskIds, boolean hasMore) {}

  @ExceptionHandler(TeamException.class)
  ResponseEntity<?> team(TeamException ex) {
    return switch (ex.code()) {
      case "OPEN_TASKS" -> ResponseEntity.status(409).body(new Blocked(ex.code(), ex.blockers(), ex.hasMore()));
      case "NOT_FOUND", "USER_NOT_FOUND" -> ResponseEntity.status(404).body(new ApiError(ex.code()));
      case "FORBIDDEN_ACTION" -> ResponseEntity.status(403).body(new ApiError(ex.code()));
      case "ALREADY_MEMBER" -> ResponseEntity.status(409).body(new ApiError(ex.code()));
      default -> ResponseEntity.badRequest().body(new ApiError("INVALID_INPUT"));
    };
  }
}
