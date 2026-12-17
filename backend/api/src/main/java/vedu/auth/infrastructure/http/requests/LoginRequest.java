package vedu.auth.infrastructure.http.requests;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record LoginRequest(
    @NotBlank @Size(min = 3, max = 50) @Pattern(regexp = "^[a-zA-Z0-9_.-]+$") String username,
    @NotBlank @Size(max = 72) String password) {
  @Override
  public String toString() {
    return "LoginRequest[redacted]";
  }
}
