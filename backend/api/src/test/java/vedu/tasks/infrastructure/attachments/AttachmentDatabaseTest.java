package vedu.tasks.infrastructure.attachments;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static vedu.tasks.domain.attachments.UploadFailure.Code.*;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.PlatformTransactionManager;
import vedu.tasks.application.attachments.Attachments;
import vedu.tasks.application.attachments.Attachments.*;
import vedu.tasks.application.ports.ObjectStorage;
import vedu.tasks.application.ports.TaskAccess;
import vedu.tasks.domain.attachments.UploadFailure;

@SpringBootTest
@Transactional
@ActiveProfiles("test")
class AttachmentDatabaseTest {
  @Autowired JdbcTemplate db;
  @Autowired AttachmentRows rows;
  @Autowired PlatformTransactionManager transactions;
  @Autowired TaskAccess taskAccess;
  final TaskAccess access = mock(TaskAccess.class);
  final ObjectStorage storage = mock(ObjectStorage.class);
  final UUID author = UUID.randomUUID(), worker = UUID.randomUUID(), stranger = UUID.randomUUID();
  final UUID team = UUID.randomUUID(), task = UUID.randomUUID();
  final Scope scope = new Scope(author, team, task);
  final byte[] body = "sample".getBytes();
  Attachments files;
  String checksum;

  @BeforeEach
  void setUp() throws Exception {
    for (var user : List.of(author, worker)) {
      db.update("""
          INSERT INTO users (id, username, encrypted_email, password_hash, created_at, updated_at)
          VALUES (?, ?, ?, 'test-only', now(), now())
          """, user, user.toString(), user.toString());
    }
    db.update("INSERT INTO teams(id, name, creator_id) VALUES (?, 'Team', ?)", team, author);
    db.update("""
        INSERT INTO tasks(id, team_id, author_id, assignee_id, title, description)
        VALUES (?, ?, ?, ?, 'T', '')
        """, task, team, author, worker);
    var info = Optional.of(new TaskAccess.TaskInfo(author, worker, false));
    for (var actor : List.of(author, worker)) {
      when(access.find(actor, team, task)).thenReturn(info);
      when(access.lock(actor, team, task)).thenReturn(info);
    }
    when(storage.begin(any())).thenReturn("session");
    when(storage.sign(any(), anyInt(), any())).thenReturn("https://uploads.local/");
    when(storage.read(any())).thenAnswer(_ -> new ByteArrayInputStream(body));
    checksum = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(body));
    files = new Attachments(access, rows, storage);
  }

  @Test
  void sr18RechecksAccessAfterUploadAndOnEveryRead() {
    var id = files.begin(scope, "work.txt", body.length).id();
    files.sign(scope, id, List.of(new Digest(1, checksum)));
    when(access.lock(author, team, task)).thenReturn(Optional.empty());
    assertEquals(NOT_FOUND, assertThrows(UploadFailure.class,
        () -> files.complete(scope, id, List.of(new ETag(1, "etag")))).code());
    assertThrows(UploadFailure.class, () -> files.download(new Scope(stranger, team, task), id));
    verify(storage, never()).read(any());
    assertTrue(files.list(new Scope(worker, team, task)).isEmpty());
  }

  @Test
  void sr19CannotHijackOrDeleteAnothersUpload() {
    var id = files.begin(scope, "work.txt", body.length).id();
    var other = new Scope(worker, team, task);
    assertThrows(UploadFailure.class, () -> files.sign(other, id, List.of(new Digest(1, checksum))));
    files.sign(scope, id, List.of(new Digest(1, checksum)));
    var tags = List.of(new ETag(1, "etag"));
    var result = files.complete(scope, id, tags);
    assertEquals(result, files.complete(scope, id, tags));
    assertEquals(List.of(result), files.list(other));
    verify(storage, times(1)).finish(any(), any());
    assertEquals(FORBIDDEN_ACTION, assertThrows(UploadFailure.class, () -> files.delete(other, id)).code());
    files.delete(scope, id);
    assertThrows(UploadFailure.class, () -> files.download(other, id));
    verify(access).changed(author, team, task, "ATTACHMENT_ADDED", id);
    verify(access).changed(author, team, task, "ATTACHMENT_REMOVED", id);
  }

  @Test
  void sr18RevokedMembershipPreventsSigningCompletionDownloadAndListing() {
    var real = new Attachments(taskAccess, rows, storage);
    db.update("INSERT INTO team_members(team_id, user_id) VALUES (?, ?)", team, author);
    var id = real.begin(scope, "work.txt", body.length).id();
    real.sign(scope, id, List.of(new Digest(1, checksum)));
    db.update("DELETE FROM team_members WHERE user_id=?", author);
    assertEquals(NOT_FOUND, assertThrows(UploadFailure.class,
        () -> real.sign(scope, id, List.of(new Digest(1, checksum)))).code());
    assertEquals(NOT_FOUND, assertThrows(UploadFailure.class,
        () -> real.complete(scope, id, List.of(new ETag(1, "etag")))).code());
    assertEquals(NOT_FOUND, assertThrows(UploadFailure.class, () -> real.list(scope)).code());
    assertEquals(NOT_FOUND, assertThrows(UploadFailure.class, () -> real.download(scope, id)).code());
    verify(storage, never()).read(any());
  }

  @Test
  void sr18RevocationDuringContentInspectionCannotPublish() {
    var id = files.begin(scope, "work.txt", body.length).id();
    files.sign(scope, id, List.of(new Digest(1, checksum)));
    when(storage.read(id)).thenAnswer(_ -> {
      when(access.lock(author, team, task)).thenReturn(Optional.empty());
      return new ByteArrayInputStream(body);
    });
    assertEquals(NOT_FOUND, assertThrows(UploadFailure.class,
        () -> files.complete(scope, id, List.of(new ETag(1, "etag")))).code());
    assertTrue(files.list(new Scope(worker, team, task)).isEmpty());
    verify(access, never()).changed(any(), any(), any(), any(), any());
  }

  @Test
  void sr19ReassignedUploaderLosesDeletePermission() {
    var executor = new Scope(worker, team, task);
    var id = files.begin(executor, "work.txt", body.length).id();
    files.sign(executor, id, List.of(new Digest(1, checksum)));
    files.complete(executor, id, List.of(new ETag(1, "etag")));
    when(access.lock(worker, team, task)).thenReturn(Optional.of(new TaskAccess.TaskInfo(author, stranger, false)));
    assertEquals(FORBIDDEN_ACTION, assertThrows(UploadFailure.class, () -> files.delete(executor, id)).code());
    assertEquals(id, files.list(executor).getFirst().id());
    files.delete(scope, id);
    assertTrue(files.list(scope).isEmpty());
  }

  @Test
  void sr20RollsBackMultipartSessionWhenMetadataCannotBeCommitted() {
    var tx = new TransactionTemplate(transactions);
    tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    var knownTask = mock(TaskAccess.class);
    when(knownTask.lock(author, team, task)).thenReturn(Optional.of(new TaskAccess.TaskInfo(author, worker, false)));
    var unknown = new Scope(author, team, UUID.randomUUID());
    when(knownTask.lock(author, team, unknown.task())).thenReturn(Optional.of(new TaskAccess.TaskInfo(author, worker, false)));
    var service = new Attachments(knownTask, rows, storage);
    assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
        () -> tx.execute(_ -> service.begin(unknown, "work.txt", body.length)));
    verify(storage).discard(argThat(u -> u.uploadId().equals("session") && u.taskId().equals(unknown.task())));
  }

  @Test
  void sr20PartChecksumCannotBeRebound() {
    var id = files.begin(scope, "work.txt", body.length).id();
    var part = new Digest(1, checksum);
    files.sign(scope, id, List.of(part));
    files.sign(scope, id, List.of(part));
    var other = new Digest(1, Base64.getEncoder().encodeToString(new byte[32]));
    assertThrows(UploadFailure.class, () -> files.sign(scope, id, List.of(other)));
    files.abort(scope, id);
    assertThrows(UploadFailure.class, () -> files.sign(scope, id, List.of(part)));
  }
}
