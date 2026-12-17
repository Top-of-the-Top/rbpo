package vedu.auth.application.ports;

import java.util.UUID;

public interface CodeGenerator {
  String derive(UUID challengeId);
}
