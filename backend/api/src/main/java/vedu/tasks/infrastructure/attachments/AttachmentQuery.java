package vedu.tasks.infrastructure.attachments;

import java.security.Principal;
import java.util.List;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;
import vedu.tasks.application.attachments.Attachments;
import vedu.tasks.application.attachments.Upload;
import vedu.tasks.application.dto.TaskDetails;

@Controller
class AttachmentQuery {
  private final Attachments files;

  AttachmentQuery(Attachments files) {
    this.files = files;
  }

  @SchemaMapping(typeName = "TaskDetails", field = "attachments")
  List<Upload.Metadata> attachments(TaskDetails task, Principal principal) {
    return files.list(AttachmentController.scope(principal, task.teamId(), task.card().id()));
  }
}
