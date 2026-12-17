package vedu.tasks.domain.attachments;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FileIntegrityTest {
  @ParameterizedTest
  @CsvSource({
      "photo.jpg, ffd8ff0000000000ffd9",
      "image.PNG, 89504e470d0a1a0a0000000049454e44ae426082",
      "document.pdf, 255044462d312e370a2525454f460a"
  })
  void sr20BinaryChecksRequireBothTheSignatureAndTrailer(String name, String hex) throws Exception {
    byte[] data = HexFormat.of().parseHex(hex);
    verify(name, data);
    var truncated = Arrays.copyOf(data, data.length - 2);
    assertThrows(UploadFailure.class, () -> verify(name, truncated));
    data[0] = 0;
    assertThrows(UploadFailure.class, () -> verify(name, data));
  }

  @Test
  void sr20TextCanSpanPartsButInvalidUtf8AndHiddenControlsCannotPass() throws Exception {
    byte[] bytes = new byte[FileSpec.CHUNK + 2];
    Arrays.fill(bytes, (byte) 'a');
    bytes[0] = '\t';
    bytes[1] = '\r';
    bytes[2] = '\n';
    bytes[FileSpec.CHUNK - 1] = (byte) 0xe2;
    bytes[FileSpec.CHUNK] = (byte) 0x82;
    bytes[FileSpec.CHUNK + 1] = (byte) 0xac;
    var file = new FileSpec("notes.txt", bytes.length);
    var hashes = List.of(digest(Arrays.copyOfRange(bytes, 0, FileSpec.CHUNK)),
        digest(Arrays.copyOfRange(bytes, FileSpec.CHUNK, bytes.length)));
    file.verify(new ByteArrayInputStream(bytes), hashes);
    assertThrows(UploadFailure.class, () -> file.verify(new ByteArrayInputStream(bytes), hashes.reversed()));
    assertThrows(UploadFailure.class, () -> file.verify(new ByteArrayInputStream(bytes), List.of(hashes.getFirst())));
    assertThrows(UploadFailure.class, () -> verify("notes.txt", new byte[]{(byte) 0xe2, (byte) 0x82}));
    assertThrows(UploadFailure.class, () -> verify("notes.html", new byte[]{0}));
    assertThrows(UploadFailure.class, () -> new FileSpec("notes.txt", 1).verify(
        new ByteArrayInputStream(new byte[]{'a', 'b'}), List.of(digest(new byte[]{'a'}))));
  }

  @Test
  void sr20RequiresCanonicalSha256ForSigningAndRejectsMalformedChecksums() throws Exception {
    var canonical = digest(new byte[0]);
    FileSpec.validateChecksum(canonical);
    for (var invalid : new String[]{null, "", "!".repeat(44), "A".repeat(44), "A".repeat(42) + "B="}) {
      assertThrows(UploadFailure.class, () -> FileSpec.validateChecksum(invalid));
    }
  }

  @Test
  void sr20BoundaryNamesSizesAndParts() {
    var file = new FileSpec("a".repeat(146) + ".txt", 32L * FileSpec.CHUNK);
    assertEquals(32, file.parts());
    assertEquals(FileSpec.CHUNK, file.partBytes(32));
    assertThrows(UploadFailure.class, () -> file.partBytes(0));
    for (var invalid : new String[]{null, ".txt", "no-extension", "a".repeat(147) + ".txt"}) {
      assertThrows(UploadFailure.class, () -> new FileSpec(invalid, 1));
    }
  }

  private static void verify(String name, byte[] bytes) throws Exception {
    new FileSpec(name, bytes.length).verify(new ByteArrayInputStream(bytes), List.of(digest(bytes)));
  }

  private static String digest(byte[] bytes) throws Exception {
    return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes));
  }
}
