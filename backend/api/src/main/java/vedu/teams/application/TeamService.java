package vedu.teams.application;

import java.util.UUID;
import java.util.function.Supplier;
import vedu.teams.application.dto.*;
import vedu.teams.application.ports.*;

public final class TeamService implements TeamMembership {
  private final TeamStore store;
  private final Changes changes;
  private final Transactions tx;

  public TeamService(TeamStore store, Changes changes, Transactions tx) {
    this.store = store;
    this.changes = changes;
    this.tx = tx;
  }

  public boolean member(UUID actor, UUID team) {
    return store.membership(actor, team, false).isPresent();
  }

  private void requireMember(UUID actor, UUID team) {
    if (!member(actor, team)) throw new TeamException("NOT_FOUND");
  }

  public <T> T asMember(UUID actor, UUID team, Supplier<T> operation) {
    return tx.run(() -> {
      requireMember(actor, team);
      return operation.get();
    });
  }

  public Team create(UUID actor, String name) {
    if (name == null || name.isBlank() || name.length() > 100 || name.contains("\0")) throw new TeamException("INVALID_INPUT");
    return tx.run(() -> {
      var team = new Team(UUID.randomUUID(), name.strip(), Team.Role.CREATOR, actor);
      store.insert(team);
      store.add(team.id(), actor);
      changes.record(actor, team.id(), null, "TEAM_CREATED", team.id());
      return team;
    });
  }

  public UserSummary add(UUID actor, UUID team, String username) {
    return tx.run(() -> {
      requireCreator(actor, team);
      if (username == null || !username.matches("[A-Za-z0-9._-]{3,50}")) throw new TeamException("INVALID_INPUT");
      var user = store.findUser(username).orElseThrow(() -> new TeamException("USER_NOT_FOUND"));
      if (!store.add(team, user.id())) throw new TeamException("ALREADY_MEMBER");
      changes.record(actor, team, null, "MEMBER_ADDED", user.id());
      return user;
    });
  }

  public void remove(UUID actor, UUID team, UUID user) {
    tx.run(() -> {
      requireCreator(actor, team);
      if (actor.equals(user)) throw new TeamException("FORBIDDEN_ACTION");
      requireMember(user, team);
      var blocking = store.blockers(team, user);
      if (!blocking.isEmpty()) throw new TeamException("OPEN_TASKS", blocking);
      store.remove(team, user);
      changes.record(actor, team, null, "MEMBER_REMOVED", user);
      return null;
    });
  }

  private void requireCreator(UUID actor, UUID team) {
    var role = store.membership(actor, team, true).orElseThrow(() -> new TeamException("NOT_FOUND"));
    if (role != Team.Role.CREATOR) throw new TeamException("FORBIDDEN_ACTION");
  }

  public Page<Team> teams(UUID actor, int first, String after) {
    Page.checkSize(first);
    String scope = "teams:" + actor;
    return Page.of(store.teams(actor, first + 1, Page.fromId(scope, after)), first, scope, t -> t.id().toString());
  }

  public Page<UserSummary> members(UUID actor, UUID team, int first, String after) {
    return asMember(actor, team, () -> {
      Page.checkSize(first);
      String scope = "members:" + team;
      return Page.of(store.members(team, first + 1, Page.fromId(scope, after)), first, scope, u -> u.id().toString());
    });
  }
}
