package vedu.teams.application.dto;

import java.util.UUID;

public record UserSummary(UUID id, String username, String displayName) {}
