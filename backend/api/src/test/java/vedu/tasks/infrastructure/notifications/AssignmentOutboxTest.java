package vedu.tasks.infrastructure.notifications;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@Transactional
@ActiveProfiles("test")
class AssignmentOutboxTest {
  @Autowired JdbcTemplate db;
  @Autowired AssignmentRows rows;

  @Test
  void sr18OutboxChecksRecipientAtEnqueueAndAgainAtDelivery() {
    var author = UUID.randomUUID();
    var worker = UUID.randomUUID();
    var team = UUID.randomUUID();
    var task = UUID.randomUUID();
    for (var user : new UUID[]{author, worker}) {
      db.update("""
          INSERT INTO users (id, username, encrypted_email, password_hash, created_at, updated_at)
          VALUES (?, ?, ?, 'test-only', now(), now())
          """, user, user.toString(), user.toString());
    }
    db.update("INSERT INTO teams(id, name, creator_id) VALUES (?, 'Team', ?)", team, author);
    db.update("""
        INSERT INTO tasks(id, team_id, author_id, assignee_id, title, description)
        VALUES (?, ?, ?, ?, 'Task title', '')
        """, task, team, author, worker);
    rows.assigned(team, task, worker);
    assertEquals(0, db.queryForObject("SELECT count(*) FROM assignment_outbox WHERE task_id=?", Integer.class, task));
    db.update("INSERT INTO team_members(team_id, user_id) VALUES (?, ?)", team, worker);
    db.update("UPDATE users SET notifications_enabled=false WHERE id=?", worker);
    rows.assigned(team, task, worker);
    assertEquals(0, db.queryForObject("SELECT count(*) FROM assignment_outbox WHERE task_id=?", Integer.class, task));
    db.update("UPDATE users SET notifications_enabled=true WHERE id=?", worker);
    rows.assigned(team, task, worker);
    db.update("UPDATE assignment_outbox SET next_attempt_at='epoch' WHERE task_id=?", task);
    var event = rows.claim().orElseThrow();
    assertEquals(worker, rows.recipient(event.messageId()).orElseThrow().userId());
    assertEquals(1, db.queryForObject("""
        SELECT count(*) FROM assignment_outbox WHERE task_id=? AND next_attempt_at > now() AND published_at IS NULL
        """, Integer.class, task));
    db.update("UPDATE assignment_outbox SET next_attempt_at='epoch' WHERE task_id=?", task);
    assertEquals(event, rows.claim().orElseThrow());
    rows.published(event.messageId());
    assertEquals(1, db.queryForObject("""
        SELECT count(*) FROM assignment_outbox WHERE task_id=? AND attempts=2 AND published_at IS NOT NULL
        """, Integer.class, task));
    db.update("UPDATE users SET notifications_enabled=false WHERE id=?", worker);
    assertTrue(rows.recipient(event.messageId()).isEmpty());
    db.update("UPDATE users SET notifications_enabled=true WHERE id=?", worker);
    db.update("DELETE FROM team_members WHERE user_id=?", worker);
    assertTrue(rows.recipient(event.messageId()).isEmpty());
  }
}
