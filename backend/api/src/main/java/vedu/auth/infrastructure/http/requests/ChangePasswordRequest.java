package vedu.auth.infrastructure.http.requests;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangePasswordRequest(@NotBlank @Size(max = 72) String currentPassword) {
  @Override
  public String toString() {
    return "ChangePasswordRequest[redacted]";
  }
}
