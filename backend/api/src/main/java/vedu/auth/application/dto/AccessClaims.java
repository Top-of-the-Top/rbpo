package vedu.auth.application.dto;

import java.util.UUID;

public record AccessClaims(UUID userId, SessionDetails details) {}
