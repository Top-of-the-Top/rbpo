package vedu.tasks.application.ports;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import vedu.tasks.application.dto.TaskDetails.Subtask;
import vedu.tasks.domain.Task;

public interface TaskStore {
  Optional<Task> get(UUID team, UUID task, boolean write);
  void insert(Task task, UUID previous);
  void save(Task task);
  void delete(UUID task);
  void transition(Task before, Task after, UUID actor, String reason);
  void replaceChildren(UUID task, List<Subtask> children);
  void addComment(UUID task, UUID team, UUID actor, UUID comment, String text, Set<String> mentions);
  Optional<UUID> commentOwner(UUID task, UUID comment);
  void deleteComment(UUID task, UUID comment);
}
