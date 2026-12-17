package vedu.tasks.infrastructure.attachments;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import software.amazon.awssdk.core.exception.SdkClientException;
import vedu.tasks.application.attachments.Attachments;
import vedu.tasks.application.attachments.Upload;
import vedu.tasks.domain.attachments.UploadFailure;

class AttachmentRestTest {
  private final Attachments files = mock(Attachments.class);
  private final MockMvc http = MockMvcBuilders.standaloneSetup(new AttachmentController(files))
      .setControllerAdvice(new AttachmentErrors()).build();
  private final UUID actor = UUID.randomUUID(), team = UUID.randomUUID(), task = UUID.randomUUID();
  private final Attachments.Scope scope = new Attachments.Scope(actor, team, task);
  private final String base = "/api/teams/" + team + "/tasks/" + task + "/attachments";
  private final UUID id = UUID.randomUUID();

  @ParameterizedTest
  @CsvSource({"NOT_FOUND,404", "FORBIDDEN_ACTION,403", "ATTACHMENT_LIMIT,409", "UPLOAD_CLOSED,409",
      "INVALID_INPUT,400", "INTEGRITY_FAILURE,400", "PAYLOAD_TOO_LARGE,413", "UNAVAILABLE,503"})
  void sr18MapsRejectionsWithoutExposingObjectDetails(UploadFailure.Code code, int status) throws Exception {
    when(files.begin(scope, "work.txt", 5)).thenThrow(new UploadFailure(code));
    http.perform(post(base).principal(actor::toString).contentType("application/json")
            .content("{\"name\":\"work.txt\",\"size\":5}"))
        .andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code.name()));
  }

  @Test
  void sr13NeverExposesStorageDiagnosticsOrCachesSignedUrls() throws Exception {
    String digest = "A".repeat(43) + "=";
    var parts = List.of(new Attachments.Digest(1, digest));
    var part = new Attachments.SignedPart(1, "https://uploads.localhost/example", digest, 5);
    when(files.sign(scope, id, parts)).thenReturn(List.of(part))
        .thenThrow(SdkClientException.create("internal diagnostics"));
    var request = post(base + "/" + id + "/parts").principal(actor::toString)
        .contentType("application/json").content("{\"parts\":[{\"number\":1,\"checksum\":\"" + digest + "\"}]}");
    http.perform(request).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$[0].number").value(1)).andExpect(jsonPath("$[0].contentLength").value(5));
    assertFalse(part.toString().contains(part.url()));
    http.perform(request).andExpect(status().isServiceUnavailable())
        .andExpect(content().string("{\"code\":\"UNAVAILABLE\"}"));
  }

  @Test
  void sr19OwnerAndResourceAreDerivedFromSessionAndPathForEveryCommand() throws Exception {
    when(files.begin(scope, "work.txt", 5)).thenReturn(new Attachments.Session(id, 8192, 1, Instant.now()));
    var metadata = new Upload.Metadata(id, actor, "work.txt", 5);
    when(files.complete(scope, id, List.of(new Attachments.ETag(1, "tag")))).thenReturn(metadata);
    when(files.list(scope)).thenReturn(List.of(metadata));
    http.perform(post(base).principal(actor::toString).contentType("application/json")
            .content("{\"name\":\"work.txt\",\"size\":5}"))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id.toString()));
    http.perform(post(base + "/" + id + "/complete").principal(actor::toString).contentType("application/json")
            .content("{\"parts\":[{\"number\":1,\"etag\":\"tag\"}]}"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.uploaderId").value(actor.toString()));
    http.perform(get(base).principal(actor::toString)).andExpect(status().isOk())
        .andExpect(jsonPath("$[0].id").value(id.toString()));
    http.perform(delete(base + "/" + id).principal(actor::toString)).andExpect(status().isNoContent());
    verify(files).delete(scope, id);
    var cancelled = UUID.randomUUID();
    http.perform(delete(base + "/" + cancelled + "/upload").principal(actor::toString))
        .andExpect(status().isNoContent());
    verify(files).abort(scope, cancelled);
  }
}
