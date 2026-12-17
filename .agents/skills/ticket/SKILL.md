---
name: ticket
description: Implement a numbered GitLab issue in Vedu. Use for `$ticket 42` or a request to take or fix a specific RBPO issue.
---

# Implement a Vedu issue

1. Read each requested issue with `glab issue view <iid>` from the repository. Read the parent epic if applicable. Check the acceptance criteria against `AGENTS.md` and `docs/USE_CASES.md`. Ask for the issue number if it is missing. For non-trivial work, outline what will change and how to verify it.
2. Use a short-lived task branch from current `origin/main`. Keep tickets in separate branches and checkouts when working on more than one. Set `In Work` and assign the authenticated user when authorized to take the issue on the board.
3. Follow the TDD rules in `AGENTS.md` §4 for behavior changes. For backend changes, start at domain or application level and add adapter coverage where it verifies the actual contract.
4. Apply `$defining-done`. Run the checks for the touched code and inspect the results. Record the commands, counts and any checks that could not run.
5. When authorized to publish an MR, push the branch and write a description to a scratch file with `Closes #<iid>`, the changes and their reason, test results and any architectural exceptions. Create the MR targeting `main` with `glab mr create --target-branch main --description "$(cat "$mr_body_file")"` and the title and assignee. Re-read the MR to verify its target. Leave merging to the maintainer unless the user explicitly authorizes it.
6. After a confirmed merge, check whether GitLab already closed the issue. If it is open and closing is authorized, use `.codex/tools/issue-note.py` with the MR link. For an epic child, check `.codex/tools/epic-status.py`. Propose an AI usage entry for substantive work with `$ai-usage-report`.
