package vedu.tasks.infrastructure.persistence;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vedu.tasks.application.dto.*;
import vedu.tasks.application.dto.Board.*;
import vedu.tasks.application.dto.TaskDetails.*;
import vedu.tasks.application.ports.TaskReader;
import vedu.tasks.domain.Task.*;
import vedu.tasks.domain.TaskException;
import vedu.teams.application.TeamException;
import vedu.teams.application.dto.Page;
import vedu.teams.application.dto.UserSummary;

@Repository
class JdbcTaskReader implements TaskReader {
  private static final String CARD = """
      t.id,t.title,t.status,t.version,t.priority,t.due_date,t.created_at,
      u.id AS assigned_id,u.username AS assigned_name,u.display_name AS assigned_display,
      a.id AS author_id,a.username AS author_name,a.display_name AS author_display,
      (SELECT count(*) FROM subtasks s WHERE s.task_id=t.id) AS children,
      (SELECT count(*) FROM subtasks s WHERE s.task_id=t.id AND s.done) AS completed,
      EXISTS (SELECT 1 FROM comments c WHERE c.task_id=t.id) AS comments,
      EXISTS (SELECT 1 FROM attachments f WHERE f.task_id=t.id AND f.state='READY') AS attachments
      """;
  private static final String PEOPLE = " JOIN users u ON u.id=t.assignee_id JOIN users a ON a.id=t.author_id ";
  private final JdbcTemplate db;

  private final int completedDays;

  JdbcTaskReader(JdbcTemplate db, @Value("${board.completed-days:30}") int completedDays) {
    if (completedDays < 1) throw new IllegalArgumentException("Invalid board.completed-days");
    this.db = db;
    this.completedDays = completedDays;
  }

  public TaskCard card(UUID team, UUID task) {
    return db.query("SELECT " + CARD + " FROM tasks t " + PEOPLE +
        " WHERE t.team_id=? AND t.id=? AND t.deleted_at IS NULL", (r, i) -> readCard(r),
        team, task).stream().findFirst().orElseThrow(() -> new TaskException("NOT_FOUND"));
  }

  private static TaskCard readCard(ResultSet r) throws SQLException {
    LocalDate due = r.getObject("due_date", LocalDate.class);
    Status status = Status.valueOf(r.getString("status"));
    boolean overdue = status != Status.DONE && due != null && due.isBefore(LocalDate.now(ZoneOffset.UTC));
    return new TaskCard(r.getObject("id", UUID.class), r.getString("title"), status, r.getInt("version"),
        user(r, "assigned"), user(r, "author"), Priority.valueOf(r.getString("priority")), due, overdue,
        r.getInt("children"), r.getInt("completed"), r.getBoolean("comments"), r.getBoolean("attachments"));
  }

  private static UserSummary user(ResultSet r, String prefix) throws SQLException {
    return new UserSummary(r.getObject(prefix + "_id", UUID.class), r.getString(prefix + "_name"),
        r.getString(prefix + "_display"));
  }

  private record Position(String value, UUID id) {
    static Position parse(String scope, String after) {
      if (after == null) return new Position(null, null);
      String key = Page.decode(scope, after);
      try {
        int split = key.lastIndexOf('|');
        if (split < 0) throw new IllegalArgumentException();
        return new Position(key.substring(0, split), UUID.fromString(key.substring(split + 1)));
      } catch (IllegalArgumentException ex) {
        throw new TeamException("INVALID_INPUT");
      }
    }

    Timestamp timestamp() {
      if (value == null) return null;
      try {
        Instant instant = Instant.parse(value);
        int year = instant.atOffset(ZoneOffset.UTC).getYear();
        if (year < 1 || year > 9999) throw new DateTimeException("Invalid year");
        return Timestamp.from(instant);
      } catch (DateTimeException ex) {
        throw new TeamException("INVALID_INPUT");
      }
    }
  }

  private static String scope(UUID team, Status status) {
    return "board:" + team + ":" + status;
  }

  public Board board(UUID team, List<ColumnInput> columns) {
    var args = new ArrayList<>();
    var groups = new EnumMap<Status, List<TaskCard>>(Status.class);
    var keys = new HashMap<UUID, String>();
    for (var c : columns) {
      var cursor = Position.parse(scope(team, c.status()), c.after());
      groups.put(c.status(), new ArrayList<>());
      args.add(c.status().name());
      args.add(c.first() + 1);
      args.add(cursor.timestamp());
      args.add(cursor.id());
    }
    args.add(team);
    args.add(completedDays);
    String values = String.join(",", Collections.nCopies(columns.size(), "(?::text,?::int,?::timestamptz,?::uuid)"));
    String sql = """
        SELECT %s
        FROM (VALUES %s) AS col(status,lim,stamp,last_id)
        CROSS JOIN LATERAL (
          SELECT id,title,status,version,priority,due_date,created_at,author_id,assignee_id
          FROM tasks WHERE team_id=? AND status=col.status AND deleted_at IS NULL
            AND (col.status <> 'DONE' OR completed_at >= now() - make_interval(days => ?))
            AND (created_at,id) < (COALESCE(col.stamp, 'infinity'::timestamptz), col.last_id)
          ORDER BY created_at DESC,id DESC LIMIT col.lim
        ) t %s ORDER BY t.created_at DESC,t.id DESC
        """.formatted(CARD, values, PEOPLE);
    db.query(sql, r -> {
      TaskCard card = readCard(r);
      groups.get(card.status()).add(card);
      keys.put(card.id(), r.getTimestamp("created_at").toInstant() + "|" + card.id());
    }, args.toArray());
    return new Board(team, columns.stream().map(c -> new Column(c.status(),
        Page.of(groups.get(c.status()), c.first(), scope(team, c.status()), t -> keys.get(t.id())))).toList());
  }

  public Page<TaskCard> list(UUID team, TaskSort sort, Direction direction, int first, String after) {
    String scope = "list:" + team + ":" + sort + ":" + direction;
    var cursor = Position.parse(scope, after);
    String order = direction == Direction.ASC ? "ASC" : "DESC";
    String compare = direction == Direction.ASC ? ">" : "<";
    String key = switch (sort) {
      case TITLE -> "t.title";
      case STATUS -> "CASE t.status WHEN 'TODO' THEN '1' WHEN 'IN_PROGRESS' THEN '2' WHEN 'IN_REVIEW' THEN '3' ELSE '4' END";
      case PRIORITY -> "CASE t.priority WHEN 'LOW' THEN '1' WHEN 'NORMAL' THEN '2' ELSE '3' END";
      case ASSIGNEE -> "u.username";
      case AUTHOR -> "a.username";
      case DUE_DATE -> "coalesce(to_char(t.due_date,'YYYYMMDD'),'99999999')";
      case CREATED -> "to_char(t.created_at AT TIME ZONE 'UTC','YYYYMMDDHH24MISSUS')";
    };
    String sql = """
        SELECT %s, %s AS sort_key FROM tasks t %s
        WHERE t.team_id=? AND t.deleted_at IS NULL AND (?::text IS NULL OR (%s,t.id) %s (?,?))
        ORDER BY sort_key %s, t.id %s LIMIT ?
        """.formatted(CARD, key, PEOPLE, key, compare, order, order);
    var keys = new HashMap<UUID, String>();
    var rows = db.query(sql, (r, i) -> {
      var card = readCard(r);
      keys.put(card.id(), r.getString("sort_key") + "|" + card.id());
      return card;
    }, team, cursor.value(), cursor.value(), cursor.id(), first + 1);
    return Page.of(rows, first, scope, t -> keys.get(t.id()));
  }

  public List<Subtask> children(UUID task) {
    return db.query("SELECT id,title,done FROM subtasks WHERE task_id=? ORDER BY position",
        (r, i) -> new Subtask(r.getObject(1, UUID.class), r.getString(2), r.getBoolean(3)), task);
  }

  private static final String COMMENT = """
        SELECT c.id,c.body,c.created_at,u.id AS author_id,u.username AS author_name,u.display_name AS author_display,
          ARRAY(SELECT user_id FROM comment_mentions WHERE comment_id=c.id ORDER BY user_id) AS mentions
        FROM comments c JOIN users u ON u.id=c.author_id WHERE task_id=?
        """;

  private static Comment readComment(ResultSet r, int index) throws SQLException {
    return new Comment(r.getObject(1, UUID.class), user(r, "author"), r.getString(2),
        r.getTimestamp(3).toInstant(), Arrays.asList((UUID[]) r.getArray("mentions").getArray()));
  }

  public Comment comment(UUID task, UUID id) {
    return db.queryForObject(COMMENT + " AND c.id=?", JdbcTaskReader::readComment, task, id);
  }

  public Page<Comment> comments(UUID task, int first, String after) {
    String scope = "comments:" + task;
    var cursor = Position.parse(scope, after);
    var rows = db.query(COMMENT + """
          AND (c.created_at,c.id)<(coalesce(?::timestamptz,'infinity'),?::uuid)
        ORDER BY c.created_at DESC,c.id DESC LIMIT ?
        """, JdbcTaskReader::readComment, task, cursor.timestamp(), cursor.id(), first + 1);
    return Page.of(rows, first, scope, c -> c.createdAt() + "|" + c.id());
  }

  public Page<Transition> history(UUID task, int first, String after) {
    String scope = "history:" + task;
    int before = Integer.MAX_VALUE;
    if (after != null) {
      try {
        before = Integer.parseInt(Page.decode(scope, after));
        if (before < 1) throw new NumberFormatException();
      } catch (NumberFormatException ex) {
        throw new TeamException("INVALID_INPUT");
      }
    }
    var rows = db.query("""
        SELECT h.version,h.from_status,h.to_status,h.reason,h.occurred_at,
               u.id AS actor_id,u.username AS actor_name,u.display_name AS actor_display
        FROM task_transitions h JOIN users u ON u.id=h.actor_id WHERE h.task_id=? AND h.version<?
        ORDER BY h.version DESC LIMIT ?
        """, (r, i) -> new Transition(r.getInt(1), user(r, "actor"), Status.valueOf(r.getString(2)),
        Status.valueOf(r.getString(3)), r.getString(4), r.getTimestamp(5).toInstant()), task, before, first + 1);
    return Page.of(rows, first, scope, t -> String.valueOf(t.version()));
  }
}
