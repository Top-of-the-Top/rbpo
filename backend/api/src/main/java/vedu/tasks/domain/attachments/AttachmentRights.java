package vedu.tasks.domain.attachments;

import static vedu.tasks.domain.attachments.UploadFailure.Code.*;

import java.util.UUID;

public record AttachmentRights(UUID authorId, UUID assigneeId, boolean done) {
  public void upload(UUID actorId) {
    if (!authorId.equals(actorId) && !assigneeId.equals(actorId)) throw new UploadFailure(FORBIDDEN_ACTION);
    if (done) throw new UploadFailure(UPLOAD_CLOSED);
  }

  public void remove(UUID actorId, UUID uploaderId) {
    upload(actorId);
    if (!authorId.equals(actorId) && !uploaderId.equals(actorId)) throw new UploadFailure(FORBIDDEN_ACTION);
  }
}
