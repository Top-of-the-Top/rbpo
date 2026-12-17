package vedu.teams.application;

import java.util.List;
import java.util.UUID;

public final class TeamException extends RuntimeException {
  public static final int MAX_BLOCKERS = 50;
  private final List<UUID> blockers;

  public TeamException(String code) {
    this(code, List.of());
  }

  public TeamException(String code, List<UUID> blockers) {
    super(code);
    this.blockers = List.copyOf(blockers);
  }

  public String code() { return getMessage(); }
  public boolean hasMore() { return blockers.size() > MAX_BLOCKERS; }
  public List<UUID> blockers() { return hasMore() ? blockers.subList(0, MAX_BLOCKERS) : blockers; }
}
