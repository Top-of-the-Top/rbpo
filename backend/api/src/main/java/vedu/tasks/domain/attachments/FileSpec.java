package vedu.tasks.domain.attachments;

import static vedu.tasks.domain.attachments.UploadFailure.Code.*;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public record FileSpec(String name, long size) {
  public static final int CHUNK = 8 * 1024 * 1024;
  private static final Set<String> TYPES = Set.of("jpg", "jpeg", "png", "pdf", "txt", "html");

  public FileSpec {
    if (size > 32L * CHUNK) throw new UploadFailure(PAYLOAD_TOO_LARGE);
    if (size < 1 || name == null || name.length() > 150 || name.startsWith(".")
        || !name.matches("[\\p{L}\\p{N} _().-]+") || name.lastIndexOf('.') < 1
        || !TYPES.contains(extension(name))) throw new UploadFailure(INVALID_INPUT);
  }

  private static String extension(String name) {
    return name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
  }

  public int parts() {
    return Math.toIntExact(Math.ceilDiv(size, CHUNK));
  }

  public int partBytes(int part) {
    if (part < 1 || part > parts()) throw new UploadFailure(INVALID_INPUT);
    return (int) Math.min(CHUNK, size - (part - 1L) * CHUNK);
  }

  public void checkQuota(int existing) {
    if (existing >= 10) throw new UploadFailure(ATTACHMENT_LIMIT);
  }

  public static void validateChecksum(String checksum) {
    try {
      if (checksum == null || checksum.length() != 44) throw new UploadFailure(INVALID_INPUT);
      byte[] raw = Base64.getDecoder().decode(checksum);
      if (raw.length != 32 || !Base64.getEncoder().encodeToString(raw).equals(checksum)) {
        throw new UploadFailure(INVALID_INPUT);
      }
    } catch (IllegalArgumentException ex) {
      throw new UploadFailure(INVALID_INPUT);
    }
  }

  public void verify(InputStream input, List<String> checksums) throws IOException {
    if (checksums.size() != parts()) throw new UploadFailure(INTEGRITY_FAILURE);
    long start = System.nanoTime();
    var sha = sha256();
    var content = new Content(extension(name));
    byte[] buffer = new byte[65536];
    for (int i = 1; i <= parts(); i++) {
      int remaining = partBytes(i);
      while (remaining > 0) {
        int requested = Math.min(buffer.length, remaining);
        int n = 0;
        while (n < requested) {
          if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(60)) throw new UploadFailure(UNAVAILABLE);
          int read = input.read(buffer, n, requested - n);
          if (read < 0) throw new UploadFailure(INTEGRITY_FAILURE);
          n += read;
        }
        sha.update(buffer, 0, n);
        remaining -= n;
        content.accept(buffer, n, remaining == 0 && i == parts());
      }
      if (!Base64.getEncoder().encodeToString(sha.digest()).equals(checksums.get(i - 1))) {
        throw new UploadFailure(INTEGRITY_FAILURE);
      }
    }
    if (input.read() != -1) throw new UploadFailure(INTEGRITY_FAILURE);
  }

  private static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static final class Content {
    private final String extension;
    private final java.nio.charset.CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder();
    private final ByteBuffer bytes = ByteBuffer.allocate(65540);
    private final CharBuffer text = CharBuffer.allocate(65540);
    private String prefix;
    private String tail = "";

    Content(String extension) {
      this.extension = extension;
    }

    void accept(byte[] data, int length, boolean end) {
      if (extension.equals("txt") || extension.equals("html")) {
        bytes.put(data, 0, length).flip();
        if (decoder.decode(bytes, text.clear(), end).isError()) throw new UploadFailure(INTEGRITY_FAILURE);
        if (text.flip().chars().anyMatch(c -> Character.isISOControl(c) && c != 9 && c != 10 && c != 13)) {
          throw new UploadFailure(INTEGRITY_FAILURE);
        }
        bytes.compact();
        return;
      }
      var hex = HexFormat.of();
      if (prefix == null) prefix = hex.formatHex(data, 0, Math.min(8, length));
      tail += hex.formatHex(data, Math.max(0, length - 32), length);
      tail = tail.substring(Math.max(0, tail.length() - 64));
      if (end && !valid()) throw new UploadFailure(INTEGRITY_FAILURE);
    }

    private boolean valid() {
      return switch (extension) {
        case "jpg", "jpeg" -> prefix.startsWith("ffd8ff") && tail.endsWith("ffd9");
        case "png" -> prefix.equals("89504e470d0a1a0a") && tail.endsWith("49454e44ae426082");
        case "pdf" -> prefix.startsWith("255044462d") && tail.matches(".*2525454f46(0a|0d|20)*");
        default -> false;
      };
    }
  }
}
