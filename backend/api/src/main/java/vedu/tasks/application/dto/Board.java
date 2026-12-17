package vedu.tasks.application.dto;

import java.util.List;
import java.util.UUID;
import vedu.tasks.domain.Task.Status;
import vedu.teams.application.dto.Page;

public record Board(UUID teamId, List<Column> columns) {
  public record Column(Status status, Page<TaskCard> cards) {}
  public record ColumnInput(Status status, int first, String after) {}
  public enum TaskSort { CREATED, TITLE, STATUS, PRIORITY, ASSIGNEE, AUTHOR, DUE_DATE }
  public enum Direction { ASC, DESC }
}
