package vedu.teams.infrastructure.http;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import vedu.teams.application.dto.*;
import vedu.teams.application.TeamService;

@RestController
@RequestMapping("/api/teams")
@Tag(name = "Команды")
class TeamController {
  private final TeamService teams;

  TeamController(TeamService teams) { this.teams = teams; }

  private UUID actor(Principal principal) { return UUID.fromString(principal.getName()); }

  record TeamName(@NotBlank @Size(max = 100) @Schema(example = "Разработка") String name) {}
  record AddMember(@NotBlank @Size(min = 3, max = 50) @Schema(example = "mira") String username) {}

  @GetMapping
  @Operation(summary = "Получить команды пользователя и его роль в каждой")
  Page<Team> myTeams(Principal principal, @RequestParam(defaultValue = "20") @Min(1) @Max(50) int first,
                     @RequestParam(required = false) String after) {
    return teams.teams(actor(principal), first, after);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Создать команду и стать её первым участником")
  Team createTeam(Principal principal, @RequestBody @Valid TeamName input) {
    return teams.create(actor(principal), input.name());
  }

  @GetMapping("/{teamId}/members")
  @Operation(summary = "Получить участников для назначения задач и упоминаний")
  Page<UserSummary> members(Principal principal, @PathVariable UUID teamId,
                            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int first,
                            @RequestParam(required = false) String after) {
    return teams.members(actor(principal), teamId, first, after);
  }

  @PostMapping("/{teamId}/members")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Добавить подтверждённого пользователя по логину", description = "Только создатель команды.")
  UserSummary addTeamMember(Principal principal, @PathVariable UUID teamId, @RequestBody @Valid AddMember input) {
    return teams.add(actor(principal), teamId, input.username());
  }

  @DeleteMapping("/{teamId}/members/{userId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Исключить участника", description = "Только создатель. Нельзя исключить себя или участника с открытыми задачами.")
  @ApiResponse(responseCode = "409", description = "OPEN_TASKS",
      content = @Content(mediaType = "application/json", schema = @Schema(implementation = TeamErrors.Blocked.class)))
  void removeTeamMember(Principal principal, @PathVariable UUID teamId, @PathVariable UUID userId) {
    teams.remove(actor(principal), teamId, userId);
  }
}
