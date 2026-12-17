package vedu.tasks.infrastructure.attachments;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayInputStream;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import vedu.tasks.application.attachments.Attachments;
import vedu.tasks.application.attachments.Upload;

class AttachmentHttpTest {
  @Test
  void sr20DownloadsEvenHtmlAsFileWithNoSniff() throws Exception {
    var files = mock(Attachments.class);
    var id = UUID.randomUUID();
    var scope = new Attachments.Scope(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    var body = "<script>1</script>".getBytes();
    var meta = new Upload.Metadata(id, scope.actor(), "проверка.html", body.length);
    when(files.download(scope, id)).thenReturn(new Attachments.Download(meta, new ByteArrayInputStream(body)));
    var response = new AttachmentController(files).download(() -> scope.actor().toString(), scope.team(), scope.task(), id);
    var headers = response.getHeaders();
    assertTrue(headers.getContentDisposition().isAttachment());
    assertEquals(meta.name(), headers.getContentDisposition().getFilename());
    assertEquals(MediaType.APPLICATION_OCTET_STREAM, headers.getContentType());
    assertEquals("nosniff", headers.getFirst("X-Content-Type-Options"));
    assertTrue(headers.getFirst(HttpHeaders.CACHE_CONTROL).contains("no-store"));
    assertArrayEquals(body, response.getBody().getInputStream().readAllBytes());
  }
}
