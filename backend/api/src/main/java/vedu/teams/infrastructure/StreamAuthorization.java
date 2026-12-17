package vedu.teams.infrastructure;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import vedu.auth.application.ports.RefreshTokenStore;

@Component
class StreamAuthorization {
  record Viewer(UUID team, UUID user, String sessionId) {}

  private final RefreshTokenStore sessions;
  private final JdbcTemplate db;

  StreamAuthorization(RefreshTokenStore sessions, JdbcTemplate db) {
    this.sessions = sessions;
    this.db = db;
  }

  Set<Viewer> allowed(List<Viewer> viewers) {
    var active = sessions.findAll(viewers.stream().map(Viewer::sessionId).distinct().toList());
    var candidates = viewers.stream().filter(v -> {
      var session = active.get(v.sessionId());
      return session != null && session.userId().equals(v.user());
    }).toList();
    if (candidates.isEmpty()) return Set.of();

    UUID[] teams = candidates.stream().map(Viewer::team).toArray(UUID[]::new);
    UUID[] users = candidates.stream().map(Viewer::user).toArray(UUID[]::new);
    Long[] versions = candidates.stream().map(v -> active.get(v.sessionId()).credentialVersion()).toArray(Long[]::new);
    return new HashSet<>(db.query("""
        SELECT s.idx FROM unnest(?::uuid[],?::uuid[],?::bigint[]) WITH ORDINALITY AS s(team,user_id,version,idx)
        JOIN team_members m ON m.team_id=s.team AND m.user_id=s.user_id
        JOIN users u ON u.id=s.user_id AND u.credential_version=s.version
        """, (r, i) -> candidates.get(r.getInt(1) - 1), teams, users, versions));
  }
}
