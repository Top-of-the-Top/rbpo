package vedu.tasks.application.ports;

import java.io.InputStream;
import java.util.List;
import java.util.UUID;
import vedu.tasks.application.attachments.Upload;

public interface ObjectStorage {
  String begin(UUID id);
  String sign(Upload upload, int part, String checksum);
  void finish(Upload upload, List<Upload.Part> parts);
  InputStream read(UUID id);
  void discard(Upload upload);
}
