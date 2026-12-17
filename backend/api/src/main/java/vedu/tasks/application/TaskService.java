package vedu.tasks.application;

import static vedu.tasks.domain.TaskException.require;

import java.time.LocalDate;
import java.util.*;
import java.util.function.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import vedu.tasks.application.dto.*;
import vedu.tasks.application.dto.Board.*;
import vedu.tasks.application.dto.TaskDetails.*;
import vedu.tasks.application.ports.*;
import vedu.tasks.domain.Task;
import vedu.tasks.domain.Task.*;
import vedu.tasks.domain.TaskException;
import vedu.teams.application.TeamService;
import vedu.teams.application.dto.Page;
import vedu.teams.application.ports.*;

public final class TaskService {
  private static final Pattern MENTION = Pattern.compile("(?<![\\w.-])@([a-zA-Z0-9._-]{3,50})(?![\\w.-])");
  private final TeamService teams;
  private final TaskStore store;
  private final TaskReader reader;
  private final AssignmentOutbox outbox;
  private final Changes changes;
  private final Transactions tx;

  public TaskService(TeamService teams, TaskStore store, TaskReader reader, AssignmentOutbox outbox,
                     Changes changes, Transactions tx) {
    this.teams = teams;
    this.store = store;
    this.reader = reader;
    this.outbox = outbox;
    this.changes = changes;
    this.tx = tx;
  }

  private <T> T inTeam(UUID actor, UUID team, Supplier<T> action) {
    return tx.run(() -> {
      teams.requireMember(actor, team);
      return action.get();
    });
  }

  private <T> T withTask(UUID actor, UUID team, UUID task, boolean write, Function<Task, T> action) {
    return inTeam(actor, team, () ->
        action.apply(store.get(team, task, write).orElseThrow(() -> new TaskException("NOT_FOUND"))));
  }

  public Board board(UUID actor, UUID team, List<ColumnInput> requested) {
    return inTeam(actor, team, () -> {
      var columns = requested == null
          ? Arrays.stream(Status.values()).map(s -> new ColumnInput(s, 20, null)).toList() : requested;
      require(!columns.isEmpty() && columns.size() <= Status.values().length, "INVALID_INPUT");
      var unique = EnumSet.noneOf(Status.class);
      for (var c : columns) {
        require(c != null && c.status() != null && unique.add(c.status()), "INVALID_INPUT");
        Page.checkSize(c.first());
      }
      return reader.board(team, columns);
    });
  }

  public Page<TaskCard> list(UUID actor, UUID team, TaskSort sort, Direction direction, int first, String after) {
    return inTeam(actor, team, () -> {
      Page.checkSize(first);
      return reader.list(team, sort, direction, first, after);
    });
  }

  public TaskDetails details(UUID actor, UUID team, UUID task) {
    return withTask(actor, team, task, false, t -> new TaskDetails(team, reader.card(team, task),
        t.description(), t.recurrence(), t.allowedTransitions(actor), t.allowedActions(actor), reader.children(task),
        reader.comments(task, 20, null), reader.history(task, 20, null)));
  }

  public Page<Comment> comments(UUID actor, UUID team, UUID task, int first, String after) {
    return withTask(actor, team, task, false, t -> {
      Page.checkSize(first);
      return reader.comments(task, first, after);
    });
  }

  public Page<Transition> history(UUID actor, UUID team, UUID task, int first, String after) {
    return withTask(actor, team, task, false, t -> {
      Page.checkSize(first);
      return reader.history(task, first, after);
    });
  }

  public TaskCard create(UUID actor, UUID team, UUID assignee, String title, String description,
                         Priority priority, LocalDate dueDate, Recurrence recurrence) {
    return inTeam(actor, team, () -> {
      Task task = new Task(UUID.randomUUID(), team, actor, assignee, title, description,
          priority == null ? Priority.NORMAL : priority, dueDate,
          recurrence == null ? Recurrence.NONE : recurrence, Status.TODO, 0);
      require(teams.member(assignee, team), "INVALID_ASSIGNEE");
      insert(actor, task, null);
      return reader.card(team, task.id());
    });
  }

  private void insert(UUID actor, Task task, UUID previous) {
    store.insert(task, previous);
    if (previous != null) {
      var children = reader.children(previous).stream().map(s -> new Subtask(UUID.randomUUID(), s.title(), false)).toList();
      store.replaceChildren(task.id(), children);
    }
    outbox.assigned(task.teamId(), task.id(), task.assigneeId());
    changes.record(actor, task.teamId(), task.id(), "TASK_CREATED", task.id());
  }

  public TaskCard edit(UUID actor, UUID team, UUID task, int version, String title, String description,
                       Priority priority, LocalDate dueDate, Recurrence recurrence) {
    return withTask(actor, team, task, true, t ->
        save(actor, t.edit(actor, version, title, description, priority, dueDate, recurrence), "TASK_UPDATED"));
  }

  public TaskCard repeat(UUID actor, UUID team, UUID task, int version, Recurrence recurrence) {
    return withTask(actor, team, task, true, t ->
        save(actor, t.edit(actor, version, t.title(), t.description(), t.priority(), t.dueDate(), recurrence), "RECURRENCE_SET"));
  }

  public TaskCard assign(UUID actor, UUID team, UUID task, int version, UUID next) {
    return withTask(actor, team, task, true, t -> {
      var changed = t.assign(actor, version, next);
      require(teams.member(next, team), "INVALID_ASSIGNEE");
      var result = save(actor, changed, "TASK_ASSIGNED");
      if (!next.equals(t.assigneeId())) outbox.assigned(team, task, next);
      return result;
    });
  }

  public TaskCard move(UUID actor, UUID team, UUID task, int version, Status target, String reason) {
    return withTask(actor, team, task, true, t -> {
      Task moved = t.move(actor, version, target, reason);
      TaskCard card = save(actor, moved, "TASK_" + target);
      boolean rework = t.status() == Status.IN_REVIEW && target == Status.IN_PROGRESS;
      store.transition(t, moved, actor, rework ? reason.strip() : null);
      if (target == Status.DONE && moved.recurrence() != Recurrence.NONE) insert(actor, moved.next(), task);
      return card;
    });
  }

  private TaskCard save(UUID actor, Task task, String action) {
    store.save(task);
    changes.record(actor, task.teamId(), task.id(), action, task.id());
    return reader.card(task.teamId(), task.id());
  }

  public void delete(UUID actor, UUID team, UUID task, int version) {
    withTask(actor, team, task, true, t -> {
      t.checkDelete(actor, version);
      store.delete(task);
      changes.record(actor, team, task, "TASK_DELETED", task);
      return null;
    });
  }

  public List<Subtask> children(UUID actor, UUID team, UUID task) {
    return withTask(actor, team, task, false, t -> reader.children(task));
  }

  public TaskCard addChild(UUID actor, UUID team, UUID task, int version, String title) {
    return changeChildren(actor, team, task, version, false, list -> {
      require(list.size() < 100, "INVALID_INPUT");
      list.add(new Subtask(UUID.randomUUID(), Task.text(title, 200), false));
    });
  }

  public TaskCard rename(UUID actor, UUID team, UUID task, int version, UUID id, String title) {
    return changeChildren(actor, team, task, version, false, list -> {
      int i = index(list, id);
      list.set(i, new Subtask(id, Task.text(title, 200), list.get(i).done()));
    });
  }

  public TaskCard removeChild(UUID actor, UUID team, UUID task, int version, UUID id) {
    return changeChildren(actor, team, task, version, false, list -> list.remove(index(list, id)));
  }

  public TaskCard toggle(UUID actor, UUID team, UUID task, int version, UUID id, boolean done) {
    return changeChildren(actor, team, task, version, true, list -> {
      int i = index(list, id);
      list.set(i, new Subtask(id, list.get(i).title(), done));
    });
  }

  public TaskCard reorder(UUID actor, UUID team, UUID task, int version, List<UUID> ids) {
    return changeChildren(actor, team, task, version, false, list -> {
      require(ids != null && ids.size() == list.size() && new HashSet<>(ids).size() == list.size(), "INVALID_INPUT");
      var ordered = ids.stream().map(id -> list.get(index(list, id))).toList();
      list.clear();
      list.addAll(ordered);
    });
  }

  private int index(List<Subtask> list, UUID id) {
    for (int i = 0; i < list.size(); i++) if (list.get(i).id().equals(id)) return i;
    throw new TaskException("NOT_FOUND");
  }

  private TaskCard changeChildren(UUID actor, UUID team, UUID task, int version, boolean toggle, Consumer<List<Subtask>> change) {
    return withTask(actor, team, task, true, t -> {
      var updated = t.subtasks(actor, version, toggle);
      var children = new ArrayList<>(reader.children(task));
      change.accept(children);
      store.replaceChildren(task, children);
      return save(actor, updated, "SUBTASKS_UPDATED");
    });
  }

  public Comment comment(UUID actor, UUID team, UUID task, String body) {
    return withTask(actor, team, task, true, t -> {
      String text = Task.text(body, 4000);
      var names = MENTION.matcher(text).results().map(m -> m.group(1)).collect(Collectors.toSet());
      UUID id = UUID.randomUUID();
      store.addComment(task, team, actor, id, text, names);
      changes.record(actor, team, task, "COMMENT_CREATED", id);
      return reader.comment(task, id);
    });
  }

  public void removeComment(UUID actor, UUID team, UUID task, UUID comment) {
    withTask(actor, team, task, true, t -> {
      UUID owner = store.commentOwner(task, comment).orElseThrow(() -> new TaskException("NOT_FOUND"));
      require(owner.equals(actor), "FORBIDDEN_ACTION");
      store.deleteComment(task, comment);
      changes.record(actor, team, task, "COMMENT_DELETED", comment);
      return null;
    });
  }
}
