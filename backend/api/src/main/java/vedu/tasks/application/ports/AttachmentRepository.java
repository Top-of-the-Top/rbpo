package vedu.tasks.application.ports;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import vedu.tasks.application.attachments.Upload;

public interface AttachmentRepository {
  <T> T atomic(Supplier<T> operation);
  void onRollback(Runnable action);
  int count(UUID taskId);
  void add(Upload upload);
  Optional<Upload> find(UUID taskId, UUID id);
  List<Upload.Metadata> list(UUID taskId);
  void bind(UUID id, int number, String digest);
  List<String> checksums(UUID id);
  void ready(UUID id);
  void discard(UUID id);
}
