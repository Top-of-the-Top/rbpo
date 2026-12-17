package vedu.teams.application.ports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import vedu.teams.application.dto.*;

public interface TeamStore {
  Optional<Team.Role> membership(UUID actor, UUID team, boolean exclusive);
  void insert(Team team);
  boolean add(UUID team, UUID member);
  Optional<UserSummary> findUser(String username);
  List<UUID> blockers(UUID team, UUID member);
  void remove(UUID team, UUID member);
  List<Team> teams(UUID actor, int limit, UUID after);
  List<UserSummary> members(UUID team, int limit, UUID after);
}
