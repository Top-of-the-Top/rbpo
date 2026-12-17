package vedu.user.infrastructure;

import java.security.Principal;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.*;

import vedu.user.application.UserService;
import vedu.user.application.UserService.Profile;

@Tag(name = "Профиль")
@RestController
@RequestMapping("/api/user")
public class UserController {
  public record Preferences(@NotNull Boolean notificationsEnabled) {}

  private final UserService users;

  public UserController(UserService users) {
    this.users = users;
  }

  @Operation(summary = "Получить свой профиль")
  @GetMapping
  public Profile profile(Principal actor) {
    return users.profile(UUID.fromString(actor.getName()));
  }

  @Operation(summary = "Настроить уведомления о назначении задач")
  @PutMapping("/notifications")
  public Profile preferences(Principal actor, @RequestBody @Valid Preferences input) {
    return users.preferences(UUID.fromString(actor.getName()), input.notificationsEnabled());
  }
}
