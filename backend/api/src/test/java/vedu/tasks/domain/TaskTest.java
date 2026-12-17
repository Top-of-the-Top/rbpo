package vedu.tasks.domain;

import static org.junit.jupiter.api.Assertions.*;
import static vedu.tasks.domain.Task.*;
import static vedu.tasks.domain.Task.Status.*;

import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class TaskTest {
  private static final UUID AUTHOR = UUID.randomUUID(), EXECUTOR = UUID.randomUUID();
  private static final UUID TEAM = UUID.randomUUID(), ID = UUID.randomUUID();
  private static final LocalDate DUE = LocalDate.of(2028, 1, 31);

  private Task task(Status status) {
    return new Task(ID, TEAM, AUTHOR, EXECUTOR, "Prepare", "", Priority.NORMAL, DUE, Recurrence.MONTHLY, status, 5);
  }

  record Scenario(String role, Status from, Status to) {}

  static Stream<Scenario> rolesAndTransitions() {
    return Stream.of("author", "executor", "member", "creator").flatMap(role ->
        Stream.of(Status.values()).flatMap(from -> Stream.of(Status.values()).map(to -> new Scenario(role, from, to))));
  }

  @ParameterizedTest
  @MethodSource("rolesAndTransitions")
  void sr02_sr03_sr07_fullTransitionMatrix(Scenario s) {
    UUID actor = switch (s.role) {
      case "author" -> AUTHOR;
      case "executor" -> EXECUTOR;
      default -> UUID.randomUUID();
    };
    boolean allowed = actor.equals(EXECUTOR) && ((s.from == TODO && s.to == IN_PROGRESS)
        || (s.from == IN_PROGRESS && s.to == IN_REVIEW))
        || actor.equals(AUTHOR) && s.from == IN_REVIEW && (s.to == DONE || s.to == IN_PROGRESS);
    Task task = task(s.from);
    assertEquals(allowed, task.allowedTransitions(actor).contains(s.to));
    if (allowed) {
      Task changed = task.move(actor, 5, s.to, s.from == IN_REVIEW && s.to == IN_PROGRESS ? "Fix" : null);
      assertEquals(s.to, changed.status());
      assertEquals(6, changed.version());
    } else {
      assertThrows(TaskException.class, () -> task.move(actor, 5, s.to, "Fix"));
    }
  }

  @Test
  void sr09_sr17_reworkRequiresReasonAndFreshVersion() {
    Task review = task(IN_REVIEW);
    assertEquals("REASON_REQUIRED", assertThrows(TaskException.class,
        () -> review.move(AUTHOR, 5, IN_PROGRESS, "   ")).code());
    assertEquals("STALE_VERSION", assertThrows(TaskException.class,
        () -> review.move(AUTHOR, 4, DONE, null)).code());
  }

  @Test
  void sr04_sr16_onlyAuthorCanAssignAnotherPersonBeforeWork() {
    UUID next = UUID.randomUUID();
    assertThrows(TaskException.class, () -> new Task(ID, TEAM, AUTHOR, AUTHOR,
        "Bad", "", Priority.NORMAL, DUE, Recurrence.NONE, TODO, 0));
    assertThrows(TaskException.class, () -> task(TODO).assign(AUTHOR, 5, AUTHOR));
    assertThrows(TaskException.class, () -> task(TODO).assign(EXECUTOR, 5, next));
    assertThrows(TaskException.class, () -> task(IN_PROGRESS).assign(AUTHOR, 5, next));
    assertEquals(next, task(TODO).assign(AUTHOR, 5, next).assigneeId());
  }

  @Test
  void sr09_validatesReasonsAndVersionEvenWhenRequestsBypassWebValidation() {
    Task review = task(IN_REVIEW);
    assertEquals("REASON_REQUIRED", assertThrows(TaskException.class,
        () -> review.move(AUTHOR, 5, IN_PROGRESS, null)).code());
    assertEquals("INVALID_INPUT", assertThrows(TaskException.class,
        () -> review.move(AUTHOR, 5, IN_PROGRESS, "contains\0null")).code());
    assertEquals("INVALID_INPUT", assertThrows(TaskException.class,
        () -> review.move(AUTHOR, 5, null, null)).code());
    assertEquals("INVALID_INPUT", assertThrows(TaskException.class,
        () -> task(TODO).assign(AUTHOR, -1, EXECUTOR)).code());
    assertEquals(IN_PROGRESS, review.move(AUTHOR, 5, IN_PROGRESS, "a".repeat(2000)).status());
  }

  @Test
  void sr16_newTasksAndEditsEnforceTheSameFieldLimits() {
    for (String title : java.util.Arrays.asList(null, " \n ", "x".repeat(201), "x\0y")) {
      assertThrows(TaskException.class, () -> task(TODO).edit(AUTHOR, 5, title, "", Priority.LOW, null, Recurrence.NONE));
    }
    for (String text : java.util.Arrays.asList(null, "x".repeat(10001), "x\0y")) {
      assertThrows(TaskException.class, () -> task(TODO).edit(AUTHOR, 5, "T", text, Priority.LOW, null, Recurrence.NONE));
    }
    assertThrows(TaskException.class, () -> task(TODO).edit(AUTHOR, 5, "T", "", null, null, Recurrence.NONE));
    assertThrows(TaskException.class, () -> task(TODO).edit(AUTHOR, 5, "T", "", Priority.LOW, null, null));
    assertThrows(TaskException.class, () -> task(TODO).assign(AUTHOR, 5, null));
    assertThrows(TaskException.class, () -> task(null));
    for (int year : new int[]{0, 10000}) {
      assertThrows(TaskException.class, () -> task(TODO).edit(AUTHOR, 5, "T", "", Priority.LOW,
          LocalDate.of(year, 1, 1), Recurrence.NONE));
    }
    var changed = task(TODO).edit(AUTHOR, 5, "x".repeat(200), "y".repeat(10000), Priority.LOW, null, Recurrence.NONE);
    assertEquals(6, changed.version());
    assertNull(changed.dueDate());
  }

  @Test
  void recurrenceAdvancesOnlyAfterAcceptanceAndStopsWhenDisabled() {
    assertThrows(TaskException.class, () -> task(IN_REVIEW).next());
    for (Recurrence period : Recurrence.values()) {
      var source = task(IN_REVIEW).edit(AUTHOR, 5, "T", "", Priority.LOW, DUE, period);
      var done = source.move(AUTHOR, 6, DONE, null);
      if (period == Recurrence.NONE) {
        assertThrows(TaskException.class, done::next);
      } else {
        var expected = switch (period) {
          case DAILY -> LocalDate.of(2028, 2, 1);
          case WEEKLY -> LocalDate.of(2028, 2, 7);
          case MONTHLY -> LocalDate.of(2028, 2, 29);
          default -> throw new AssertionError(period);
        };
        assertEquals(expected, done.next().dueDate());
      }
    }
  }

  @Test
  void recurringTaskRequiresDueDateAndUsesPreviousDeadline() {
    assertThrows(TaskException.class, () -> task(TODO).edit(AUTHOR, 5, "T", "", Priority.HIGH, null, Recurrence.DAILY));
    Task next = task(DONE).next();
    assertEquals(LocalDate.of(2028, 2, 29), next.dueDate());
    assertEquals(TODO, next.status());
    assertNotEquals(ID, next.id());
    assertEquals(0, next.version());
  }

  @Test
  void editingAndSubtasksStopOnCompletionButAuthorCanDelete() {
    Task done = task(DONE);
    assertThrows(TaskException.class, () -> done.edit(AUTHOR, 5, "T", "", Priority.HIGH, null, Recurrence.NONE));
    assertThrows(TaskException.class, () -> done.subtasks(EXECUTOR, 5, true));
    assertThrows(TaskException.class, () -> task(TODO).subtasks(EXECUTOR, 5, false));
    assertEquals(6, task(TODO).subtasks(EXECUTOR, 5, true).version());
    assertThrows(TaskException.class, () -> done.checkDelete(EXECUTOR, 5));
    assertDoesNotThrow(() -> done.checkDelete(AUTHOR, 5));
  }
}
