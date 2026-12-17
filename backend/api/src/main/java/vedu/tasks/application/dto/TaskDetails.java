package vedu.tasks.application.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import vedu.tasks.domain.Task.*;
import vedu.teams.application.dto.Page;
import vedu.teams.application.dto.UserSummary;

public record TaskDetails(UUID teamId, TaskCard card, String description, Recurrence recurrence,
                          List<Status> allowedTransitions, List<Action> allowedActions, List<Subtask> subtasks,
                          Page<Comment> comments, Page<Transition> history) {
  public record Subtask(UUID id, String title, boolean done) {}
  public record Comment(UUID id, UserSummary author, String text, Instant createdAt, List<UUID> mentions) {}
  public record Transition(int version, UserSummary actor, Status fromStatus, Status toStatus,
                           String reason, Instant occurredAt) {}
}
