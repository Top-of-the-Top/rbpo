package vedu.tasks.application.attachments;

import static vedu.tasks.domain.attachments.UploadFailure.Code.*;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import vedu.tasks.application.ports.AttachmentRepository;
import vedu.tasks.application.ports.ObjectStorage;
import vedu.tasks.application.ports.TaskAccess;
import vedu.tasks.domain.attachments.AttachmentRights;
import vedu.tasks.domain.attachments.FileSpec;
import vedu.tasks.domain.attachments.UploadFailure;

public final class Attachments {
  public record Scope(UUID actor, UUID team, UUID task) {}
  public record Session(UUID id, int partSize, int partCount, Instant expiresAt) {}
  public record Digest(int number, String checksum) {}
  public record ETag(int number, String etag) {}
  public record SignedPart(int number, String url, String checksum, int contentLength) {
    @Override public String toString() { return "SignedPart[redacted]"; }
  }
  public record Download(Upload.Metadata file, InputStream content) {}

  private final TaskAccess access;
  private final AttachmentRepository rows;
  private final ObjectStorage storage;

  public Attachments(TaskAccess access, AttachmentRepository rows, ObjectStorage storage) {
    this.access = access;
    this.rows = rows;
    this.storage = storage;
  }

  public Session begin(Scope scope, String name, long size) {
    var file = rows.atomic(() -> {
      rights(scope, true).upload(scope.actor);
      var spec = new FileSpec(name, size);
      spec.checkQuota(rows.count(scope.task));
      return spec;
    });
    var id = UUID.randomUUID();
    var expires = Instant.now().plusSeconds(3600);
    var upload = new Upload(id, scope.task, scope.actor, file, storage.begin(id), expires, false);
    return rows.atomic(() -> {
      rows.onRollback(() -> storage.discard(upload));
      rights(scope, true).upload(scope.actor);
      file.checkQuota(rows.count(scope.task));
      rows.add(upload);
      return new Session(id, FileSpec.CHUNK, file.parts(), expires);
    });
  }

  public List<SignedPart> sign(Scope scope, UUID id, List<Digest> parts) {
    return rows.atomic(() -> {
      var upload = own(scope, id, false);
      if (parts == null || parts.isEmpty() || parts.size() > upload.file().parts()) {
        throw new UploadFailure(INVALID_INPUT);
      }
      var seen = new HashSet<Integer>();
      var links = new ArrayList<SignedPart>();
      for (var digest : parts) {
        if (digest == null || !seen.add(digest.number)) throw new UploadFailure(INVALID_INPUT);
        FileSpec.validateChecksum(digest.checksum);
        int length = upload.file().partBytes(digest.number);
        rows.bind(id, digest.number, digest.checksum);
        links.add(new SignedPart(digest.number, storage.sign(upload, digest.number, digest.checksum),
            digest.checksum, length));
      }
      return List.copyOf(links);
    });
  }

  public Upload.Metadata complete(Scope scope, UUID id, List<ETag> tags) {
    var upload = rows.atomic(() -> own(scope, id, true));
    if (upload.ready()) return upload.metadata();
    var hashes = rows.checksums(id);
    if (tags == null || hashes.size() != upload.file().parts() || tags.size() != hashes.size()) {
      throw new UploadFailure(INVALID_INPUT);
    }
    var parts = new ArrayList<Upload.Part>();
    for (int i = 0; i < tags.size(); i++) {
      var tag = tags.get(i);
      if (tag == null || tag.number != i + 1 || tag.etag == null
          || !tag.etag.matches("\"?[A-Za-z0-9._-]{1,128}\"?")) throw new UploadFailure(INVALID_INPUT);
      parts.add(new Upload.Part(i + 1, tag.etag, hashes.get(i)));
    }
    storage.finish(upload, parts);
    try (var in = storage.read(id)) {
      upload.file().verify(in, hashes);
    } catch (IOException e) {
      throw new UploadFailure(UNAVAILABLE);
    }
    return rows.atomic(() -> {
      var current = own(scope, id, true);
      if (!current.ready()) {
        rows.ready(id);
        access.changed(scope.actor, scope.team, scope.task, "ATTACHMENT_ADDED", id);
      }
      return current.metadata();
    });
  }

  public void abort(Scope scope, UUID id) {
    rows.atomic(() -> {
      own(scope, id, false);
      rows.discard(id);
      return null;
    });
  }

  public List<Upload.Metadata> list(Scope scope) {
    return rows.atomic(() -> {
      rights(scope, false);
      return rows.list(scope.task);
    });
  }

  public Download download(Scope scope, UUID id) {
    var file = rows.atomic(() -> {
      rights(scope, false);
      return rows.find(scope.task, id).filter(Upload::ready)
          .map(Upload::metadata).orElseThrow(() -> new UploadFailure(NOT_FOUND));
    });
    return new Download(file, storage.read(id));
  }

  public void delete(Scope scope, UUID id) {
    rows.atomic(() -> {
      var policy = rights(scope, true);
      var upload = rows.find(scope.task, id).filter(Upload::ready).orElseThrow(() -> new UploadFailure(NOT_FOUND));
      policy.remove(scope.actor, upload.uploaderId());
      rows.discard(id);
      access.changed(scope.actor, scope.team, scope.task, "ATTACHMENT_REMOVED", id);
      return null;
    });
  }

  private Upload own(Scope scope, UUID id, boolean allowReady) {
    rights(scope, true).upload(scope.actor);
    var upload = rows.find(scope.task, id).filter(u -> u.uploaderId().equals(scope.actor))
        .orElseThrow(() -> new UploadFailure(NOT_FOUND));
    if (upload.ready() ? !allowReady : !upload.expiresAt().isAfter(Instant.now())) {
      throw new UploadFailure(UPLOAD_CLOSED);
    }
    return upload;
  }

  private AttachmentRights rights(Scope scope, boolean lock) {
    var task = (lock ? access.lock(scope.actor, scope.team, scope.task)
        : access.find(scope.actor, scope.team, scope.task)).orElseThrow(() -> new UploadFailure(NOT_FOUND));
    return new AttachmentRights(task.authorId(), task.assigneeId(), task.done());
  }
}
