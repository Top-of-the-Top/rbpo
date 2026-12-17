package vedu.auth.infrastructure.http.requests;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RecoverRequest(@NotBlank @Size(min = 3, max = 50) @Pattern(regexp = "^[a-zA-Z0-9_.-]+$") String username) {
  @Override
  public String toString() {
    return "RecoverRequest[redacted]";
  }
}
