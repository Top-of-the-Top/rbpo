package vedu.tasks.infrastructure.attachments;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import vedu.tasks.application.attachments.Upload;
import vedu.tasks.application.attachments.Upload.Part;
import vedu.tasks.domain.attachments.FileSpec;

@EnabledIfEnvironmentVariable(named = "VEDU_MINIO_TEST", matches = "true")
class MinioStoreTest {
  private static void prepare(String endpoint, String key, String secret) {
    if (!"true".equals(System.getenv("VEDU_MINIO_BOOTSTRAP"))) return;
    try (var s3 = S3Client.builder().endpointOverride(URI.create(endpoint)).region(Region.US_EAST_1)
        .forcePathStyle(true)
        .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(key, secret))).build()) {
      try {
        s3.createBucket(b -> b.bucket("vedu"));
      } catch (BucketAlreadyOwnedByYouException alreadyPresent) {
        s3.headBucket(b -> b.bucket("vedu"));
      }
    }
  }

  @Test
  void sr20PresignedPutBindsSizeDigestAndPartThenCompletesIdempotently() throws Exception {
    var url = System.getenv("MINIO_ENDPOINT");
    var key = System.getenv("MINIO_ACCESS_KEY");
    var secret = System.getenv("MINIO_SECRET_KEY");
    prepare(url, key, secret);
    try (var store = new MinioStore(url, System.getenv().getOrDefault("UPLOAD_ORIGIN", url), key, secret);
         var http = HttpClient.newHttpClient()) {
      byte[] content = "sample".getBytes();
      var id = UUID.randomUUID();
      var upload = new Upload(id, UUID.randomUUID(), UUID.randomUUID(), new FileSpec("Тест.txt", content.length),
          store.begin(id), java.time.Instant.now().plusSeconds(120), false);
      try {
        var hash = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(content));
        var target = store.sign(upload, 1, hash);
        var uri = URI.create(target);
        var invalid = HttpRequest.newBuilder(uri).header("x-amz-checksum-sha256", hash)
            .PUT(HttpRequest.BodyPublishers.ofString("tamper")).build();
        var failed = http.send(invalid, HttpResponse.BodyHandlers.discarding());
        assertTrue(failed.statusCode() >= 400, "Incorrect SHA-256 accepted");
        var wrongHash = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest("tamper".getBytes()));
        var replaced = HttpRequest.newBuilder(uri).header("x-amz-checksum-sha256", wrongHash)
            .PUT(HttpRequest.BodyPublishers.ofString("tamper")).build();
        assertTrue(http.send(replaced, HttpResponse.BodyHandlers.discarding()).statusCode() >= 400);
        var valid = HttpRequest.newBuilder(uri).header("x-amz-checksum-sha256", hash)
            .PUT(HttpRequest.BodyPublishers.ofByteArray(content)).build();
        var result = http.send(valid, HttpResponse.BodyHandlers.discarding());
        assertEquals(200, result.statusCode());
        var parts = List.of(new Part(1, result.headers().firstValue("ETag").orElseThrow(), hash));
        store.finish(upload, parts);
        store.finish(upload, parts);
        try (var in = store.read(id)) {
          assertArrayEquals(content, in.readAllBytes());
        }
      } finally {
        store.discard(upload);
      }
    }
  }
}
