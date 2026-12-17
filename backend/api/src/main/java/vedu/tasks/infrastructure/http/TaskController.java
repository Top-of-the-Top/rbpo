package vedu.tasks.infrastructure.http;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import vedu.teams.application.dto.*;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import vedu.tasks.application.TaskService;
import vedu.tasks.application.dto.*;
import vedu.tasks.application.dto.Board.*;
import vedu.tasks.domain.Task.*;
import vedu.tasks.domain.TaskException;

@RestController
@RequestMapping("/api/teams/{teamId}")
@Tag(name = "Задачи и доска")
class TaskController {
  private final TaskService tasks;

  TaskController(TaskService tasks) { this.tasks = tasks; }

  private UUID actor(Principal principal) { return UUID.fromString(principal.getName()); }

  record CreateTask(@NotBlank @Size(max = 200) String title, @NotNull @Size(max = 10000) String description,
                    @NotNull UUID assigneeId, Priority priority, LocalDate dueDate, Recurrence recurrence) {}
  record EditTask(@NotBlank @Size(max = 200) String title, @NotNull @Size(max = 10000) String description,
                  @NotNull Priority priority, LocalDate dueDate, @NotNull Recurrence recurrence,
                  @NotNull @PositiveOrZero Integer expectedVersion) {}
  record Assignment(@NotNull UUID assigneeId, @NotNull @PositiveOrZero Integer expectedVersion) {}
  record Repeat(@NotNull Recurrence recurrence, @NotNull @PositiveOrZero Integer expectedVersion) {}
  record MoveTask(@NotNull Status toStatus, @NotNull @PositiveOrZero Integer expectedVersion,
                  @Size(max = 2000) String reason) {}

  @GetMapping("/board")
  @Operation(summary = "Открыть доску или догрузить колонку", description = "Четыре колонки, до 50 карточек в каждой. "
      + "Для догрузки передайте status и after. Завершённые более 30 дней назад задачи доступны в списке.")
  Board board(Principal principal, @PathVariable UUID teamId, @RequestParam(required = false) Status status,
              @RequestParam(defaultValue = "20") @Min(1) @Max(50) int first,
              @RequestParam(required = false) String after) {
    if (status == null && after != null) throw new TaskException("INVALID_INPUT");
    var columns = status == null
        ? Arrays.stream(Status.values()).map(s -> new ColumnInput(s, first, null)).toList()
        : List.of(new ColumnInput(status, first, after));
    return tasks.board(actor(principal), teamId, columns);
  }

  @GetMapping("/tasks")
  @Operation(summary = "Получить список задач со стабильной сортировкой")
  Page<TaskCard> taskList(Principal principal, @PathVariable UUID teamId,
                          @RequestParam(defaultValue = "CREATED") TaskSort sort,
                          @RequestParam(defaultValue = "DESC") Direction direction,
                          @RequestParam(defaultValue = "20") @Min(1) @Max(50) int first,
                          @RequestParam(required = false) String after) {
    return tasks.list(actor(principal), teamId, sort, direction, first, after);
  }

  @GetMapping("/tasks/{taskId}")
  @Operation(summary = "Получить карточку, доступные переходы и первые страницы комментариев и истории")
  TaskDetails task(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId) {
    return tasks.details(actor(principal), teamId, taskId);
  }

  @PostMapping("/tasks")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Создать задачу в TODO", description = "Исполнитель — другой участник команды. "
      + "По умолчанию приоритет NORMAL, повторение NONE. Для повторения обязателен срок.")
  TaskCard createTask(Principal principal, @PathVariable UUID teamId, @RequestBody @Valid CreateTask input) {
    return tasks.create(actor(principal), teamId, input.assigneeId(), input.title(), input.description(),
        input.priority(), input.dueDate(), input.recurrence());
  }

  @PutMapping("/tasks/{taskId}")
  @Operation(summary = "Изменить содержание задачи", description = "Только автор до завершения. Версию берите из карточки.")
  TaskCard editTask(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                    @RequestBody @Valid EditTask input) {
    return tasks.edit(actor(principal), teamId, taskId, input.expectedVersion(), input.title(), input.description(),
        input.priority(), input.dueDate(), input.recurrence());
  }

  @PutMapping("/tasks/{taskId}/assignee")
  @Operation(summary = "Переназначить исполнителя", description = "Только автор в статусе TODO.")
  TaskCard reassignTask(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                        @RequestBody @Valid Assignment input) {
    return tasks.assign(actor(principal), teamId, taskId, input.expectedVersion(), input.assigneeId());
  }

  @PutMapping("/tasks/{taskId}/recurrence")
  @Operation(summary = "Настроить повторение задачи", description = "Только автор. "
      + "После приёмки создаётся ровно одна копия со сроком от предыдущей даты.")
  TaskCard recurrence(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                      @RequestBody @Valid Repeat input) {
    return tasks.repeat(actor(principal), teamId, taskId, input.expectedVersion(), input.recurrence());
  }

  @DeleteMapping("/tasks/{taskId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Удалить задачу", description = "Только автор. История сохраняется, вложения становятся недоступными.")
  void deleteTask(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                  @RequestParam @PositiveOrZero int expectedVersion) {
    tasks.delete(actor(principal), teamId, taskId, expectedVersion);
  }

  @PostMapping("/tasks/{taskId}/transitions")
  @Operation(summary = "Перевести задачу в другой статус", description = "Исполнитель переводит TODO в IN_PROGRESS "
      + "и IN_PROGRESS в IN_REVIEW. Автор переводит IN_REVIEW в DONE или в IN_PROGRESS с обязательной причиной.")
  TaskCard moveTask(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                    @RequestBody @Valid MoveTask input) {
    return tasks.move(actor(principal), teamId, taskId, input.expectedVersion(), input.toStatus(), input.reason());
  }

  @GetMapping("/tasks/{taskId}/history")
  @Operation(summary = "Получить историю переходов с причинами возвратов, начиная с последнего")
  Page<TaskDetails.Transition> history(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                                       @RequestParam(defaultValue = "20") @Min(1) @Max(50) int first,
                                       @RequestParam(required = false) String after) {
    return tasks.history(actor(principal), teamId, taskId, first, after);
  }
}
