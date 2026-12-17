package vedu.auth.application.dto;

import java.util.UUID;
import jakarta.validation.constraints.NotNull;

public record ChallengeRequest(@NotNull UUID challengeId) {}
