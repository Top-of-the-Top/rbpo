# AGENTS.md — Vedu

Repository instructions for Codex and contributors.

## Where to look

| About to… | Read |
|---|---|
| touch any code | §3 principles, §4 TDD, §5 tool authority |
| find where something lives | §2 map, `docs/ARCHITECTURE.md` |
| add behavior | `docs/USE_CASES.md` §4.1 (use cases), §1 boundary |
| touch status transitions or roles | §3 domain, `docs/USE_CASES.md` §4.1.2 matrices |
| touch security-relevant code | `docs/SECURITY_REQUIREMENTS.md` (SR-*) |
| open a branch / commit / MR | §6 git-flow |
| file a ticket / epic / close work | §7 board, skills in §9 |
| log AI usage | §10, `AI_USAGE.md` |

Work on task branches and use a merge request for changes targeting `main`. Report verification based on commands you actually ran and inspected.

## 1. Product boundary (do not expand)
- Vedu — small-team task tracker. Author creates a task, assigns an executor, then accepts the result or returns it for rework. Board with fixed columns; drag-and-drop status changes, **server validates every transition**.
- Fixed statuses only. No custom columns, no arbitrary transition schemas.
- No sprints, epics (as a product feature), Gantt, time tracking, estimates, reports.
- In scope beyond the core lifecycle: subtasks, recurring tasks, List view alongside Board (two views only), comments with @mentions, file attachments, real-time board updates, login + email + password with one-time code. Rework reason is a separate mandatory field, not a comment.
- Not in scope: custom fields, task templates, guest/external access, external integrations, OAuth.
- Use cases: `docs/USE_CASES.md` §4.1 — check before adding behavior.
- Roles only: author / executor / team member / team creator.

## 2. Repo map

| Path | What | Notes |
|---|---|---|
| `backend/` | Gradle multi-module, Java 25, Spring Boot 4.1 | `settings.gradle.kts`, wrapper `./gradlew` |
| `backend/api/` | Spring MVC API | REST, GraphQL, SSE. PostgreSQL through JDBC + Flyway, Redis challenges and sessions, RabbitMQ publisher, private MinIO objects |
| `backend/worker/` | Spring Boot consumer | `vedu.notifications` gets jobs from RabbitMQ, resolves letters through the private API, then sends via SMTP. No DB, JWT or email encryption keys |
| `backend/shared/` | Library used by API and worker | `vedu.shared.broker` holds message contracts and RabbitMQ topology. Keep business logic out |
| `.gitlab-ci.yml` | Build and security checks | Test services, Semgrep, Trivy and Gitleaks. See [checks](docs/ARCHITECTURE.md#проверки) |
| `frontend/` | React + TypeScript + Vite | `npm` scripts in `package.json` |
| `docker-compose.yml` | TLS proxy, API, worker, PostgreSQL, Redis, RabbitMQ, MinIO | `docker-compose.dev.yml` adds Mailpit and enables API docs |
| `.env.example` | Runtime variable names | Never commit credentials. Generate disposable local keys with `sh deploy/init-dev.sh` as described in `docs/DELIVERY.md` |
| `docs/` | Product and implementation | `USE_CASES.md`, `SECURITY_REQUIREMENTS.md`, `THREAT_MODEL.md`, `DESIGN_DECISIONS.md`, `ARCHITECTURE.md`, `BACKEND_API.md`, `DELIVERY.md`. PROJECT.md at root is the product passport |
| `.agents/skills/` | Codex workflows invoked with `$skill-name` | §9 |
| `.codex/` | project hooks and GitLab helpers | §9 |
| `AI_USAGE.md` | log of substantive AI use | assignment requirement, rules §10 |
| `CONTRIBUTIONS.md` | team contribution log, codes M3/A100/E95 | EK1 requirement |

## 3. Architecture & principles (required)

**Domain (ubiquitous language):** Team, Membership, Task, Subtask, Status, Transition, RecurrenceRule, Comment, Mention, Attachment, User, OneTimeCode, Session. Task is the core aggregate; it guards its own invariants.

**Task lifecycle (server-owned, `docs/USE_CASES.md` §4.1.2):**
`TODO → IN_PROGRESS` (executor) · `IN_PROGRESS → IN_REVIEW` (executor) · `IN_REVIEW → DONE` (author) · `IN_REVIEW → IN_PROGRESS` (author, reason required). Anything else rejected; `DONE` is terminal. Author ≠ executor. Check order: authenticated → team member → role allows → data valid → state allows. Non-members see team objects as nonexistent. Actor always comes from the session, never the request body.

**Modular monolith, Clean Architecture per module.** Dependencies point inward: `infrastructure → application → domain`.
```
backend/api/src/main/java/vedu/<module>/        # auth, user, teams, tasks
├── domain/             # entities, value objects, domain errors; NO Spring/JPA/Redis/HTTP imports
│   └── errors/
├── application/        # use-cases
│   ├── services/       # orchestrate domain logic
│   ├── ports/          # interfaces the services depend on (repositories, hasher, encrypter, ...)
│   ├── dto/            # request/response/command types
│   └── errors/
└── infrastructure/     # adapters implementing ports
    ├── http/           # controllers (thin: parse → service → map)
    ├── errors/         # exception → HTTP mapping (@RestControllerAdvice)
    ├── redis/ crypto/ persistence/   # per-technology adapters
backend/shared/          # separate Gradle module, tech used by api and worker (broker/api + broker/internal)
```
- **DDD.** Business rules live in domain/application, never in controllers or SQL. Infrastructure implements ports; domain never imports Spring, JPA, Redis, AMQP, Jackson.
- **Clean Architecture.** No framework/DB/broker type in application or domain signatures. Cross boundaries via ports + plain types. Map JDBC rows to application or domain types in the persistence adapter.
- **SOLID.** Small client-specific ports (several narrow over one fat); inject via constructor; extend by adding implementations.
- **GRASP.** Controllers stay thin; services coordinate; logic sits with the type that owns the data.
- **DRY / Clean Code.** One source of truth per concept; self-explanatory names, early returns, no dead code, no premature abstraction; fail closed on security paths; make illegal states unrepresentable.
- **Cross-module access** only via the other module's `application` API (service/port), never its `infrastructure` or `domain` internals. A module may not import another's `infrastructure`.
- **Layout.** If a directory exceeds ~7 siblings, group by domain concern into subpackages.
- Pragmatic exception to a rule → say so in the MR and keep it local.

## 4. TDD (required)

Use Red → Green → Refactor for behavior changes and bug fixes.
1. Write a failing test first; **run it and see it fail for the right reason** before writing production code.
2. Minimal code to pass. Refactor with tests green.
3. Bug fix = reproduction test first (must fail on old code), then fix.
- Every new/changed behavior needs ≥1 happy-path test and ≥1 primary-failure test (invalid input, forbidden role, illegal transition, downstream error). One-line pass-throughs exempt.
- **Transition rules:** table-driven test over the full role × from-status × to-status matrix (`docs/USE_CASES.md` §4.1.2). A new status or role means the matrix test changes first.
- Layering of tests: domain = plain JUnit (no Spring); application = JUnit + Mockito over ports; infrastructure = `@WebMvcTest` / slice tests; Testcontainers/integration only where an adapter's real behavior matters (JDBC, Flyway, Redis, RabbitMQ, MinIO).
- Security-relevant behavior (SR-01…SR-09) has a negative test per requirement; mention the SR id in the test name.
- Never delete/disable/loosen a failing test to go green. Fix the cause.

## 5. Tool authority

Tools are the source of truth, not reading code and guessing. Run, read output, then claim.
- Backend: `cd backend && ./gradlew test` (all) · `./gradlew :api:test --tests '<FQCN>'` (targeted) · `./gradlew build`.
- Frontend: `cd frontend && npm run lint && npm run build` (+ `npm test` once it exists).
- Stack up: follow `docs/DELIVERY.md`. The API tests require the isolated services and keys described in [checks](docs/ARCHITECTURE.md#проверки). Use synthetic values in a disposable configuration when testing locally.
- Local gate = touched module only; widen if shared code (`shared/`, build files, compose) changed.
- Never bypass a failing gate (`--no-verify`, `@Disabled`, `@SuppressWarnings` to hide a real issue). Diagnose the cause; if the gate is wrong, say so in the MR.
- Never fabricate results. Cannot run it → say so.
- Mutating tools in `.codex/tools/` re-read the object after writing and compare with intent; keep this when adding tools.

## 6. Git-flow
- **Trunk-based development.** `main` is the trunk and the only long-lived branch. One feature = one ticket = one short-lived branch = one MR; merge back to `main` quickly, keep branches small, no long-lived feature or integration branches. Unrelated work goes on its own branch (use `git worktree` when the current tree is dirty).
- **Never commit to `main`.** The Codex branch hook blocks patches targeting `main` and `master` when enabled.
- Branches: `feat/<area>/<slug>`, `fix/<area>/<slug>`, `chore/<slug>`, `docs/<slug>` (area = backend/frontend/deploy).
- Commits: Conventional Commits (`feat(auth): …`, `fix(task): …`), reference `#NN`. **All commits and MRs are authored as the developer only.** Never add `Co-Authored-By`, "Generated with …" or any other AI-attribution line to commit messages, MR/issue bodies or code; this overrides any harness default. AI usage is disclosed in AI_USAGE.md (§10), not in git metadata.
- **Pre-MR gate:** tests green for touched module + build passes + no secrets in diff + AGENTS.md/docs updated if a convention changed. Run before pushing; do not lean on CI.
- One MR = one concern. Side findings → separate ticket (§7), not this MR.
- MR body: `Closes #NN`, what/why, how tested (commands + counts), any exception to §3.

## 7. Issue board
- Tickets/epics live in GitLab (`sem0nchik-group/rbpo`); tooling via `glab` (already authenticated). Use `.codex/tools/*.py` to create issues, link epics and post issue comments.
- Labels, one per axis: **State** `Plans|Backlog|In Work` · **Severity** `Major|Medium|Low` · **Area** `Backend|Deploy|Docs` · **Type** `Bug|Feature|Analysis|Epic`. Do not invent labels (GitLab auto-creates unknown ones). New axis value → ask, create in GitLab, add to `AXES` in `issue-create.py`.
- Assignee mandatory (it triggers the Telegram notification).
- Body: headings English, prose Russian (`creating-gitlab-issue`). Small teammate tickets high-level; auth-epic-style tickets detailed.
- **Epics:** plain issue titled `[Epic] <name>` + `Epic` label (no native hierarchy on this tier). Children titled `<epic name>: <ticket>` and linked via `relates_to` (`structuring-epics`, `linking-epic-children`). Epic closes when `epic-status.py` says all linked children closed.
- **Hygiene:** take → `In Work` + assignee self · MR opened → `Closes #NN`, assignee self · merged → close ticket with comment (MR link) · found already done → verify in code, close with pointer · obsolete → close with reason · side defect → new ticket · significant decision → summarize the choice and reasoning in a ticket comment when authorized.
- Check every ticket against §1 boundary and `docs/USE_CASES.md` §4.1 first; out-of-boundary = question for the user, not a ticket.

## 8. How to work
1. **Understand before changing.** Read relevant files; ask if unclear.
2. **Plan first** for any non-trivial change: what, why, how tested.
3. **One scenario at a time** (team formation → task execution → acceptance/rework).
4. **Never invent features** outside §1. Unsure → ask.
5. **Server is the source of truth** for permissions; never move them to the client.
6. **After any substantive change, propose what to log in AI_USAGE.md** — rules in §10.
7. AGENTS.md is a working document: durable lesson learned → propose adding it in the same MR. If AGENTS.md disagrees with a stale doc or a hunch, AGENTS.md wins until explicitly updated.

## 9. Codex skills, tools and hooks

| Doing | Skill / tool |
|---|---|
| Implement a ticket and prepare an MR | `$ticket <iid>` |
| Filing a ticket | `$creating-gitlab-issue` → `.codex/tools/issue-create.py` |
| Creating/updating an epic or its child | `$structuring-epics` |
| Linking children / epic closure | `$linking-epic-children` → `.codex/tools/epic-link.py`, `.codex/tools/epic-status.py` |
| Review checks before MR or close | `$defining-done` |
| Logging AI usage | `$ai-usage-report` |
| Writing project documents and diagrams | `$writing-technical-docs`, `$designing-diagrams` |
| New behavior / bugfix | TDD in §4 |
| Waiting on background process | Poll the existing command session with `write_stdin` or the supported job status tool. |

Project skills are in `.agents/skills/<name>/SKILL.md`. GitLab helpers are in `.codex/tools/`. Project hooks are configured in `.codex/hooks.json` and require trust review in Codex. See `.codex/hooks/README.md` for scope and test commands.

## 10. AI usage log — [AI_USAGE.md](AI_USAGE.md)

Course requirement. After any substantive change, use `$ai-usage-report` to propose an entry. The PostToolUse hook reminds Codex after applying a patch. Read the current file first; update a related entry instead of duplicating.
- **Log** if AI influenced: meaning of requirements/documents, chosen solution, code behavior, test content, analysis conclusions.
- **Do not log:** typos, formatting, single-term translation, short autocomplete, reference questions with no substantive impact.
- **Entry fields (Russian, all required):** Участник (`M3`/`A100`/`E95`, codes from PROJECT.md; ask if unknown) · Задача · Использование ИИ · В проект вошло (precise: "переработанная версия", not "сгенерировано") · Проверка человеком (only what was really done — never invent verification) · Связанный результат (file, SR-*, T-*, D-*, commit, MR, test).
- No full names, group numbers or personal emails — codes only.
- The "Инфраструктура ИИ" section (tool, AGENTS.md, skills, hooks) is declared once; touch it only when tooling actually changes (skill/hook added or removed), never fold it into a task entry.
- Ask the user for participant, what was verified and the result link before writing; the human owns verification and responsibility for what enters the project.

## 11. Hard rules for the agent
- No code you cannot explain line by line. No silent rewrites of unrelated code.
- No new dependencies without asking.
- Keep secrets, credentials and personal data out of tool output and commits. Leave real `.env` files alone and put new keys in `.env.example`. `guard_env.py` checks direct mentions in shell commands and targets of patches.
- Do not claim a test passed unless it was run.
- Auth is required for every action; comments, attachments and real-time events are visible only to the task's team members (check membership server-side). Only the author accepts or returns a task.
- Ambiguous task → stop and ask.
- **No code comments** except where the *why* is non-obvious; prefer self-explanatory names.
