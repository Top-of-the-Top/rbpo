package vedu.tasks.infrastructure.attachments;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import vedu.tasks.application.attachments.Attachments;
import vedu.tasks.application.attachments.Attachments.*;
import vedu.tasks.application.attachments.Upload;
import vedu.infrastructure.web.ApiError;

@RestController
@RequestMapping("/api/teams/{teamId}/tasks/{taskId}/attachments")
@Tag(name = "Вложения")
@ApiResponses({
    @ApiResponse(responseCode = "400", description = "INVALID_INPUT или INTEGRITY_FAILURE",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
    @ApiResponse(responseCode = "401", description = "UNAUTHORIZED",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
    @ApiResponse(responseCode = "403", description = "FORBIDDEN_ACTION",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
    @ApiResponse(responseCode = "404", description = "NOT_FOUND",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
    @ApiResponse(responseCode = "409", description = "UPLOAD_CLOSED или ATTACHMENT_LIMIT",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
    @ApiResponse(responseCode = "413", description = "PAYLOAD_TOO_LARGE",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
    @ApiResponse(responseCode = "429", description = "RATE_LIMITED",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class))),
    @ApiResponse(responseCode = "503", description = "UNAVAILABLE",
        content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
})
class AttachmentController {
  private final Attachments files;

  AttachmentController(Attachments files) {
    this.files = files;
  }

  record BeginUpload(@NotBlank @Size(max = 150) @Schema(example = "diagram.png") String name,
                     @Positive @Schema(example = "65536", maximum = "268435456") long size) {}
  record PartDigest(@Min(1) @Max(32) int number,
                    @NotBlank @Size(min = 44, max = 44) @Schema(description = "SHA-256 в Base64") String checksum) {}
  record SignParts(@NotEmpty @Size(max = 32) List<@NotNull @Valid PartDigest> parts) {}
  record PartTag(@Min(1) @Max(32) int number, @NotBlank @Size(max = 130) String etag) {}
  record FinishUpload(@NotEmpty @Size(max = 32) List<@NotNull @Valid PartTag> parts) {}

  @GetMapping
  @ResponseStatus(HttpStatus.OK)
  @Operation(summary = "Получить опубликованные вложения задачи")
  List<Upload.Metadata> list(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId) {
    return files.list(scope(principal, teamId, taskId));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Начать загрузку файла", description = "Автор или исполнитель. До 10 вложений, "
      + "до 256 МиБ на файл. Поддерживаются PDF, PNG, JPEG, TXT, HTML. Сессия действует один час.")
  Session begin(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
                @RequestBody @Valid BeginUpload request) {
    return files.begin(scope(principal, teamId, taskId), request.name(), request.size());
  }

  @PostMapping("/{attachmentId}/parts")
  @ResponseStatus(HttpStatus.OK)
  @Operation(summary = "Подписать загрузку частей", description = "Отправляйте каждую часть по полученному URL "
      + "методом PUT, передавая x-amz-checksum-sha256 с указанной суммой и точный размер. Сохраните ETag ответа.")
  ResponseEntity<List<SignedPart>> sign(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
            @PathVariable UUID attachmentId, @RequestBody @Valid SignParts request) {
    var parts = request.parts().stream().map(p -> new Digest(p.number(), p.checksum())).toList();
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(files.sign(scope(principal, teamId, taskId), attachmentId, parts));
  }

  @PostMapping("/{attachmentId}/complete")
  @ResponseStatus(HttpStatus.OK)
  @Operation(summary = "Проверить и опубликовать файл", description = "Передайте все ETag по порядку, начиная с 1.")
  Upload.Metadata complete(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
            @PathVariable UUID attachmentId, @RequestBody @Valid FinishUpload request) {
    var tags = request.parts().stream().map(p -> new Attachments.ETag(p.number(), p.etag())).toList();
    return files.complete(scope(principal, teamId, taskId), attachmentId, tags);
  }

  @DeleteMapping("/{attachmentId}/upload")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Отменить свою незавершённую загрузку")
  void abort(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
             @PathVariable UUID attachmentId) {
    files.abort(scope(principal, teamId, taskId), attachmentId);
  }

  @DeleteMapping("/{attachmentId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Удалить вложение", description = "Автор задачи удаляет любое вложение, исполнитель только своё.")
  void delete(Principal principal, @PathVariable UUID teamId, @PathVariable UUID taskId,
              @PathVariable UUID attachmentId) {
    files.delete(scope(principal, teamId, taskId), attachmentId);
  }

  @GetMapping("/{attachmentId}/download")
  @ResponseStatus(HttpStatus.OK)
  @Operation(summary = "Скачать вложение участнику команды")
  @ApiResponse(responseCode = "200", description = "Поток файла", content = @Content(
      mediaType = "application/octet-stream", schema = @Schema(type = "string", format = "binary")))
  ResponseEntity<InputStreamResource> download(Principal principal, @PathVariable UUID teamId,
              @PathVariable UUID taskId, @PathVariable UUID attachmentId) {
    var payload = files.download(scope(principal, teamId, taskId), attachmentId);
    var disposition = ContentDisposition.attachment().filename(payload.file().name(), StandardCharsets.UTF_8).build();
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .header("X-Content-Type-Options", "nosniff")
        .header("Content-Security-Policy", "default-src 'none'; sandbox")
        .cacheControl(CacheControl.noStore()).contentLength(payload.file().size())
        .body(new InputStreamResource(payload.content()));
  }

  static Scope scope(Principal principal, UUID team, UUID task) {
    return new Scope(UUID.fromString(principal.getName()), team, task);
  }
}
