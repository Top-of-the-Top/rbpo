package vedu.auth.application.dto;

import java.time.Instant;

public record SessionDetails(String sessionId, Instant expiresAt) {}
