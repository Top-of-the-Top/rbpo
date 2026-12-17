# Codex project hooks

Codex loads `.codex/hooks.json` for a trusted project. Open the repository in Codex, mark it trusted, then use `/hooks` in the CLI to review and trust the project hooks. The scripts use Python 3.9+ and Git.

| Hook | Runs on | Behavior |
| --- | --- | --- |
| `guard_branch.py` | Before `apply_patch` | Blocks patches targeting this checkout on `main` or `master`. |
| `guard_env.py` | Before `Bash` and `apply_patch` | Blocks direct references to `.env` and `.env.*` in shell commands or patch paths. Allows `.env.example`. |
| AI usage reminder | After `apply_patch` | Gives Codex context to propose a report for substantive changes. |

These checks cover the listed Codex tool calls. The rules in `AGENTS.md` also apply to other editing routes. Server-side GitLab branch protection and the Codex sandbox enforce their own boundaries.

Run the hook tests from the repository root.

```bash
python3 -m unittest discover -s .codex/hooks/tests -v
```
