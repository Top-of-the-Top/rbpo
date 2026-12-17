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
import java.util.List;
import vedu.tasks.application.TaskService;
import vedu.tasks.application.dto.TaskCard;
import vedu.tasks.application.dto.TaskDetails.*;

@RestController
@RequestMapping("/api/teams/{teamId}/tasks/{taskId}")
@Tag(name = "Подзадачи и комментарии")
class TaskWorkController {
  private final TaskService tasks;

  TaskWorkController(TaskService tasks) { this.tasks = tasks; }

  private UUID actor(Principal principal) { return UUID.fromString(principal.getName()); }

  record ChildTitle(@NotBlank @Size(max = 200) String title, @NotNull @PositiveOrZero Integer expectedVersion) {}
  record ChildOrder(@NotNull @Size(max = 100) List<@NotNull UUID> ids, @NotNull @PositiveOrZero Integer expectedVersion) {}
  record Completion(@NotNull Boolean done, @NotNull @PositiveOrZero Integer expectedVersion) {}
  record CommentText(@NotBlank @Size(max = 4000) String text) {}

  @GetMapping("/subtasks")
  @Operation(summary = "Получить подзадачи в порядке автора")
  List<Subtask> subtasks(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId) {
    return tasks.children(actor(principal), teamId, taskId);
  }

  @PostMapping("/subtasks")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Добавить подзадачу", description = "Только автор до завершения задачи, максимум 100 подзадач.")
  TaskCard addSubtask(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                      @RequestBody @Valid ChildTitle input) {
    return tasks.addChild(actor(principal), teamId, taskId, input.expectedVersion(), input.title());
  }

  @PutMapping("/subtasks/{childId}")
  @Operation(summary = "Переименовать подзадачу", description = "Только автор до завершения задачи.")
  TaskCard renameSubtask(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                         @PathVariable UUID childId, @RequestBody @Valid ChildTitle input) {
    return tasks.rename(actor(principal), teamId, taskId, input.expectedVersion(), childId, input.title());
  }

  @PutMapping("/subtasks/order")
  @Operation(summary = "Изменить порядок подзадач", description = "Автор передаёт все идентификаторы без повторов.")
  TaskCard reorderSubtasks(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                           @RequestBody @Valid ChildOrder input) {
    return tasks.reorder(actor(principal), teamId, taskId, input.expectedVersion(), input.ids());
  }

  @PutMapping("/subtasks/{childId}/completion")
  @Operation(summary = "Отметить подзадачу или снять отметку", description = "Автор или исполнитель до завершения задачи.")
  TaskCard completeSubtask(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                           @PathVariable UUID childId, @RequestBody @Valid Completion input) {
    return tasks.toggle(actor(principal), teamId, taskId, input.expectedVersion(), childId, input.done());
  }

  @DeleteMapping("/subtasks/{childId}")
  @Operation(summary = "Удалить подзадачу", description = "Только автор до завершения задачи.")
  TaskCard deleteSubtask(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                         @PathVariable UUID childId, @RequestParam @PositiveOrZero int expectedVersion) {
    return tasks.removeChild(actor(principal), teamId, taskId, expectedVersion, childId);
  }

  @GetMapping("/comments")
  @Operation(summary = "Получить комментарии, начиная с последнего")
  Page<Comment> comments(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                         @RequestParam(defaultValue = "20") @Min(1) @Max(50) int first,
                         @RequestParam(required = false) String after) {
    return tasks.comments(actor(principal), teamId, taskId, first, after);
  }

  @PostMapping("/comments")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Добавить комментарий", description = "Любой участник в любом статусе. "
      + "В упоминания попадут только участники этой команды с указанным @логином.")
  Comment addComment(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                     @RequestBody @Valid CommentText input) {
    return tasks.comment(actor(principal), teamId, taskId, input.text());
  }

  @DeleteMapping("/comments/{commentId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Удалить свой комментарий")
  void deleteComment(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                     @PathVariable UUID commentId) {
    tasks.removeComment(actor(principal), teamId, taskId, commentId);
  }
}
