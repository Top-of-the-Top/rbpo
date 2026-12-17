package vedu.tasks.infrastructure.persistence;

import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vedu.tasks.application.dto.TaskDetails.Subtask;
import vedu.tasks.application.ports.TaskStore;
import vedu.tasks.domain.Task;
import vedu.tasks.domain.Task.*;

@Repository
class JdbcTasks implements TaskStore {
  private final JdbcTemplate db;

  JdbcTasks(JdbcTemplate db) { this.db = db; }

  public Optional<Task> get(UUID team, UUID task, boolean write) {
    return db.query("""
        SELECT author_id, assignee_id, title, description, priority, due_date, recurrence, status, version
        FROM tasks WHERE id=? AND team_id=? AND deleted_at IS NULL
        """ + (write ? " FOR UPDATE" : " FOR SHARE"), (r, i) -> new Task(task, team,
        r.getObject(1, UUID.class), r.getObject(2, UUID.class), r.getString(3), r.getString(4),
        Priority.valueOf(r.getString(5)), r.getObject(6, LocalDate.class), Recurrence.valueOf(r.getString(7)),
        Status.valueOf(r.getString(8)), r.getInt(9)), task, team).stream().findFirst();
  }

  public void insert(Task t, UUID previous) {
    db.update("""
        INSERT INTO tasks(id, team_id, author_id, assignee_id, title, description, priority, due_date,
                          recurrence, previous_task_id)
        VALUES (?,?,?,?,?,?,?,?,?,?)
        """, t.id(), t.teamId(), t.authorId(), t.assigneeId(), t.title(), t.description(), t.priority().name(),
        t.dueDate(), t.recurrence().name(), previous);
  }

  public void save(Task t) {
    db.update("""
        UPDATE tasks SET assignee_id=?, title=?, description=?, priority=?, due_date=?,
          recurrence=?, status=?, version=?, completed_at=CASE WHEN ? THEN now() END
        WHERE id=?
        """, t.assigneeId(), t.title(), t.description(), t.priority().name(), t.dueDate(),
        t.recurrence().name(), t.status().name(), t.version(), t.status() == Status.DONE, t.id());
  }

  public void delete(UUID task) {
    db.update("UPDATE tasks SET deleted_at=now(), version=version+1 WHERE id=?", task);
  }

  public void transition(Task before, Task after, UUID actor, String reason) {
    db.update("""
        INSERT INTO task_transitions(task_id,version,actor_id,from_status,to_status,reason)
        VALUES (?,?,?,?,?,?)
        """, before.id(), after.version(), actor, before.status().name(), after.status().name(), reason);
  }

  public void replaceChildren(UUID task, List<Subtask> children) {
    db.update("DELETE FROM subtasks WHERE task_id=?", task);
    if (children.isEmpty()) return;
    List<Object[]> rows = new ArrayList<>();
    for (Subtask item : children) rows.add(new Object[]{item.id(), task, item.title(), item.done(), rows.size()});
    db.batchUpdate("INSERT INTO subtasks(id,task_id,title,done,position) VALUES (?,?,?,?,?)", rows);
  }

  public void addComment(UUID task, UUID team, UUID actor, UUID comment, String text, Set<String> mentions) {
    db.update("INSERT INTO comments(id,task_id,author_id,body,created_at) VALUES (?,?,?,?,clock_timestamp())",
        comment, task, actor, text);
    if (mentions.isEmpty()) return;
    db.update("""
        INSERT INTO comment_mentions(comment_id,user_id)
        SELECT ?, u.id FROM team_members m JOIN users u ON u.id=m.user_id
        WHERE m.team_id=? AND u.username = ANY (?::text[])
        """, comment, team, mentions.toArray(String[]::new));
  }

  public Optional<UUID> commentOwner(UUID task, UUID comment) {
    return db.queryForList("SELECT author_id FROM comments WHERE task_id=? AND id=?",
        UUID.class, task, comment).stream().findFirst();
  }

  public void deleteComment(UUID task, UUID comment) {
    db.update("DELETE FROM comments WHERE task_id=? AND id=?", task, comment);
  }
}
