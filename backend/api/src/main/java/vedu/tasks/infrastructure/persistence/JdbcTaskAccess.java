package vedu.tasks.infrastructure.persistence;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import vedu.tasks.application.ports.TaskAccess;
import vedu.teams.application.ports.TeamMembership;
import vedu.teams.application.ports.Changes;

@Component
class JdbcTaskAccess implements TaskAccess {
  private final TeamMembership teams;
  private final Changes changes;
  private final JdbcTemplate db;

  JdbcTaskAccess(TeamMembership teams, Changes changes, JdbcTemplate db) {
    this.teams = teams;
    this.changes = changes;
    this.db = db;
  }

  public Optional<TaskInfo> find(UUID actor, UUID team, UUID task) {
    return get(actor, team, task, false);
  }

  public Optional<TaskInfo> lock(UUID actor, UUID team, UUID task) {
    return get(actor, team, task, true);
  }

  private Optional<TaskInfo> get(UUID actor, UUID team, UUID task, boolean write) {
    if (!teams.member(actor, team)) return Optional.empty();
    return db.query("""
        SELECT author_id, assignee_id, status FROM tasks
        WHERE id=? AND team_id=? AND deleted_at IS NULL
        """ + (write ? " FOR UPDATE" : ""), (r, i) -> new TaskInfo(r.getObject(1, UUID.class),
        r.getObject(2, UUID.class), "DONE".equals(r.getString(3))), task, team).stream().findFirst();
  }

  public void changed(UUID actor, UUID team, UUID task, String action, UUID subject) {
    changes.record(actor, team, task, action, subject);
  }
}
