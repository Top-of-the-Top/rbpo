package vedu.tasks.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static vedu.tasks.domain.Task.*;
import static vedu.tasks.domain.Task.Status.*;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vedu.tasks.application.dto.Board.ColumnInput;
import vedu.tasks.application.dto.TaskDetails.*;
import vedu.tasks.application.ports.*;
import vedu.tasks.domain.Task;
import vedu.tasks.domain.TaskException;
import vedu.teams.application.TeamException;
import vedu.teams.application.TeamService;
import vedu.teams.application.ports.*;

class TaskServiceTest {
  private final UUID actor = UUID.randomUUID(), team = UUID.randomUUID(), task = UUID.randomUUID(), other = UUID.randomUUID();
  private final Task original = new Task(task, team, actor, other, "Title", "", Priority.NORMAL, null, Recurrence.NONE, TODO, 0);
  private final TeamService teams = mock(TeamService.class);
  private final TaskStore store = mock(TaskStore.class);
  private final TaskReader reader = mock(TaskReader.class);
  private final AssignmentOutbox outbox = mock(AssignmentOutbox.class);
  private final TaskService service = new TaskService(teams, store, reader, outbox, mock(Changes.class),
      new Transactions() {
        public <T> T run(java.util.function.Supplier<T> action) { return action.get(); }
      });

  @Test
  void sr01_membershipCheckedBeforeAnyQuery() {
    doThrow(new TeamException("NOT_FOUND")).when(teams).requireMember(actor, team);
    assertThrows(TeamException.class, () -> service.board(actor, team, null));
    assertThrows(TeamException.class, () -> service.details(actor, team, task));
    assertThrows(TeamException.class, () -> service.move(actor, team, task, 0, IN_PROGRESS, null));
    verifyNoInteractions(reader, store);
  }

  @Test
  void sr16_assignmentValidatesMembershipAndCallsOutboxOnSuccessOnly() {
    when(store.get(team, task, true)).thenReturn(Optional.of(original));
    UUID next = UUID.randomUUID();
    assertThrows(TaskException.class, () -> service.assign(actor, team, task, 0, next));
    verifyNoInteractions(outbox);
    when(teams.member(next, team)).thenReturn(true);
    service.assign(actor, team, task, 0, next);
    verify(outbox).assigned(team, task, next);
  }

  @Test
  void sr19_subtaskFromAnotherTaskCannotBeEdited() {
    when(store.get(team, task, true)).thenReturn(Optional.of(original));
    var child = new Subtask(UUID.randomUUID(), "child", false);
    when(reader.children(task)).thenReturn(List.of(child));
    assertThrows(TaskException.class, () -> service.toggle(actor, team, task, 0, UUID.randomUUID(), true));
    service.toggle(actor, team, task, 0, child.id(), true);
    verify(store).replaceChildren(task, List.of(new Subtask(child.id(), "child", true)));
  }

  @Test
  void boardRejectsInvalidPageSizesAndDuplicateStatuses() {
    var column = new ColumnInput(TODO, 10, null);
    assertThrows(TaskException.class, () -> service.board(actor, team, List.of(column, column)));
    assertThrows(TeamException.class, () -> service.board(actor, team, List.of(new ColumnInput(TODO, 51, null))));
    verifyNoInteractions(reader);
    service.board(actor, team, List.of(column));
    verify(reader).board(team, List.of(column));
  }
}
