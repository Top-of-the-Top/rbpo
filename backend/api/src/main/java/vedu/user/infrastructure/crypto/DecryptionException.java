package vedu.user.infrastructure.crypto;

public class DecryptionException extends EncryptionException {
  public DecryptionException(String message) {
    super(message);
  }

  public DecryptionException(String message, Throwable cause) {
    super(message, cause);
  }
}
