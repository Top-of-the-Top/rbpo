package vedu.tasks.infrastructure;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static vedu.tasks.domain.Task.*;
import static vedu.tasks.domain.Task.Status.*;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.test.context.ActiveProfiles;
import vedu.tasks.application.TaskService;
import vedu.tasks.application.dto.Board.*;
import vedu.tasks.domain.TaskException;
import vedu.teams.application.TeamException;
import vedu.teams.application.TeamService;
import vedu.teams.application.dto.Page;

@ActiveProfiles("test")
@SpringBootTest
class BoardScenarioTest {
  @Autowired JdbcTemplate db;
  @Autowired DataSource source;
  @Autowired TeamService teams;
  @Autowired TaskService tasks;
  private UUID creator, author, member, outsider, team;

  @BeforeEach
  void setup() {
    creator = user();
    author = user();
    member = user();
    outsider = user();
    team = teams.create(creator, "Board").id();
    teams.add(creator, team, author.toString());
    teams.add(creator, team, member.toString());
  }

  private UUID user() {
    UUID id = UUID.randomUUID();
    db.update("""
        INSERT INTO users (id, username, encrypted_email, password_hash, created_at, updated_at, notifications_enabled)
        VALUES (?, ?, ?, 'test-only', now(), now(), false)
        """, id, id.toString(), id.toString());
    return id;
  }

  private UUID create() {
    return tasks.create(author, team, creator, "Task", "", Priority.NORMAL, LocalDate.of(2020, 1, 31), Recurrence.MONTHLY).id();
  }

  @Test
  void sr01_sr04_sr05_sr16_sr18_sr19_scopeEveryResourceAndCheckCreatorHasNoSpecialTaskRights() {
    UUID task = create();
    assertThrows(TaskException.class, () -> tasks.create(author, team, author, "T", "", null, null, null));
    assertThrows(TaskException.class, () -> tasks.create(author, team, outsider, "T", "", null, null, null));
    assertThrows(TaskException.class, () -> tasks.assign(author, team, task, 0, author));
    assertThrows(TaskException.class, () -> tasks.assign(creator, team, task, 0, member));
    assertThrows(TaskException.class, () -> tasks.delete(creator, team, task, 0));
    assertEquals(author, tasks.details(member, team, task).card().author().id());
    var comment = tasks.comment(member, team, task, "@" + creator + " @" + outsider);
    assertEquals(List.of(creator), comment.mentions());
    assertThrows(TaskException.class, () -> tasks.removeComment(author, team, task, comment.id()));
    UUID second = create();
    assertThrows(TaskException.class, () -> tasks.removeComment(member, team, second, comment.id()));
    tasks.addChild(author, team, task, 0, "Test");
    UUID child = tasks.children(creator, team, task).getFirst().id();
    assertThrows(TaskException.class, () -> tasks.toggle(creator, team, second, 0, child, true));
    assertThrows(TaskException.class, () -> tasks.toggle(member, team, task, 1, child, true));
    assertThrows(TeamException.class, () -> teams.remove(creator, team, author));
    teams.remove(creator, team, member);
    assertThrows(TeamException.class, () -> tasks.children(member, team, task));
    assertThrows(TeamException.class, () -> tasks.comments(member, team, task, 20, null));
    assertThrows(TeamException.class, () -> tasks.history(member, team, task, 20, null));
    assertThrows(TeamException.class, () -> tasks.board(member, team, null));
    assertThrows(TeamException.class, () -> tasks.details(member, team, task));
    assertThrows(TeamException.class, () -> tasks.removeComment(member, team, task, comment.id()));
    UUID foreign = teams.create(creator, "Other").id();
    assertThrows(TaskException.class, () -> tasks.details(creator, foreign, task));
    assertThrows(TaskException.class, () -> tasks.history(creator, foreign, task, 20, null));
    assertThrows(TaskException.class, () -> tasks.comments(creator, foreign, task, 20, null));
    assertThrows(TaskException.class, () -> tasks.children(creator, foreign, task));
    assertEquals(1, count("SELECT count(*) FROM action_log WHERE team_id=? AND action='MEMBER_REMOVED'", team));
    tasks.delete(author, team, task, 1);
    assertThrows(TaskException.class, () -> tasks.details(author, team, task));
  }

  @Test
  void sr09_sr17_sr25_concurrentAcceptanceCreatesExactlyOneNextTaskAndPreservesHistory() throws Exception {
    UUID task = create();
    tasks.addChild(author, team, task, 0, "Test");
    tasks.toggle(creator, team, task, 1, tasks.children(creator, team, task).getFirst().id(), true);
    tasks.move(creator, team, task, 2, IN_PROGRESS, null);
    tasks.move(creator, team, task, 3, IN_REVIEW, null);
    assertThrows(TaskException.class, () -> tasks.move(author, team, task, 4, IN_PROGRESS, "  "));
    tasks.move(author, team, task, 4, IN_PROGRESS, "Check");
    var record = tasks.history(author, team, task, 1, null).nodes().getFirst();
    assertEquals("Check", record.reason());
    assertEquals(author, record.actor().id());
    assertNotNull(record.occurredAt());
    tasks.move(creator, team, task, 5, IN_REVIEW, null);
    CyclicBarrier barrier = new CyclicBarrier(2);
    Callable<String> approve = () -> {
      barrier.await(10, TimeUnit.SECONDS);
      try {
        tasks.move(author, team, task, 6, DONE, null);
        return "DONE";
      } catch (TaskException e) {
        return e.code();
      }
    };
    try (var pool = Executors.newFixedThreadPool(2)) {
      var a = pool.submit(approve);
      var b = pool.submit(approve);
      assertEquals(Set.of("DONE", "STALE_VERSION"), Set.of(a.get(), b.get()));
    }
    assertEquals(1, count("SELECT count(*) FROM action_log WHERE task_id=? AND action='TASK_DONE'", task));
    var copy = db.queryForObject("SELECT id FROM tasks WHERE previous_task_id=?", UUID.class, task);
    var next = tasks.details(creator, team, copy);
    assertEquals(LocalDate.of(2020, 2, 29), next.card().dueDate());
    assertTrue(next.card().overdue());
    assertFalse(next.subtasks().getFirst().done());
    assertTrue(next.history().nodes().isEmpty());
    tasks.comment(member, team, task, "Still allowed");
    tasks.delete(author, team, task, 7);
    assertEquals(1, count("SELECT count(*) FROM task_transitions WHERE task_id=? AND reason='Check'", task));
  }

  @Test
  void sr22_paginationIsScopedAndStableForIdenticalValues() {
    Set<UUID> expected = Set.of(create(), create(), create());
    db.update("UPDATE tasks SET created_at='2025-01-01' WHERE team_id=?", team);
    var columns = tasks.board(author, team, null).columns();
    assertEquals(4, columns.size());
    var first = tasks.board(author, team, List.of(new ColumnInput(TODO, 1, null))).columns().getFirst().cards();
    String cursor = first.pageInfo().endCursor();
    assertTrue(first.pageInfo().hasNextPage());
    assertThrows(TeamException.class, () ->
        tasks.board(author, team, List.of(new ColumnInput(IN_REVIEW, 1, cursor))));
    var more = tasks.board(author, team, List.of(new ColumnInput(TODO, 2, cursor))).columns().getFirst().cards();
    assertFalse(more.pageInfo().hasNextPage());
    assertEquals(expected, Set.of(first.nodes().getFirst().id(), more.nodes().getFirst().id(), more.nodes().getLast().id()));
    for (var sort : TaskSort.values()) for (var direction : Direction.values()) {
      var page = tasks.list(creator, team, sort, direction, 2, null);
      var last = tasks.list(creator, team, sort, direction, 2, page.pageInfo().endCursor());
      assertEquals(expected, Set.of(page.nodes().getFirst().id(), page.nodes().getLast().id(), last.nodes().getFirst().id()));
    }
  }

  @Test
  void sr22_commentsAndHistoryContinueAtTheCorrectScopeAndOrderingKey() {
    UUID task = create();
    UUID other = create();
    var one = tasks.comment(member, team, task, "One");
    var two = tasks.comment(author, team, task, "Two");
    db.update("UPDATE comments SET created_at='2025-01-01' WHERE task_id=?", task);
    var comments = tasks.comments(member, team, task, 1, null);
    String cursor = comments.pageInfo().endCursor();
    var more = tasks.comments(member, team, task, 1, cursor);
    assertEquals(Set.of(one.id(), two.id()), Set.of(comments.nodes().getFirst().id(), more.nodes().getFirst().id()));
    assertFalse(more.pageInfo().hasNextPage());
    assertThrows(TeamException.class, () -> tasks.comments(member, team, other, 1, cursor));
    tasks.move(creator, team, task, 0, IN_PROGRESS, null);
    tasks.move(creator, team, task, 1, IN_REVIEW, null);
    tasks.move(author, team, task, 2, IN_PROGRESS, "Fix the issue");
    var history = tasks.history(member, team, task, 1, null);
    assertEquals("Fix the issue", history.nodes().getFirst().reason());
    var rest = tasks.history(member, team, task, 2, history.pageInfo().endCursor());
    assertEquals(List.of(2, 1), rest.nodes().stream().map(t -> t.version()).toList());
    assertFalse(rest.pageInfo().hasNextPage());
    assertThrows(TeamException.class, () -> tasks.history(member, team, task, 2, cursor));
    for (String value : List.of("0", "-1", "3.14")) {
      assertThrows(TeamException.class, () -> tasks.history(member, team, task, 2, Page.encode("history:" + task, value)));
    }
    for (String value : List.of("no-delimiter", "broken|" + task, "0000-01-01T00:00:00Z|" + task,
        "+10000-01-01T00:00:00Z|" + task, "2025-01-01T00:00:00Z|1-2-3-4-5")) {
      String invalid = Page.encode("comments:" + task, value);
      assertEquals("INVALID_INPUT", assertThrows(TeamException.class,
          () -> tasks.comments(member, team, task, 1, invalid)).code());
    }
  }

  @Test
  void commentsReturnTheirOwnIdEvenWithClockSkew() {
    UUID task = create();
    db.update("""
        INSERT INTO comments(id, task_id, author_id, body, created_at)
        VALUES (?, ?, ?, 'Previous', now() + interval '1 minute')
        """, UUID.randomUUID(), task, member);
    var added = tasks.comment(author, team, task, "New");
    assertEquals("New", added.text());
    assertEquals(author, added.author().id());
  }

  @Test
  void boardPreparesTwoStatementsForEmptyAndEightyCardBoards() throws Exception {
    countBoardStatements(0);
    db.update("""
        INSERT INTO tasks(id,team_id,author_id,assignee_id,title,description,status,completed_at)
        SELECT gen_random_uuid(),?,?,?,'Card ' || i, '', state,
               CASE WHEN state='DONE' THEN now() END
        FROM generate_series(1,21) AS i CROSS JOIN unnest(ARRAY['TODO','IN_PROGRESS','IN_REVIEW','DONE']) AS state
        """, team, author, creator);
    countBoardStatements(80);
    db.update("UPDATE tasks SET completed_at=now()-interval '31 days' WHERE team_id=? AND status='DONE'", team);
    assertTrue(tasks.board(member, team, null).columns().getLast().cards().nodes().isEmpty());
    assertEquals(21, tasks.list(member, team, TaskSort.STATUS, Direction.DESC, 21, null)
        .nodes().stream().filter(c -> c.status() == DONE).count());
  }

  private void countBoardStatements(int size) throws Exception {
    try (var connection = spy(source.getConnection())) {
      TransactionSynchronizationManager.bindResource(source, new ConnectionHolder(connection));
      try {
        var result = tasks.board(author, team, null);
        assertEquals(size, result.columns().stream().mapToInt(c -> c.cards().nodes().size()).sum());
        verify(connection, times(2)).prepareStatement(anyString());
        verify(connection).prepareStatement(contains("team_members"));
        verify(connection).prepareStatement(contains("CROSS JOIN LATERAL"));
      } finally {
        TransactionSynchronizationManager.unbindResource(source);
      }
    }
  }

  private int count(String sql, UUID id) {
    return db.queryForObject(sql, Integer.class, id);
  }
}
