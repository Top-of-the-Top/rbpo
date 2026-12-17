package vedu.teams.application.ports;

import java.util.UUID;
import java.util.function.Supplier;

public interface TeamMembership {
  boolean member(UUID actor, UUID team);
  <T> T asMember(UUID actor, UUID team, Supplier<T> operation);
}
