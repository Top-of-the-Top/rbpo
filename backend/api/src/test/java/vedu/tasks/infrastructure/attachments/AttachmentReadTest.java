package vedu.tasks.infrastructure.attachments;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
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
  @Autowired ThreadPoolTaskScheduler scheduler;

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

  @Test
  void storageCleanupAndMailConfirmsCannotOccupyEverySseSchedulerThread() {
    assertTrue(scheduler.getScheduledThreadPoolExecutor().getCorePoolSize() >= 3);
  }

  @Test
  void sr18VerifiesRightsAfterRemoteBeginWithoutHoldingTheDatabaseTransaction() {
    var access = mock(TaskAccess.class);
    var scope = new Attachments.Scope(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    var storage = mock(ObjectStorage.class);
    var initial = Optional.of(new TaskAccess.TaskInfo(scope.actor(), UUID.randomUUID(), false));
    when(access.lock(scope.actor(), scope.team(), scope.task())).thenReturn(initial);
    when(storage.begin(any())).thenAnswer(_ -> {
      assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
      when(access.lock(scope.actor(), scope.team(), scope.task())).thenReturn(Optional.empty());
      return "session";
    });
    var files = new Attachments(access, rows, storage);
    assertEquals(UploadFailure.Code.NOT_FOUND, assertThrows(UploadFailure.class,
        () -> files.begin(scope, "work.txt", 5)).code());
    verify(storage).discard(argThat(u -> "session".equals(u.uploadId()) && u.taskId().equals(scope.task())));
  }
}
