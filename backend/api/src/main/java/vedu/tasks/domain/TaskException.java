package vedu.tasks.domain;

public final class TaskException extends RuntimeException {
  public TaskException(String code) {
    super(code);
  }

  public String code() {
    return getMessage();
  }

  public static void require(boolean valid, String code) {
    if (!valid) throw new TaskException(code);
  }
}
