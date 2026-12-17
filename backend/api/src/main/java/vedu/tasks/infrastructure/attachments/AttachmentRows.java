package vedu.tasks.infrastructure.attachments;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import vedu.tasks.application.attachments.Upload;
import vedu.tasks.application.ports.AttachmentRepository;
import vedu.tasks.domain.attachments.FileSpec;
import vedu.tasks.domain.attachments.UploadFailure;

@Repository
class AttachmentRows implements AttachmentRepository {
  private final JdbcTemplate db;
  private final TransactionTemplate tx;

  AttachmentRows(JdbcTemplate db, TransactionTemplate tx) {
    this.db = db;
    this.tx = tx;
  }

  public <T> T atomic(Supplier<T> operation) {
    return tx.execute(_ -> operation.get());
  }

  public void onRollback(Runnable action) {
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
      @Override
      public void afterCompletion(int status) {
        if (status == STATUS_ROLLED_BACK) action.run();
      }
    });
  }

  public int count(UUID taskId) {
    return db.queryForObject("SELECT count(*) FROM attachments WHERE task_id=? AND state <> 'DISCARD'",
        Integer.class, taskId);
  }

  public void add(Upload u) {
    db.update("""
        INSERT INTO attachments(id, task_id, uploader_id, file_name, file_size, upload_id, state, expires_at)
        VALUES (?, ?, ?, ?, ?, ?, 'OPEN', ?)
        """, u.id(), u.taskId(), u.uploaderId(), u.file().name(), u.file().size(), u.uploadId(),
        Timestamp.from(u.expiresAt()));
  }

  public Optional<Upload> find(UUID taskId, UUID id) {
    return db.query("SELECT * FROM attachments WHERE task_id=? AND id=? AND state <> 'DISCARD'",
        this::map, taskId, id).stream().findFirst();
  }

  public List<Upload.Metadata> list(UUID taskId) {
    return db.query("SELECT * FROM attachments WHERE task_id=? AND state='READY' ORDER BY created_at, id",
        this::map, taskId).stream().map(Upload::metadata).toList();
  }

  public void bind(UUID id, int number, String digest) {
    if (db.update("""
        INSERT INTO attachment_parts(attachment_id, number, checksum) VALUES (?, ?, ?)
        ON CONFLICT(attachment_id, number) DO UPDATE SET checksum=excluded.checksum
        WHERE attachment_parts.checksum=excluded.checksum
        """, id, number, digest) != 1) throw new UploadFailure(UploadFailure.Code.INTEGRITY_FAILURE);
  }

  public List<String> checksums(UUID id) {
    return db.queryForList("SELECT checksum FROM attachment_parts WHERE attachment_id=? ORDER BY number",
        String.class, id);
  }

  public void ready(UUID id) {
    if (db.update("UPDATE attachments SET state='READY' WHERE id=? AND state='OPEN'", id) != 1) {
      throw new UploadFailure(UploadFailure.Code.UPLOAD_CLOSED);
    }
  }

  public void discard(UUID id) {
    db.update("UPDATE attachments SET state='DISCARD', expires_at=now() WHERE id=?", id);
  }

  List<Upload> garbage() {
    return db.query("""
        UPDATE attachments a SET state='DISCARD', expires_at=now()+interval '1 minute' WHERE id IN (
          SELECT f.id FROM attachments f JOIN tasks t ON t.id=f.task_id
          WHERE (f.state IN ('DISCARD', 'OPEN') AND f.expires_at <= now())
             OR (f.state <> 'DISCARD' AND t.deleted_at IS NOT NULL)
          ORDER BY CASE WHEN f.state='DISCARD' THEN f.expires_at
                        ELSE LEAST(f.expires_at, t.deleted_at) END, f.id
          LIMIT 50 FOR UPDATE OF f SKIP LOCKED
        ) RETURNING a.*
        """, this::map);
  }

  void forget(UUID id) {
    db.update("DELETE FROM attachments WHERE id=? AND state='DISCARD'", id);
  }

  private Upload map(ResultSet row, int ignored) throws SQLException {
    return new Upload(row.getObject("id", UUID.class), row.getObject("task_id", UUID.class),
        row.getObject("uploader_id", UUID.class), new FileSpec(row.getString("file_name"), row.getLong("file_size")),
        row.getString("upload_id"), row.getTimestamp("expires_at").toInstant(), "READY".equals(row.getString("state")));
  }
}
