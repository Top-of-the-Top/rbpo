package vedu.teams.infrastructure;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import vedu.auth.application.dto.SessionDetails;
import vedu.teams.application.TeamException;
import vedu.teams.application.ports.TeamMembership;
import vedu.infrastructure.web.ApiError;

@RestController
@Tag(name = "Команды")
class TeamEvents {
  private final TeamMembership teams;
  private final StreamAuthorization authorization;
  private final Set<Stream> streams = ConcurrentHashMap.newKeySet();
  private final ExecutorService dispatcher = Executors.newFixedThreadPool(4, Thread.ofVirtual().factory());

  TeamEvents(TeamMembership teams, StreamAuthorization authorization) {
    this.teams = teams;
    this.authorization = authorization;
  }

  @GetMapping(value = "/api/teams/{teamId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @Operation(summary = "Подписаться на изменения команды", description = "SSE через fetch с Authorization. "
      + "События ready и changed не содержат данных задач. При изменении или переподключении перечитайте доску.")
  @ApiResponse(responseCode = "200", description = "Поток событий команды",
      content = @Content(mediaType = "text/event-stream", schema = @Schema(type = "string", example = "event:changed\ndata:{}\n\n")))
  @ApiResponse(responseCode = "404", description = "NOT_FOUND",
      content = @Content(mediaType = "application/json", schema = @Schema(implementation = ApiError.class)))
  ResponseEntity<?> subscribe(@PathVariable UUID teamId, Authentication actor) throws IOException {
    UUID user = UUID.fromString(actor.getName());
    var stream = new Stream(user, teamId, (SessionDetails) actor.getDetails());
    stream.emitter.send(SseEmitter.event().name("ready").data("{}"));
    try {
      if (!teams.asMember(user, teamId, () -> register(stream))) {
        return ResponseEntity.status(429).contentType(MediaType.APPLICATION_JSON).body(new ApiError("RATE_LIMITED"));
      }
      return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM)
          .header("Cache-Control", "no-store").header("X-Accel-Buffering", "no").body(stream.emitter);
    } catch (TeamException denied) {
      return ResponseEntity.status(404).contentType(MediaType.APPLICATION_JSON).body(new ApiError("NOT_FOUND"));
    } catch (RuntimeException e) {
      stream.close();
      throw e;
    }
  }

  private synchronized boolean register(Stream stream) {
    if (streams.size() >= 500 || streams.stream().filter(s -> s.user.equals(stream.user)).count() >= 5) return false;
    streams.add(stream);
    return true;
  }

  @TransactionalEventListener
  void changed(TeamConfiguration.Changed event) {
    for (Stream s : streams) {
      if (!s.team.equals(event.teamId())) continue;
      if (s.user.equals(event.removedUserId())) s.close();
      else s.dirty.set(true);
    }
  }

  private record Pending(Stream stream, boolean changed) {}

  @Scheduled(fixedDelay = 250)
  void dispatch() {
    var now = Instant.now();
    var pending = new ArrayList<Pending>();
    for (Stream s : streams) {
      if ((s.dirty.get() || !now.isBefore(s.checkAt)) && s.queued.compareAndSet(false, true)) {
        pending.add(new Pending(s, s.dirty.getAndSet(false)));
      }
    }
    if (pending.isEmpty()) return;
    dispatcher.submit(() -> check(pending));
  }

  private void check(List<Pending> pending) {
    try {
      var authorized = authorization.allowed(pending.stream().map(p -> p.stream().viewer()).toList());
      for (var item : pending) {
        Stream s = item.stream();
        if (authorized.contains(s.viewer())) dispatcher.submit(() -> s.refresh(item.changed()));
        else s.close();
      }
    } catch (RuntimeException e) {
      pending.forEach(p -> p.stream().close());
    }
  }

  @PreDestroy
  void stop() {
    dispatcher.shutdownNow();
    streams.forEach(s -> s.emitter.complete());
  }

  private final class Stream {
    final UUID user;
    final UUID team;
    final SessionDetails session;
    final SseEmitter emitter = new SseEmitter(900_000L);
    final AtomicBoolean queued = new AtomicBoolean();
    final AtomicBoolean dirty = new AtomicBoolean();
    final AtomicBoolean closed = new AtomicBoolean();
    volatile Instant checkAt = Instant.now().plusSeconds(3);

    Stream(UUID user, UUID team, SessionDetails session) {
      this.user = user;
      this.team = team;
      this.session = session;
      emitter.onCompletion(() -> streams.remove(this));
      emitter.onTimeout(() -> streams.remove(this));
      emitter.onError(e -> streams.remove(this));
    }

    StreamAuthorization.Viewer viewer() {
      return new StreamAuthorization.Viewer(team, user, session.sessionId());
    }

    void refresh(boolean changed) {
      try {
        if (closed.get() || !streams.contains(this)) return;
        if (!Instant.now().isBefore(session.expiresAt())) {
          close();
          return;
        }
        emitter.send(changed ? SseEmitter.event().name("changed").data("{}") : SseEmitter.event().comment("keepalive"));
        checkAt = Instant.now().plusSeconds(3);
      } catch (IOException | RuntimeException e) {
        close();
      } finally {
        queued.set(false);
      }
    }

    private void close() {
      if (!closed.compareAndSet(false, true)) return;
      streams.remove(this);
      emitter.complete();
    }
  }
}
