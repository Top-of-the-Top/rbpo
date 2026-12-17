package vedu.tasks.infrastructure.notifications;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vedu.shared.broker.api.SendAssignmentMessage;
import vedu.tasks.application.ports.AssignmentOutbox;

@Repository
class AssignmentRows implements AssignmentOutbox {
  record Recipient(UUID userId, String title) {}

  private final JdbcTemplate db;

  AssignmentRows(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void assigned(UUID teamId, UUID taskId, UUID assigneeId) {
    db.update("""
        INSERT INTO assignment_outbox(id, task_id, recipient_id)
        SELECT ?, t.id, u.id FROM tasks t
        JOIN team_members m ON m.team_id=t.team_id AND m.user_id=t.assignee_id
        JOIN users u ON u.id=m.user_id
        WHERE t.team_id=? AND t.id=? AND t.assignee_id=?
          AND t.deleted_at IS NULL AND u.notifications_enabled
        """, UUID.randomUUID(), teamId, taskId, assigneeId);
  }

  Optional<SendAssignmentMessage> claim() {
    return db.query("""
        UPDATE assignment_outbox SET next_attempt_at=now()+interval '30 seconds', attempts=attempts+1
        WHERE id=(
          SELECT id FROM assignment_outbox
          WHERE published_at IS NULL AND next_attempt_at<=now()
          ORDER BY next_attempt_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
        ) RETURNING id, created_at
        """, (row, _) -> new SendAssignmentMessage(row.getObject("id", UUID.class),
        row.getTimestamp("created_at").toInstant())).stream().findFirst();
  }

  void published(UUID id) {
    db.update("UPDATE assignment_outbox SET published_at=now() WHERE id=?", id);
  }

  Optional<Recipient> recipient(UUID id) {
    return db.query("""
        SELECT u.id, t.title FROM assignment_outbox o
        JOIN tasks t ON t.id=o.task_id AND t.assignee_id=o.recipient_id
        JOIN team_members m ON m.team_id=t.team_id AND m.user_id=o.recipient_id
        JOIN users u ON u.id=m.user_id
        WHERE o.id=? AND t.deleted_at IS NULL AND u.notifications_enabled
        """, (row, _) -> new Recipient(row.getObject("id", UUID.class), row.getString("title")), id)
        .stream().findFirst();
  }
}
