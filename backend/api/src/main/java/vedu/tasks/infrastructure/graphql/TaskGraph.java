package vedu.tasks.infrastructure.graphql;

import java.security.Principal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.graphql.data.method.annotation.*;
import org.springframework.stereotype.Controller;
import vedu.tasks.application.TaskService;
import vedu.tasks.application.dto.*;
import vedu.tasks.application.dto.Board.*;
import vedu.tasks.domain.Task.*;
import vedu.tasks.domain.TaskException;
import vedu.teams.application.TeamException;
import vedu.teams.application.dto.Page;

@Controller
public class TaskGraph {
  private final TaskService tasks;

  TaskGraph(TaskService tasks) { this.tasks = tasks; }

  public record CreateTaskInput(UUID teamId, String title, String description, UUID assigneeId, Priority priority,
                                String dueDate, Recurrence recurrence) {}
  public record MoveTaskInput(UUID teamId, UUID taskId, Status toStatus, int expectedVersion, String reason) {}
  public record ReassignTaskInput(UUID teamId, UUID taskId, UUID assigneeId, int expectedVersion) {}
  public record TaskError(String code, String field) {}
  public record TaskPayload(TaskCard task, TaskError error) {}

  @QueryMapping
  public Board board(Principal actor, @Argument UUID teamId, @Argument List<ColumnInput> columns) {
    return tasks.board(UUID.fromString(actor.getName()), teamId, columns);
  }

  @QueryMapping
  public TaskDetails task(Principal actor, @Argument UUID teamId, @Argument UUID taskId) {
    return tasks.details(UUID.fromString(actor.getName()), teamId, taskId);
  }

  @QueryMapping
  public Page<TaskCard> taskList(Principal actor, @Argument UUID teamId, @Argument TaskSort sort,
                                 @Argument Direction direction, @Argument int first, @Argument String after) {
    return tasks.list(UUID.fromString(actor.getName()), teamId, sort, direction, first, after);
  }

  @MutationMapping
  public TaskPayload createTask(Principal actor, @Argument CreateTaskInput input) {
    return mutation(() -> tasks.create(UUID.fromString(actor.getName()), input.teamId(), input.assigneeId(),
        input.title(), input.description(), input.priority(),
        input.dueDate() == null ? null : LocalDate.parse(input.dueDate()), input.recurrence()));
  }

  @MutationMapping
  public TaskPayload reassignTask(Principal actor, @Argument ReassignTaskInput input) {
    return mutation(() -> tasks.assign(UUID.fromString(actor.getName()), input.teamId(), input.taskId(),
        input.expectedVersion(), input.assigneeId()));
  }

  @MutationMapping
  public TaskPayload moveTask(Principal actor, @Argument MoveTaskInput input) {
    return mutation(() -> tasks.move(UUID.fromString(actor.getName()), input.teamId(), input.taskId(),
        input.expectedVersion(), input.toStatus(), input.reason()));
  }

  private TaskPayload mutation(Supplier<TaskCard> action) {
    try {
      return new TaskPayload(action.get(), null);
    } catch (TeamException | TaskException e) {
      return new TaskPayload(null, new TaskError(e.getMessage(), null));
    } catch (DateTimeParseException e) {
      return new TaskPayload(null, new TaskError("INVALID_INPUT", "dueDate"));
    }
  }
}
