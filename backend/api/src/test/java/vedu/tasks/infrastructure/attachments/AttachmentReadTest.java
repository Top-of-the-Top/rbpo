package vedu.tasks.infrastructure.attachments;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vedu.tasks.application.attachments.Attachments;
import vedu.tasks.application.ports.ObjectStorage;
import vedu.tasks.application.ports.TaskAccess;
import vedu.tasks.domain.attachments.UploadFailure;

@SpringBootTest
@ActiveProfiles("test")
class AttachmentReadTest {
  @Autowired AttachmentRows rows;

  @Test
  void sr18HoldsMembershipLockUntilMetadataIsFetched() {
    var access = mock(TaskAccess.class);
    var scope = new Attachments.Scope(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    when(access.find(scope.actor(), scope.team(), scope.task())).thenAnswer(_ -> {
      assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
      return Optional.of(new TaskAccess.TaskInfo(scope.actor(), UUID.randomUUID(), false));
    });
    var files = new Attachments(access, rows, mock(ObjectStorage.class));
    assertTrue(files.list(scope).isEmpty());
    assertThrows(UploadFailure.class, () -> files.download(scope, UUID.randomUUID()));
    verify(access, times(2)).find(scope.actor(), scope.team(), scope.task());
  }
}
