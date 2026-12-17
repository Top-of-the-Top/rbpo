package vedu.user.application;

public interface EmailCipher {
  String encrypt(String value);

  String decrypt(String encryptedValue);
}
