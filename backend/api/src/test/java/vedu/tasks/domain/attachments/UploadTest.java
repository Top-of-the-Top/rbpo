package vedu.tasks.domain.attachments;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class UploadTest {
  private final UUID author = UUID.randomUUID(), worker = UUID.randomUUID(), viewer = UUID.randomUUID();

  @Test
  void sr19OnlyAuthorAndCurrentExecutorCanUpload() {
    var policy = new AttachmentRights(author, worker, false);
    assertDoesNotThrow(() -> policy.upload(author));
    assertDoesNotThrow(() -> policy.upload(worker));
    assertThrows(UploadFailure.class, () -> policy.upload(viewer));
    assertThrows(UploadFailure.class, () -> new AttachmentRights(author, worker, true).upload(author));
  }

  @Test
  void sr19ExecutorCanOnlyDeleteOwnFile() {
    var policy = new AttachmentRights(author, worker, false);
    assertDoesNotThrow(() -> policy.remove(author, worker));
    assertDoesNotThrow(() -> policy.remove(worker, worker));
    assertThrows(UploadFailure.class, () -> policy.remove(worker, author));
    assertThrows(UploadFailure.class, () -> policy.remove(viewer, viewer));
    assertThrows(UploadFailure.class, () -> new AttachmentRights(author, worker, true).remove(author, worker));
  }

  @Test
  void sr20RejectsPathsInvalidTypesOverQuotaAndOversizedFiles() {
    for (String invalid : List.of("../name.pdf", "abc.exe", "abc.txt\r\nX:.pdf", "image.png.html.exe")) {
      assertThrows(UploadFailure.class, () -> new FileSpec(invalid, 10));
    }
    assertThrows(UploadFailure.class, () -> new FileSpec("test.jpg", Long.MAX_VALUE));
    assertThrows(UploadFailure.class, () -> new FileSpec("test.jpg", 0));
    var file = new FileSpec("Чек.pdf", FileSpec.CHUNK + 25);
    assertEquals(2, file.parts());
    assertEquals(25, file.partBytes(2));
    assertThrows(UploadFailure.class, () -> file.partBytes(3));
    assertThrows(UploadFailure.class, () -> file.checkQuota(10));
  }

  @Test
  void sr20ValidatesActualBytesSizeAndDigestBeforePublishing() throws Exception {
    byte[] data = "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8);
    var digest = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(data));
    var spec = new FileSpec("index.html", data.length);
    spec.verify(new ByteArrayInputStream(data), List.of(digest));
    assertThrows(UploadFailure.class,
        () -> new FileSpec("image.jpg", data.length).verify(new ByteArrayInputStream(data), List.of(digest)));
    assertThrows(UploadFailure.class, () -> spec.verify(new ByteArrayInputStream(data), List.of("other")));
    assertThrows(UploadFailure.class,
        () -> new FileSpec("index.html", data.length + 1).verify(new ByteArrayInputStream(data), List.of(digest)));
  }
}
