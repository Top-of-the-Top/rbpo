package vedu.tasks.application.attachments;

import java.time.Instant;
import java.util.UUID;
import vedu.tasks.domain.attachments.FileSpec;

public record Upload(UUID id, UUID taskId, UUID uploaderId, FileSpec file, String uploadId,
                     Instant expiresAt, boolean ready) {
  public record Part(int number, String eTag, String checksum) {}
  public record Metadata(UUID id, UUID uploaderId, String name, long size) {}

  public Metadata metadata() {
    return new Metadata(id, uploaderId, file.name(), file.size());
  }
}
