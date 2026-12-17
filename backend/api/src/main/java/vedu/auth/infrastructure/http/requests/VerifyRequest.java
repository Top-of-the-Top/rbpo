package vedu.auth.infrastructure.http.requests;

import java.util.UUID;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record VerifyRequest(@NotNull UUID challengeId, @NotNull @Pattern(regexp = "[0-9]{6}") String code) {
  @Override
  public String toString() {
    return "VerifyRequest[redacted]";
  }
}
