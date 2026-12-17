package vedu.tasks.infrastructure.attachments;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import software.amazon.awssdk.core.exception.SdkException;
import vedu.tasks.application.attachments.Attachments;
import vedu.tasks.application.ports.ObjectStorage;
import vedu.tasks.application.ports.TaskAccess;

@Configuration
@EnableScheduling
class AttachmentConfig {
  @Bean
  @Lazy
  MinioStore objectStorage(@Value("${MINIO_ENDPOINT:http://minio:9000}") String endpoint,
                           @Value("${UPLOAD_ORIGIN:https://uploads.localhost}") String origin,
                           @Value("${MINIO_ACCESS_KEY}") String key,
                           @Value("${MINIO_SECRET_KEY}") String secret) {
    if (!"https".equals(URI.create(origin).getScheme())) throw new IllegalArgumentException("HTTPS required");
    return new MinioStore(endpoint, origin, key, secret);
  }

  @Bean
  Attachments attachments(TaskAccess access, AttachmentRows rows, @Lazy ObjectStorage storage) {
    return new Attachments(access, rows, storage);
  }

  @Bean
  Janitor cleanup(AttachmentRows rows, @Lazy ObjectStorage storage) {
    return new Janitor(rows, storage);
  }

  record Janitor(AttachmentRows rows, ObjectStorage storage) {
    @Scheduled(fixedDelay = 60000, initialDelay = 60000)
    void sweep() {
      for (var upload : rows.garbage()) {
        try {
          storage.discard(upload);
          rows.forget(upload.id());
        } catch (SdkException failure) {
          System.getLogger(Janitor.class.getName()).log(System.Logger.Level.WARNING, "Storage cleanup deferred");
        }
      }
    }
  }
}
