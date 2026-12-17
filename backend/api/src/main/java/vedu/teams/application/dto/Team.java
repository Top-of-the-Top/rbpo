package vedu.teams.application.dto;

import java.util.UUID;

public record Team(UUID id, String name, Role myRole, UUID creatorId) {
  public enum Role { CREATOR, MEMBER }
}
