package vedu.auth.infrastructure.http.requests;

import java.util.UUID;
import jakarta.validation.constraints.NotNull;

public record ChallengeRequest(@NotNull UUID challengeId) {}
