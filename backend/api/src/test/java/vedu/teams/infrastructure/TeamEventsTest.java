package vedu.teams.infrastructure;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import vedu.auth.application.dto.SessionDetails;
import vedu.teams.application.TeamService;
import vedu.teams.application.dto.Team;
import vedu.teams.application.ports.*;

class TeamEventsTest {
  private final UUID user = UUID.randomUUID(), team = UUID.randomUUID();
  private final TeamStore store = mock(TeamStore.class);

  @Test
  void sr18_evictionAtMembershipLockReleaseCannotMissTheNewStream() throws Exception {
    var locked = new AtomicBoolean();
    var eviction = new AtomicReference<Runnable>();
    var teams = new TeamService(store, mock(Changes.class), new Transactions() {
      public <T> T run(Supplier<T> operation) {
        locked.set(true);
        try {
          return operation.get();
        } finally {
          locked.set(false);
          var pending = eviction.getAndSet(null);
          if (pending != null) pending.run();
        }
      }
    });
    var events = new TeamEvents(teams, mock(StreamAuthorization.class));
    var actor = mock(Authentication.class);
    when(actor.getName()).thenReturn(user.toString());
    when(actor.getDetails()).thenReturn(new SessionDetails("session", Instant.now().plusSeconds(120)));
    Runnable remove = () -> events.changed(new TeamConfiguration.Changed(team, user));
    when(store.membership(user, team, false)).thenAnswer(invocation -> {
      if (locked.get()) eviction.set(remove);
      else remove.run();
      return Optional.of(Team.Role.MEMBER);
    }).thenReturn(Optional.of(Team.Role.MEMBER));
    try {
      events.subscribe(team, actor);
      for (int i = 0; i < 5; i++) {
        assertEquals(200, events.subscribe(team, actor).getStatusCode().value());
      }
      assertEquals(429, events.subscribe(team, actor).getStatusCode().value());
      remove.run();
      assertEquals(200, events.subscribe(team, actor).getStatusCode().value());
    } finally {
      events.stop();
    }
  }
}
