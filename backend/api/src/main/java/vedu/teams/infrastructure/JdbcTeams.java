package vedu.teams.infrastructure;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import vedu.teams.application.TeamException;
import vedu.teams.application.dto.*;
import vedu.teams.application.ports.TeamStore;

@Repository
class JdbcTeams implements TeamStore {
  private final JdbcTemplate db;
  private static final RowMapper<UserSummary> USER = (r, i) ->
      new UserSummary(r.getObject("id", UUID.class), r.getString("username"), r.getString("display_name"));

  JdbcTeams(JdbcTemplate db) { this.db = db; }

  public Optional<Team.Role> membership(UUID actor, UUID team, boolean exclusive) {
    String lock = exclusive ? " FOR UPDATE OF t, m" : " FOR SHARE OF t, m";
    return db.query("""
        SELECT t.creator_id FROM teams t JOIN team_members m ON m.team_id=t.id
        WHERE t.id=? AND m.user_id=?
        """ + lock, (r, i) -> role(actor, r.getObject(1, UUID.class)), team, actor).stream().findFirst();
  }

  public void insert(Team team) {
    db.update("INSERT INTO teams(id,name,creator_id) VALUES (?,?,?)", team.id(), team.name(), team.creatorId());
  }

  public boolean add(UUID team, UUID member) {
    return db.update("INSERT INTO team_members(team_id,user_id) VALUES (?,?) ON CONFLICT DO NOTHING", team, member) == 1;
  }

  public Optional<UserSummary> findUser(String username) {
    return db.query("SELECT id, username, display_name FROM users WHERE username=?", USER, username).stream().findFirst();
  }

  public List<UUID> blockers(UUID team, UUID user) {
    return db.queryForList("""
        SELECT id FROM tasks WHERE team_id=? AND (author_id=? OR assignee_id=?)
          AND status <> 'DONE' AND deleted_at IS NULL ORDER BY id LIMIT ?
        """, UUID.class, team, user, user, TeamException.MAX_BLOCKERS + 1);
  }

  public void remove(UUID team, UUID member) {
    db.update("DELETE FROM team_members WHERE team_id=? AND user_id=?", team, member);
  }

  public List<Team> teams(UUID actor, int limit, UUID after) {
    return db.query("""
        SELECT t.id, t.name, t.creator_id FROM team_members m JOIN teams t ON t.id=m.team_id
        WHERE m.user_id=? AND (?::uuid IS NULL OR t.id>?) ORDER BY t.id LIMIT ?
        """, (r, i) -> new Team(r.getObject(1, UUID.class), r.getString(2),
        role(actor, r.getObject(3, UUID.class)), r.getObject(3, UUID.class)), actor, after, after, limit);
  }

  public List<UserSummary> members(UUID team, int limit, UUID after) {
    return db.query("""
        SELECT u.id, u.username, u.display_name FROM team_members m JOIN users u ON u.id=m.user_id
        WHERE m.team_id=? AND (?::uuid IS NULL OR u.id>?) ORDER BY u.id LIMIT ?
        """, USER, team, after, after, limit);
  }

  private Team.Role role(UUID actor, UUID creator) {
    return actor.equals(creator) ? Team.Role.CREATOR : Team.Role.MEMBER;
  }
}
