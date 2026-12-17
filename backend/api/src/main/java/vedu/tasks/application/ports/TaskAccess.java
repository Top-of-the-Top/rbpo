package vedu.tasks.application.ports;

import java.util.Optional;
import java.util.UUID;

public interface TaskAccess {
  record TaskInfo(UUID authorId, UUID assigneeId, boolean done) {}

  Optional<TaskInfo> find(UUID actorId, UUID teamId, UUID taskId);
  Optional<TaskInfo> lock(UUID actorId, UUID teamId, UUID taskId);
  void changed(UUID actorId, UUID teamId, UUID taskId, String action, UUID subjectId);
}
