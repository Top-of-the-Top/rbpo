package vedu.user.infrastructure;

import java.security.Principal;
import java.util.UUID;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

import vedu.user.application.UserService;
import vedu.user.application.UserService.Profile;

@Controller
class ViewerController {
  private final UserService users;

  ViewerController(UserService users) {
    this.users = users;
  }

  @QueryMapping
  public Profile viewer(Principal actor) {
    return users.profile(UUID.fromString(actor.getName()));
  }

  @MutationMapping
  public Profile updateNotificationPreferences(Principal actor, @Argument boolean enabled) {
    return users.preferences(UUID.fromString(actor.getName()), enabled);
  }
}
