package vedu.tasks.application.ports;

import java.util.List;
import java.util.UUID;
import vedu.tasks.application.dto.*;
import vedu.tasks.application.dto.Board.*;
import vedu.tasks.application.dto.TaskDetails.*;
import vedu.teams.application.dto.Page;

public interface TaskReader {
  TaskCard card(UUID team, UUID task);
  Board board(UUID team, List<ColumnInput> columns);
  Page<TaskCard> list(UUID team, TaskSort sort, Direction direction, int first, String after);
  List<Subtask> children(UUID task);
  Comment comment(UUID task, UUID id);
  Page<Comment> comments(UUID task, int first, String after);
  Page<Transition> history(UUID task, int first, String after);
}
