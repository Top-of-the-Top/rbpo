package vedu.tasks.infrastructure.attachments;

import static vedu.tasks.domain.attachments.UploadFailure.Code.*;

import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.ChecksumAlgorithm;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import vedu.tasks.application.attachments.Upload;
import vedu.tasks.application.ports.ObjectStorage;
import vedu.tasks.domain.attachments.UploadFailure;

final class MinioStore implements ObjectStorage, AutoCloseable {
  private static final String BUCKET = "vedu";
  private final S3Client s3;
  private final S3Presigner signer;

  MinioStore(String endpoint, String origin, String key, String secret) {
    var credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create(key, secret));
    var config = S3Configuration.builder().pathStyleAccessEnabled(true).build();
    s3 = S3Client.builder().endpointOverride(URI.create(endpoint)).region(Region.US_EAST_1)
        .credentialsProvider(credentials).serviceConfiguration(config)
        .httpClientBuilder(Apache5HttpClient.builder()
            .connectionAcquisitionTimeout(Duration.ofSeconds(2))
            .connectionTimeout(Duration.ofSeconds(2))
            .socketTimeout(Duration.ofSeconds(4)))
        .overrideConfiguration(c -> c.apiCallAttemptTimeout(Duration.ofSeconds(8))
            .apiCallTimeout(Duration.ofSeconds(15))).build();
    signer = S3Presigner.builder().endpointOverride(URI.create(origin)).region(Region.US_EAST_1)
        .credentialsProvider(credentials).serviceConfiguration(config).build();
  }

  public String begin(UUID id) {
    return s3.createMultipartUpload(r -> r.bucket(BUCKET).key(id.toString())
        .checksumAlgorithm(ChecksumAlgorithm.SHA256)
        .contentType("application/octet-stream")).uploadId();
  }

  public String sign(Upload upload, int part, String checksum) {
    long seconds = Math.min(300, Duration.between(Instant.now(), upload.expiresAt()).toSeconds());
    if (seconds < 1) throw new UploadFailure(UPLOAD_CLOSED);
    var link = signer.presignUploadPart(p -> p.signatureDuration(Duration.ofSeconds(seconds))
        .uploadPartRequest(r -> r.bucket(BUCKET).key(upload.id().toString()).uploadId(upload.uploadId())
            .partNumber(part).contentLength((long) upload.file().partBytes(part)).checksumSHA256(checksum)));
    return link.url().toExternalForm();
  }

  public void finish(Upload upload, List<Upload.Part> parts) {
    String key = upload.id().toString();
    var completed = parts.stream().map(p -> CompletedPart.builder()
        .partNumber(p.number()).eTag(p.eTag()).checksumSHA256(p.checksum()).build()).toList();
    try {
      s3.completeMultipartUpload(r -> r.bucket(BUCKET).key(key).uploadId(upload.uploadId())
          .multipartUpload(m -> m.parts(completed)));
    } catch (S3Exception ex) {
      if (ex.statusCode() == 400) throw new UploadFailure(INTEGRITY_FAILURE);
      if (ex.statusCode() != 404) throw ex;
      // MinIO may have committed the previous request before the response was lost.
    }
    var head = s3.headObject(r -> r.bucket(BUCKET).key(key));
    if (head.contentLength() != upload.file().size()) throw new UploadFailure(INTEGRITY_FAILURE);
  }

  public InputStream read(UUID id) {
    return s3.getObject(r -> r.bucket(BUCKET).key(id.toString()));
  }

  public void discard(Upload upload) {
    var key = upload.id().toString();
    if (!upload.ready()) {
      try {
        s3.abortMultipartUpload(r -> r.bucket(BUCKET).key(key).uploadId(upload.uploadId()));
      } catch (S3Exception ex) {
        if (ex.statusCode() != 404) throw ex;
      }
    }
    s3.deleteObject(r -> r.bucket(BUCKET).key(key));
  }

  public void close() {
    s3.close();
    signer.close();
  }
}
