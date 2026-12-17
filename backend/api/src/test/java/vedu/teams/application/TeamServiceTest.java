package vedu.teams.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import vedu.teams.application.dto.*;
import vedu.teams.application.ports.*;

class TeamServiceTest {
  final UUID actor = UUID.randomUUID(), team = UUID.randomUUID(), other = UUID.randomUUID();
  final TeamStore store = mock(TeamStore.class);
  final Changes changes = mock(Changes.class);
  final TeamService service = new TeamService(store, changes, new Transactions() {
    public <T> T run(java.util.function.Supplier<T> action) { return action.get(); }
  });

  @Test
  void sr01_nonMemberCannotReadOrWrite() {
    assertEquals("NOT_FOUND", assertThrows(TeamException.class, () -> service.members(actor, team, 20, null)).code());
    assertEquals("NOT_FOUND", assertThrows(TeamException.class, () -> service.add(actor, team, "Sam")).code());
    verify(store, never()).findUser(any());
  }

  @Test
  void sr06_creatorOnlyAndActiveTasksBlockRemoval() {
    when(store.membership(actor, team, true)).thenReturn(Optional.of(Team.Role.MEMBER));
    assertThrows(TeamException.class, () -> service.add(actor, team, "Sam"));
    assertThrows(TeamException.class, () -> service.remove(actor, team, other));
    when(store.membership(actor, team, true)).thenReturn(Optional.of(Team.Role.CREATOR));
    when(store.membership(other, team, false)).thenReturn(Optional.of(Team.Role.MEMBER));
    when(store.findUser("Sam")).thenReturn(Optional.of(new UserSummary(other, "Sam", "Sam")));
    when(store.add(team, other)).thenReturn(true);
    assertEquals(other, service.add(actor, team, "Sam").id());
    assertThrows(TeamException.class, () -> service.remove(actor, team, actor));
    when(store.blockers(team, other)).thenReturn(List.of(UUID.randomUUID()));
    assertEquals("OPEN_TASKS", assertThrows(TeamException.class, () -> service.remove(actor, team, other)).code());
    verify(store, never()).remove(any(), any());
    when(store.blockers(team, other)).thenReturn(List.of());
    service.remove(actor, team, other);
    verify(changes).record(actor, team, null, "MEMBER_REMOVED", other);
  }

  @Test
  void sr22_teamCursorsRejectNonCanonicalAndNonUuidKeys() {
    String scope = "teams:" + actor;
    for (String value : List.of("1-2-3-4-5", "bad", "", "a\0b")) {
      assertEquals("INVALID_INPUT", assertThrows(TeamException.class,
          () -> service.teams(actor, 10, Page.encode(scope, value))).code());
    }
    verifyNoInteractions(store);
    String next = Page.encode(scope, other.toString());
    assertTrue(service.teams(actor, 10, next).nodes().isEmpty());
    verify(store).teams(actor, 11, other);
  }

  @Test
  void sr06_invalidNamesOrLoginsCannotChangeTeamMembership() {
    for (String name : java.util.Arrays.asList(null, "  ", "x".repeat(101), "abc\0")) {
      assertThrows(TeamException.class, () -> service.create(actor, name));
    }
    when(store.membership(actor, team, true)).thenReturn(Optional.of(Team.Role.CREATOR));
    assertThrows(TeamException.class, () -> service.add(actor, team, null));
    assertThrows(TeamException.class, () -> service.add(actor, team, "invalid login"));
    assertEquals("USER_NOT_FOUND", assertThrows(TeamException.class, () -> service.add(actor, team, "guest")).code());
    verify(store, never()).add(any(), any());
    verifyNoInteractions(changes);
    assertEquals("New team", service.create(actor, "  New team  ").name());
  }

  @Test
  void cursorsRespectScopeLimitsAndDuplicates() {
    String value = Page.encode("A", "α||β");
    assertEquals("α||β", Page.decode("A", value));
    assertThrows(TeamException.class, () -> Page.decode("B", value));
    assertThrows(TeamException.class, () -> Page.decode("A", "???"));
    assertThrows(TeamException.class, () -> Page.decode("A", "x".repeat(2049)));
    assertThrows(TeamException.class, () -> Page.decode("A", Page.encode("A", "ab") + "=="));
    assertThrows(TeamException.class, () -> Page.checkSize(51));
    assertThrows(TeamException.class, () -> Page.checkSize(0));
  }
}
