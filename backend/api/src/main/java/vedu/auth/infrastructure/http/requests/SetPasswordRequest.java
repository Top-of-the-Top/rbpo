package vedu.auth.infrastructure.http.requests;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SetPasswordRequest(
    @NotNull UUID challengeId, @NotNull @Pattern(regexp = "[0-9]{6}") String code,
    @NotBlank @Size(min = 8, max = 72) String newPassword) {
  @JsonIgnore
  @AssertTrue
  public boolean isPasswordWithinByteLimit() {
    return newPassword == null || newPassword.getBytes(StandardCharsets.UTF_8).length <= 72;
  }
  @Override
  public String toString() {
    return "SetPasswordRequest[redacted]";
  }
}
