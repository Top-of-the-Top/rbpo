package vedu.tasks.domain.attachments;

public final class UploadFailure extends RuntimeException {
  public enum Code {
    NOT_FOUND, FORBIDDEN_ACTION, INVALID_INPUT, PAYLOAD_TOO_LARGE, UPLOAD_CLOSED,
    ATTACHMENT_LIMIT, INTEGRITY_FAILURE, UNAVAILABLE
  }
  private final Code code;

  public UploadFailure(Code code) {
    super(code.name());
    this.code = code;
  }

  public Code code() {
    return code;
  }
}
