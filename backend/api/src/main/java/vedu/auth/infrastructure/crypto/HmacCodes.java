package vedu.auth.infrastructure.crypto;

import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import vedu.auth.application.ports.CodeGenerator;

@Component
class HmacCodes implements CodeGenerator {
  private final SecretKeySpec key;

  HmacCodes(@Value("${otp.secret}") String secret) {
    byte[] bytes = Base64.getDecoder().decode(secret);
    if (bytes.length < 32) throw new IllegalArgumentException("Invalid OTP key length");
    this.key = new SecretKeySpec(bytes, "HmacSHA256");
  }

  public String derive(UUID challengeId) {
    try {
      var mac = Mac.getInstance(key.getAlgorithm());
      mac.init(key);
      byte[] input = ByteBuffer.allocate(16)
          .putLong(challengeId.getMostSignificantBits()).putLong(challengeId.getLeastSignificantBits()).array();
      int value = ByteBuffer.wrap(mac.doFinal(input)).getInt() & Integer.MAX_VALUE;
      return String.format(Locale.ROOT, "%06d", value % 1_000_000);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("Could not derive one-time code", ex);
    }
  }
}
