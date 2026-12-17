package vedu.auth.application.dto;

import java.time.Instant;
import java.util.UUID;

public record Challenge(UUID challengeId, Instant expiresAt) {}
