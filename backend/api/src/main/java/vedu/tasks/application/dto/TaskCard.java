package vedu.tasks.application.dto;

import java.time.LocalDate;
import java.util.UUID;
import vedu.tasks.domain.Task.*;
import vedu.teams.application.dto.UserSummary;

public record TaskCard(UUID id, String title, Status status, int version, UserSummary assignee,
                       UserSummary author, Priority priority, LocalDate dueDate, boolean overdue,
                       int subtaskCount, int completedSubtasks, boolean hasComments, boolean hasAttachments) {}
