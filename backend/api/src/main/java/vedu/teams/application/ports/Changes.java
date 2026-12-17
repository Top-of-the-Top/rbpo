package vedu.teams.application.ports;

import java.util.UUID;

public interface Changes {
  void record(UUID actorId, UUID teamId, UUID taskId, String action, UUID subjectId);
}
