package vedu.tasks.domain;

import static vedu.tasks.domain.Task.Status.*;
import static vedu.tasks.domain.TaskException.require;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record Task(UUID id, UUID teamId, UUID authorId, UUID assigneeId, String title, String description,
                   Priority priority, LocalDate dueDate, Recurrence recurrence, Status status, int version) {
  public enum Status { TODO, IN_PROGRESS, IN_REVIEW, DONE }
  public enum Priority { LOW, NORMAL, HIGH }
  public enum Recurrence { NONE, DAILY, WEEKLY, MONTHLY }
  public enum Action { EDIT, DELETE, REASSIGN, MANAGE_SUBTASKS, TOGGLE_SUBTASK, COMMENT, ATTACH }

  public Task {
    require(assigneeId != null && !authorId.equals(assigneeId), "INVALID_ASSIGNEE");
    title = text(title, 200);
    require(description != null && description.length() <= 10000 && !description.contains("\0"), "INVALID_INPUT");
    require(priority != null && recurrence != null && status != null, "INVALID_INPUT");
    require(dueDate != null || recurrence == Recurrence.NONE, "INVALID_INPUT");
    require(dueDate == null || dueDate.getYear() > 0 && dueDate.getYear() < 10000, "INVALID_INPUT");
  }

  public static String text(String value, int maxLength) {
    require(value != null && !value.isBlank() && value.length() <= maxLength && !value.contains("\0"), "INVALID_INPUT");
    return value.strip();
  }

  public List<Action> allowedActions(UUID actor) {
    var actions = new ArrayList<Action>();
    actions.add(Action.COMMENT);
    if (authorId.equals(actor)) {
      actions.add(Action.DELETE);
      if (status == TODO) actions.add(Action.REASSIGN);
      if (status != DONE) actions.addAll(List.of(Action.EDIT, Action.MANAGE_SUBTASKS));
    }
    if (status != DONE && (authorId.equals(actor) || assigneeId.equals(actor))) {
      actions.addAll(List.of(Action.TOGGLE_SUBTASK, Action.ATTACH));
    }
    return List.copyOf(actions);
  }

  public List<Status> allowedTransitions(UUID actor) {
    return switch (status) {
      case TODO -> assigneeId.equals(actor) ? List.of(IN_PROGRESS) : List.of();
      case IN_PROGRESS -> assigneeId.equals(actor) ? List.of(IN_REVIEW) : List.of();
      case IN_REVIEW -> authorId.equals(actor) ? List.of(DONE, IN_PROGRESS) : List.of();
      case DONE -> List.of();
    };
  }

  public Task move(UUID actor, int expected, Status to, String reason) {
    require(authorId.equals(actor) || assigneeId.equals(actor), "FORBIDDEN_ACTION");
    checkVersion(expected);
    List<Status> allowed = allowedTransitions(actor);
    require(status == DONE || !allowed.isEmpty(), "FORBIDDEN_ACTION");
    require(to != null && (reason == null || reason.length() <= 2000 && !reason.contains("\0")), "INVALID_INPUT");
    require(allowed.contains(to), "INVALID_TRANSITION");
    if (status == IN_REVIEW && to == IN_PROGRESS) {
      require(reason != null && !reason.isBlank(), "REASON_REQUIRED");
    }
    return revised(assigneeId, to);
  }

  public Task edit(UUID actor, int expected, String title, String description, Priority priority,
                   LocalDate dueDate, Recurrence recurrence) {
    checkDelete(actor, expected);
    require(status != DONE, "TASK_CLOSED");
    return new Task(id, teamId, authorId, assigneeId, title, description, priority, dueDate, recurrence, status, version + 1);
  }

  public Task assign(UUID actor, int expected, UUID next) {
    checkDelete(actor, expected);
    require(status == TODO, "INVALID_TRANSITION");
    return revised(next, status);
  }

  public Task subtasks(UUID actor, int expected, boolean toggleOnly) {
    require(authorId.equals(actor) || toggleOnly && assigneeId.equals(actor), "FORBIDDEN_ACTION");
    checkVersion(expected);
    require(status != DONE, "TASK_CLOSED");
    return revised(assigneeId, status);
  }

  public void checkDelete(UUID actor, int expected) {
    require(authorId.equals(actor), "FORBIDDEN_ACTION");
    checkVersion(expected);
  }

  public Task next() {
    require(status == DONE && recurrence != Recurrence.NONE, "INVALID_TRANSITION");
    LocalDate nextDue = switch (recurrence) {
      case DAILY -> dueDate.plusDays(1);
      case WEEKLY -> dueDate.plusWeeks(1);
      case MONTHLY -> dueDate.plusMonths(1);
      case NONE -> throw new IllegalStateException();
    };
    return new Task(UUID.randomUUID(), teamId, authorId, assigneeId, title, description, priority, nextDue,
        recurrence, TODO, 0);
  }

  private void checkVersion(int expected) {
    require(expected >= 0, "INVALID_INPUT");
    require(version == expected, "STALE_VERSION");
  }

  private Task revised(UUID assignee, Status next) {
    return new Task(id, teamId, authorId, assignee, title, description, priority, dueDate, recurrence, next, version + 1);
  }
}
