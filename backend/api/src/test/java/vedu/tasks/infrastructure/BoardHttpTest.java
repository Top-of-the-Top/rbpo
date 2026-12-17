package vedu.tasks.infrastructure;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verify;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vedu.auth.application.services.SessionService;
import vedu.tasks.application.ports.TaskAccess;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BoardHttpTest {
  @Value("${local.server.port}") int port;
  @Autowired JdbcTemplate db;
  @Autowired SessionService sessions;
  @MockitoSpyBean TaskAccess access;
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private UUID owner, executor, outsider;
  private String teamId, tasks;
  private final Map<UUID, String> tokens = new HashMap<>();
  private final Map<UUID, String> refresh = new HashMap<>();

  private UUID account() {
    UUID id = UUID.randomUUID();
    db.update("""
        INSERT INTO users (id, username, encrypted_email, password_hash, created_at, updated_at, notifications_enabled)
        VALUES (?, ?, ?, 'test-only', now(), now(), false)
        """, id, id.toString(), id.toString());
    var session = sessions.issue(id);
    tokens.put(id, session.accessToken());
    refresh.put(id, session.refreshToken());
    return id;
  }

  private HttpRequest.Builder request(UUID actor, String path) {
    var req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
        .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json");
    if (actor != null) req.header("Authorization", "Bearer " + tokens.get(actor));
    return req;
  }

  private JsonNode call(UUID actor, String verb, String path, Object body, int expected) throws Exception {
    var req = request(actor, path).method(verb, body == null ? HttpRequest.BodyPublishers.noBody()
        : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
    var res = HTTP.send(req.build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(expected, res.statusCode(), res.body());
    return res.body().isEmpty() ? null : JSON.readTree(res.body());
  }

  private JsonNode graph(UUID actor, String query, Map<String, ?> variables) throws Exception {
    return call(actor, "POST", "/graphql", Map.of("query", query, "variables", variables), 200);
  }

  private String create() throws Exception {
    return call(owner, "POST", tasks, Map.of("title", "Test", "description", "", "assigneeId", executor), 201)
        .get("id").asString();
  }

  @BeforeEach
  void setup() throws Exception {
    owner = account();
    executor = account();
    outsider = account();
    teamId = call(owner, "POST", "/teams", Map.of("name", "Board"), 201).get("id").asString();
    call(owner, "POST", "/teams/" + teamId + "/members", Map.of("username", executor), 201);
    tasks = "/teams/" + teamId + "/tasks";
  }

  @Test
  void sr14_authenticatedRequestLimitIsPerUserAcrossSessionsOnTheSameAddress() throws Exception {
    call(outsider, "GET", "/teams", null, 200);
    for (int i = 0; i < 300; i++) {
      call(executor, "GET", "/teams", null, 200);
    }
    var blocked = call(executor, "GET", "/teams", null, 429);
    assertEquals("RATE_LIMITED", blocked.get("code").asString());
    tokens.put(executor, sessions.issue(executor).accessToken());
    call(executor, "POST", "/graphql", Map.of("query", "{ viewer { id } }"), 429);
    call(outsider, "GET", "/teams", null, 200);
    var profile = graph(outsider, "{ viewer { id } }", Map.of());
    assertEquals(outsider.toString(), profile.at("/data/viewer/id").asString());
  }

  @Test
  void sr01_sr05_sr22_sr23_rejectSpoofingUnknownSortAndForeignResources() throws Exception {
    call(null, "GET", tasks, null, 401);
    var spoof = Map.of("title", "T", "description", "", "assigneeId", executor, "authorId", outsider);
    var forged = request(owner, tasks).POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(spoof)));
    var res = HTTP.send(forged.build(), HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() == 201) assertEquals(owner.toString(), JSON.readTree(res.body()).at("/author/id").asString());
    else assertEquals(400, res.statusCode());
    var task = tasks + "/" + create();
    for (String endpoint : List.of("", "/subtasks", "/comments", "/history")) {
      assertEquals(call(outsider, "GET", task + endpoint, null, 404),
          call(owner, "GET", tasks + "/" + UUID.randomUUID() + endpoint, null, 404));
    }
    call(owner, "GET", tasks + "?sort=username%3Bdrop", null, 400);
    call(owner, "GET", tasks + "?after=broken", null, 400);
    var card = call(owner, "GET", task, null, 200);
    assertFalse(card.toString().contains("email"));
    assertFalse(card.toString().contains("password"));
    assertEquals(owner.toString(), card.at("/card/author/id").asString());
  }

  @Test
  void sr02_sr03_sr09_graphAndRestShareTransitionsAndBoardData() throws Exception {
    var task = create();
    String query = """
        query OpenBoard($team: ID!, $task: ID!) {
          board(teamId:$team) {
            columns { status cards { nodes { id title version assignee { id } } pageInfo { endCursor } } }
          }
          task(teamId:$team,taskId:$task) { card { id version } allowedTransitions history { nodes { reason } } }
        }
        """;
    var result = graph(executor, query, Map.of("team", teamId, "task", task));
    assertFalse(result.has("errors"), result::toString);
    assertEquals(4, result.at("/data/board/columns").size());
    assertEquals(task, result.at("/data/board/columns/0/cards/nodes/0/id").asString());
    assertEquals("IN_PROGRESS", result.at("/data/task/allowedTransitions/0").asString());
    String move = """
        mutation MoveTask($input: MoveTaskInput!) { moveTask(input:$input) { task { id status version } error { code } } }
        """;
    var input = Map.of("input", Map.of("teamId", teamId, "taskId", task, "expectedVersion", 0, "toStatus", "IN_PROGRESS"));
    assertEquals("FORBIDDEN_ACTION", graph(owner, move, input).at("/data/moveTask/error/code").asString());
    assertEquals(1, graph(executor, move, input).at("/data/moveTask/task/version").asInt());
    var transitions = tasks + "/" + task + "/transitions";
    call(executor, "POST", transitions, Map.of("expectedVersion", 1, "toStatus", "IN_REVIEW"), 200);
    call(executor, "POST", transitions, Map.of("expectedVersion", 2, "toStatus", "DONE"), 403);
    call(owner, "POST", transitions, Map.of("expectedVersion", 2, "toStatus", "IN_PROGRESS"), 400);
    call(owner, "POST", transitions, Map.of("expectedVersion", 2, "toStatus", "IN_PROGRESS", "reason", "Rework"), 200);
    call(owner, "POST", transitions, Map.of("expectedVersion", 2, "toStatus", "DONE"), 409);
    var hidden = graph(outsider, query, Map.of("team", teamId, "task", task));
    assertEquals("NOT_FOUND", hidden.at("/errors/0/extensions/code").asString(), hidden::toString);
    assertTrue(hidden.at("/data/board").isNull());
    assertTrue(hidden.at("/data/task").isNull());
    assertFalse(hidden.toString().contains("Rework"));
  }

  @Test
  void sr06_sr19_subtasksAndCommentsAreScoped() throws Exception {
    var task = tasks + "/" + create();
    call(executor, "POST", "/teams/" + teamId + "/members", Map.of("username", outsider), 403);
    call(executor, "POST", task + "/subtasks", Map.of("title", "Child", "expectedVersion", 0), 403);
    call(owner, "POST", task + "/subtasks", Map.of("title", "Child", "expectedVersion", 0), 201);
    var child = task + "/subtasks/" + call(executor, "GET", task + "/subtasks", null, 200).at("/0/id").asString();
    call(executor, "PUT", child + "/completion", Map.of("done", true, "expectedVersion", 1), 200);
    var comment = call(executor, "POST", task + "/comments", Map.of("text", "Hello @" + owner), 201);
    var path = task + "/comments/" + comment.get("id").asString();
    call(owner, "DELETE", path, null, 403);
    call(executor, "DELETE", path, null, 204);
    call(owner, "DELETE", child + "?expectedVersion=2", null, 200);
    call(owner, "DELETE", task + "?expectedVersion=3", null, 204);
    call(executor, "GET", task, null, 404);
  }

  @Test
  void sr18_streamDoesNotDiscloseDataAndClosesOnRemoval() throws Exception {
    String events = "/teams/" + teamId + "/events";
    call(outsider, "GET", events, null, 404);
    assertEquals(404, HTTP.send(request(outsider, events).header("Accept", "text/event-stream").GET().build(),
        HttpResponse.BodyHandlers.ofString()).statusCode());
    var stream = HTTP.send(request(executor, events).GET().build(), HttpResponse.BodyHandlers.ofLines());
    assertEquals(200, stream.statusCode());
    try (var body = stream.body()) {
      var lines = body.iterator();
      assertEquals("event:ready", lines.next());
      call(owner, "DELETE", "/teams/" + teamId + "/members/" + executor, null, 204);
      assertTimeoutPreemptively(Duration.ofSeconds(8), () ->
          lines.forEachRemaining(line -> assertFalse(line.contains("changed"))));
    }
    call(executor, "GET", events, null, 404);
  }

  @Test
  void sr06_removalConflictsBoundTaskIdentifiers() throws Exception {
    db.update("""
        INSERT INTO tasks(id,team_id,author_id,assignee_id,title,description)
        SELECT gen_random_uuid(),?,?,?,'Card ' || i, '' FROM generate_series(1,51) AS i
        """, UUID.fromString(teamId), owner, executor);
    String root = "/teams/" + teamId;
    var error = call(owner, "DELETE", root + "/members/" + executor, null, 409);
    assertEquals("OPEN_TASKS", error.get("code").asString());
    assertEquals(50, error.get("blockingTaskIds").size());
    assertTrue(error.get("hasMore").asBoolean());
    call(executor, "GET", root + "/board", null, 200);
  }

  @Test
  void sr18_rejoiningDoesNotReviveAnOldSubscription() throws Exception {
    String root = "/teams/" + teamId;
    var stream = HTTP.send(request(executor, root + "/events").GET().build(), HttpResponse.BodyHandlers.ofLines());
    assertEquals(200, stream.statusCode());
    try (var body = stream.body()) {
      var lines = body.iterator();
      assertEquals("event:ready", lines.next());
      call(owner, "DELETE", root + "/members/" + executor, null, 204);
      call(owner, "POST", root + "/members", Map.of("username", executor), 201);
      assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
          lines.forEachRemaining(line -> assertFalse(line.contains("changed"))));
    }
  }

  @Test
  void sr18_streamEmitsOnlyInvalidationAndClosesOnLogout() throws Exception {
    String events = "/teams/" + teamId + "/events";
    var response = HTTP.send(request(executor, events).GET().build(), HttpResponse.BodyHandlers.ofLines());
    assertEquals(200, response.statusCode());
    try (var body = response.body()) {
      var lines = body.iterator();
      assertEquals("event:ready", lines.next());
      create();
      assertTimeoutPreemptively(Duration.ofSeconds(8), () -> {
        while (lines.hasNext()) {
          if (lines.next().equals("event:changed")) {
            assertEquals("data:{}", lines.next());
            return;
          }
        }
        fail("No invalidation received");
      });
      call(executor, "POST", "/auth/logout", Map.of("refreshToken", refresh.get(executor)), 204);
      create();
      assertTimeoutPreemptively(Duration.ofSeconds(8), () ->
          lines.forEachRemaining(line -> assertFalse(line.contains("changed"))));
    }
  }

  @Test
  void graphTeamsAndTasksSupportNamedInputsAndScopedPagination() throws Exception {
    String createTeam = """
        mutation CreateTeam($input: CreateTeamInput!) { createTeam(input: $input) { team { id myRole } error { code } } }
        """;
    var group = graph(owner, createTeam, Map.of("input", Map.of("name", "Research")));
    assertEquals("CREATOR", group.at("/data/createTeam/team/myRole").asString(), group::toString);
    String id = group.at("/data/createTeam/team/id").asString();
    String add = """
        mutation AddMember($input: AddTeamMemberInput!) {
          addTeamMember(input: $input) { member { id username } error { code } }
        }
        """;
    for (UUID who : List.of(executor, outsider)) {
      var added = graph(owner, add, Map.of("input", Map.of("teamId", id, "username", who)));
      assertEquals(who.toString(), added.at("/data/addTeamMember/member/id").asString(), added::toString);
    }
    String createTask = """
        mutation CreateTask($input: CreateTaskInput!) { createTask(input:$input) { task { id dueDate priority } error { code } } }
        """;
    var created = graph(owner, createTask, Map.of("input", Map.of("teamId", id, "title", "Review", "description", "",
        "assigneeId", executor, "dueDate", "2028-01-31")));
    assertEquals("NORMAL", created.at("/data/createTask/task/priority").asString(), created::toString);
    assertEquals("2028-01-31", created.at("/data/createTask/task/dueDate").asString());
    String task = created.at("/data/createTask/task/id").asString();
    String assign = """
        mutation Assign($input: ReassignTaskInput!) { reassignTask(input:$input) { task { assignee { id } } error { code } } }
        """;
    var assigned = graph(owner, assign, Map.of("input", Map.of("teamId", id, "taskId", task,
        "expectedVersion", 0, "assigneeId", outsider)));
    assertEquals(outsider.toString(), assigned.at("/data/reassignTask/task/assignee/id").asString(), assigned::toString);
    var query = """
        query OpenTeam($id: ID!, $columns: [BoardColumnInput!]) {
          myTeams { nodes { id } }
          teamMembers(teamId:$id) { nodes { username } }
          taskList(teamId:$id) { nodes { id } }
          board(teamId:$id,columns:$columns) { columns { status cards { nodes { id } } } }
        }
        """;
    var viewed = graph(executor, query, Map.of("id", id, "columns", List.of(Map.of("status", "TODO"))));
    assertFalse(viewed.has("errors"), viewed::toString);
    assertEquals(task, viewed.at("/data/board/columns/0/cards/nodes/0/id").asString());
    assertEquals(task, viewed.at("/data/taskList/nodes/0/id").asString());
    assertEquals(3, viewed.at("/data/teamMembers/nodes").size());
    var remove = """
        mutation Remove($input: RemoveTeamMemberInput!) {
          removeTeamMember(input:$input) { removed blockingTaskIds error { code } }
        }
        """;
    var blocked = graph(owner, remove, Map.of("input", Map.of("teamId", id, "userId", outsider)));
    assertEquals("OPEN_TASKS", blocked.at("/data/removeTeamMember/error/code").asString());
    assertEquals(task, blocked.at("/data/removeTeamMember/blockingTaskIds/0").asString());
  }

  @Test
  void sr06_graphAndRestAgreeOnMembershipFailuresAndRevokeReadAccess() throws Exception {
    String mutation = """
        mutation Check($team:ID!,$login:String!,$member:ID!) {
          createTeam(input:{name:" "}) { team { id } error { code field } }
          addTeamMember(input:{teamId:$team, username:$login}) { member { id } error { code } }
          removeTeamMember(input:{teamId:$team, userId:$member}) { removed hasMore blockingTaskIds error { code } }
        }
        """;
    var input = Map.of("team", teamId, "login", executor, "member", executor);
    var denied = graph(executor, mutation, input);
    assertEquals("FORBIDDEN_ACTION", denied.at("/data/removeTeamMember/error/code").asString(), denied::toString);
    assertEquals("FORBIDDEN_ACTION", denied.at("/data/addTeamMember/error/code").asString());
    var duplicate = call(owner, "POST", "/teams/" + teamId + "/members", Map.of("username", executor), 409);
    assertEquals("ALREADY_MEMBER", duplicate.at("/code").asString());
    var result = graph(owner, mutation, input);
    assertFalse(result.has("errors"), result::toString);
    assertEquals("INVALID_INPUT", result.at("/data/createTeam/error/code").asString());
    assertEquals("name", result.at("/data/createTeam/error/field").asString());
    assertEquals("ALREADY_MEMBER", result.at("/data/addTeamMember/error/code").asString());
    assertTrue(result.at("/data/removeTeamMember/removed").asBoolean());
    assertFalse(result.at("/data/removeTeamMember/hasMore").asBoolean());
    assertTrue(result.at("/data/removeTeamMember/blockingTaskIds").isEmpty());
    call(executor, "GET", tasks, null, 404);
  }

  @Test
  void sr22_graphReturnsFieldErrorsForInvalidInputAndHidesUnknownTasks() throws Exception {
    String query = """
        query Read($team:ID!,$task:ID!) {
          board(teamId:$team,columns:[{status:TODO},{status:TODO}]) { teamId }
          task(teamId:$team,taskId:$task) { card { id } }
        }
        """;
    var invalid = graph(owner, query, Map.of("team", teamId, "task", UUID.randomUUID()));
    var errors = invalid.get("errors");
    assertEquals(2, errors.size(), invalid::toString);
    assertEquals(Set.of("NOT_FOUND", "INVALID_INPUT"), Set.of(
        errors.at("/0/extensions/code").asString(), errors.at("/1/extensions/code").asString()));
    var create = """
        mutation Create($in:CreateTaskInput!){ createTask(input:$in){task {id} error {code field}} }
        """;
    var args = Map.of("teamId", teamId, "assigneeId", executor, "title", "T", "description", "", "dueDate", "2029-02-29");
    var badDate = graph(owner, create, Map.of("in", args));
    assertEquals("INVALID_INPUT", badDate.at("/data/createTask/error/code").asString());
    assertEquals("dueDate", badDate.at("/data/createTask/error/field").asString());
    assertTrue(call(owner, "GET", tasks, null, 200).get("nodes").isEmpty());
  }

  @Test
  void sr02_graphRejectsInvalidVersionsAndOverlongReasonsBeforeChangingStatus() throws Exception {
    String task = create();
    String mutation = "mutation Update($in:MoveTaskInput!){ moveTask(input:$in){task { version } error {code} } }";
    for (var input : List.of(
        Map.of("teamId", teamId, "taskId", task, "expectedVersion", 0, "toStatus", "IN_PROGRESS",
            "reason", "x".repeat(2001)),
        Map.of("teamId", teamId, "taskId", task, "expectedVersion", -1, "toStatus", "IN_PROGRESS"))) {
      var result = graph(executor, mutation, Map.of("in", input));
      assertEquals("INVALID_INPUT", result.at("/data/moveTask/error/code").asString(), result::toString);
    }
    assertEquals("TODO", call(owner, "GET", tasks + "/" + task, null, 200).at("/card/status").asString());
  }

  @Test
  void documentedBoardQueriesRoundTrip() throws Exception {
    String task = create();
    var columns = List.of(Map.of("status", "TODO", "first", 20));
    var opened = graph(executor, document("OpenBoard"), Map.of("teamId", teamId, "columns", columns));
    assertFalse(opened.has("errors"), opened::toString);
    assertEquals(task, opened.at("/data/board/columns/0/cards/nodes/0/id").asString());
    var input = Map.of("teamId", teamId, "taskId", task, "expectedVersion", 0, "toStatus", "IN_PROGRESS");
    var moved = graph(executor, document("MoveTask"), Map.of("input", input));
    assertEquals("IN_PROGRESS", moved.at("/data/moveTask/task/status").asString(), moved::toString);
    var details = graph(owner, document("OpenTask"), Map.of("teamId", teamId, "taskId", task));
    assertFalse(details.has("errors"), details::toString);
    assertEquals("TODO", details.at("/data/task/history/nodes/0/fromStatus").asString());
    assertTrue(details.at("/data/task/attachments").isArray());
  }

  private String document(String name) throws Exception {
    try (var in = getClass().getResourceAsStream("/contracts/" + name + ".graphql")) {
      return new String(Objects.requireNonNull(in).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
    }
  }

  @Test
  void sr23_graphChargesAliasesForEachAttachmentLookupBeforeReadingData() throws Exception {
    String task = create();
    var variables = Map.of("teamId", teamId, "taskId", task);
    var ordinary = graph(owner, document("OpenTask"), variables);
    assertFalse(ordinary.has("errors"), ordinary::toString);
    assertTrue(ordinary.at("/data/task/attachments").isArray());
    String aliases = java.util.stream.IntStream.range(0, 10)
        .mapToObj(i -> "a" + i + ":attachments { id }").collect(java.util.stream.Collectors.joining(" "));
    String query = "query Many($teamId:ID!,$taskId:ID!){task(teamId:$teamId,taskId:$taskId){" + aliases + "}}";
    var rejected = graph(owner, query, variables);
    verify(access).find(owner, UUID.fromString(teamId), UUID.fromString(task));
    assertTrue(rejected.has("errors"), rejected::toString);
    assertTrue(rejected.path("data").isMissingNode() || rejected.path("data").isNull());
  }

  @Test
  void sr23_graphRejectsExcessiveAliasesBadArgumentsAndPrivateFields() throws Exception {
    String aliases = java.util.stream.IntStream.range(0, 12)
        .mapToObj(i -> "b" + i + ": board(teamId:$team){teamId}").collect(java.util.stream.Collectors.joining(" "));
    var heavy = graph(owner, "query Heavy($team:ID!) {" + aliases + "}", Map.of("team", teamId));
    assertTrue(heavy.has("errors"), heavy::toString);
    String privateFields = "query Private { viewer { id encryptedEmail passwordHash } }";
    var invalid = graph(owner, privateFields, Map.of());
    assertTrue(invalid.has("errors"));
    assertFalse(invalid.has("data"));
    String bad = "query Bad($team:ID!) { board(teamId:$team, columns:[{status:TODO,first:999}]) { teamId } }";
    var rejected = graph(owner, bad, Map.of("team", teamId));
    assertEquals("INVALID_INPUT", rejected.at("/errors/0/extensions/code").asString());
    assertFalse(rejected.toString().contains("Exception"));
    String query = "query Input($team:ID!) { board(teamId:$team) { teamId } }";
    var malformed = graph(owner, query, Map.of("team", "invalid"));
    assertEquals("INVALID_INPUT", malformed.at("/errors/0/extensions/code").asString(), malformed::toString);
  }

  @Test
  void sr21_commentIsDataInJsonAndPlainTextForTheClient() throws Exception {
    var path = tasks + "/" + create() + "/comments";
    String text = "<script>alert(1)</script>";
    call(executor, "POST", path, Map.of("text", text), 201);
    var res = HTTP.send(request(owner, path).GET().build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(200, res.statusCode());
    assertTrue(res.headers().firstValue("Content-Type").orElseThrow().startsWith("application/json"));
    assertEquals("nosniff", res.headers().firstValue("X-Content-Type-Options").orElseThrow());
    assertEquals(text, JSON.readTree(res.body()).at("/nodes/0/text").asString());
  }

  @Test
  void sr19_cardShowsOnlyActionsAllowedForThisRole() throws Exception {
    String task = create();
    String card = tasks + "/" + task;
    var ownerCard = call(owner, "GET", card, null, 200);
    assertTrue(ownerCard.at("/allowedActions").toString().contains("REASSIGN"));
    assertFalse(call(executor, "GET", card, null, 200).at("/allowedActions").toString().contains("REASSIGN"));
    call(executor, "POST", card + "/transitions", Map.of("expectedVersion", 0, "toStatus", "IN_PROGRESS"), 200);
    assertFalse(call(owner, "GET", card, null, 200).at("/allowedActions").toString().contains("REASSIGN"));
  }

  @Test
  void sr04_restEditingReassignmentRecurrenceAndReordering() throws Exception {
    call(owner, "GET", "/teams", null, 200);
    call(owner, "GET", "/teams/" + teamId + "/members", null, 200);
    call(owner, "POST", "/teams/" + teamId + "/members", Map.of("username", outsider), 201);
    var task = tasks + "/" + create();
    var update = Map.of("title", "New", "description", "Details", "priority", "HIGH",
        "recurrence", "NONE", "dueDate", "2027-12-01", "expectedVersion", 0);
    call(executor, "PUT", task, update, 403);
    call(owner, "PUT", task, update, 200);
    call(owner, "PUT", task + "/recurrence", Map.of("expectedVersion", 1, "recurrence", "DAILY"), 200);
    call(owner, "PUT", task + "/assignee", Map.of("expectedVersion", 2, "assigneeId", outsider), 200);
    var board = call(owner, "GET", "/teams/" + teamId + "/board?status=TODO&first=5", null, 200);
    assertEquals(outsider.toString(), board.at("/columns/0/cards/nodes/0/assignee/id").asString());
    assertEquals(1, board.get("columns").size());
    var list = call(owner, "GET", tasks + "?sort=TITLE&direction=DESC", null, 200);
    assertEquals("New", list.at("/nodes/0/title").asString());
    for (int i = 3; i < 5; i++) call(owner, "POST", task + "/subtasks", Map.of("title", "C" + i, "expectedVersion", i), 201);
    var children = call(owner, "GET", task + "/subtasks", null, 200);
    String first = children.at("/0/id").asString(), second = children.at("/1/id").asString();
    call(owner, "PUT", task + "/subtasks/" + first, Map.of("title", "updated", "expectedVersion", 5), 200);
    call(owner, "PUT", task + "/subtasks/order", Map.of("ids", List.of(first, first), "expectedVersion", 6), 400);
    call(owner, "PUT", task + "/subtasks/order", Map.of("ids", List.of(second, first), "expectedVersion", 6), 200);
    assertEquals("updated", call(owner, "GET", task + "/subtasks", null, 200).at("/1/title").asString());
    call(owner, "GET", task + "/history", null, 200);
    call(owner, "GET", task + "/comments", null, 200);
  }
}
