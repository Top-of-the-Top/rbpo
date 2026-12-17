package vedu.tasks.application.ports;

import java.util.UUID;

public interface AssignmentOutbox {
  void assigned(UUID teamId, UUID taskId, UUID assigneeId);
}
