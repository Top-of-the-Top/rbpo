package vedu.teams.infrastructure.graphql;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.*;
import org.springframework.stereotype.Controller;
import vedu.teams.application.TeamException;
import vedu.teams.application.TeamService;
import vedu.teams.application.dto.*;

@Controller
public class TeamGraph {
  private final TeamService teams;

  TeamGraph(TeamService teams) { this.teams = teams; }

  public record CreateTeamInput(String name) {}
  public record AddTeamMemberInput(UUID teamId, String username) {}
  public record RemoveTeamMemberInput(UUID teamId, UUID userId) {}
  public record UserError(String code, String field) {}
  public record TeamPayload(Team team, UserError error) {}
  public record MemberPayload(UserSummary member, UserError error) {}
  public record RemovalPayload(boolean removed, List<UUID> blockingTaskIds, boolean hasMore, UserError error) {}

  @QueryMapping
  public Page<Team> myTeams(Principal actor, @Argument int first, @Argument String after) {
    return teams.teams(UUID.fromString(actor.getName()), first, after);
  }

  @QueryMapping
  public Page<UserSummary> teamMembers(Principal actor, @Argument UUID teamId, @Argument int first,
                                       @Argument String after) {
    return teams.members(UUID.fromString(actor.getName()), teamId, first, after);
  }

  @MutationMapping
  public TeamPayload createTeam(Principal actor, @Argument CreateTeamInput input) {
    try {
      return new TeamPayload(teams.create(UUID.fromString(actor.getName()), input.name()), null);
    } catch (TeamException e) {
      return new TeamPayload(null, new UserError(e.code(), "name"));
    }
  }

  @MutationMapping
  public MemberPayload addTeamMember(Principal actor, @Argument AddTeamMemberInput input) {
    try {
      return new MemberPayload(teams.add(UUID.fromString(actor.getName()), input.teamId(), input.username()), null);
    } catch (TeamException e) {
      return new MemberPayload(null, new UserError(e.code(), null));
    }
  }

  @MutationMapping
  public RemovalPayload removeTeamMember(Principal actor, @Argument RemoveTeamMemberInput input) {
    try {
      teams.remove(UUID.fromString(actor.getName()), input.teamId(), input.userId());
      return new RemovalPayload(true, List.of(), false, null);
    } catch (TeamException e) {
      return new RemovalPayload(false, e.blockers(), e.hasMore(), new UserError(e.code(), null));
    }
  }
}
