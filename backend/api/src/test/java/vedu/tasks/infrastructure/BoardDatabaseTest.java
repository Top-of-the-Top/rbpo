package vedu.tasks.infrastructure;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@ActiveProfiles("test")
@SpringBootTest
@Transactional
class BoardDatabaseTest {
  @Autowired JdbcTemplate db;
  @Autowired vedu.tasks.application.ports.TaskAccess access;

  @Test
  void sr18_attachmentAccessRechecksMembershipAndTaskScope() {
    UUID actor = UUID.randomUUID(), other = UUID.randomUUID(), team = UUID.randomUUID(), task = UUID.randomUUID();
    for (UUID id : new UUID[]{actor, other}) {
      db.update("""
          INSERT INTO users (id, username, encrypted_email, password_hash, created_at, updated_at)
          VALUES (?, ?, ?, 'test-only', now(), now())
          """, id, id.toString(), id.toString());
    }
    db.update("INSERT INTO teams(id,name,creator_id) VALUES (?, 'Team', ?)", team, actor);
    db.update("INSERT INTO team_members(team_id,user_id) VALUES (?,?)", team, actor);
    db.update("""
        INSERT INTO tasks(id,team_id,author_id,assignee_id,title,description) VALUES (?,?,?,?,'T','')
        """, task, team, actor, other);
    assertTrue(access.lock(actor, team, task).isPresent());
    assertTrue(access.find(actor, team, UUID.randomUUID()).isEmpty());
    db.update("DELETE FROM team_members WHERE team_id=?", team);
    assertTrue(access.find(actor, team, task).isEmpty());
  }

  @Test
  void sr16_databaseEnforcesAuthorAndAssigneeAreDistinct() {
    UUID author = UUID.randomUUID(), executor = UUID.randomUUID(), team = UUID.randomUUID();
    for (UUID id : new UUID[]{author, executor}) {
      db.update("""
          INSERT INTO users (id, username, encrypted_email, password_hash, created_at, updated_at)
          VALUES (?, ?, ?, 'test-only', now(), now())
          """, id, id.toString(), id.toString());
    }
    db.update("INSERT INTO teams(id, name, creator_id) VALUES (?, 'Team', ?)", team, author);
    String insert = """
        INSERT INTO tasks(id, team_id, author_id, assignee_id, title, description)
        VALUES (?, ?, ?, ?, 'T', '')
        """;
    assertEquals(1, db.update(insert, UUID.randomUUID(), team, author, executor));
    assertThrows(DataIntegrityViolationException.class,
        () -> db.update(insert, UUID.randomUUID(), team, author, author));
  }
}
