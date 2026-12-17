package vedu.auth.application.dto;

public record Registration(String username, String displayName, String email, String password) {
  @Override
  public String toString() {
    return "Registration[redacted]";
  }
}
