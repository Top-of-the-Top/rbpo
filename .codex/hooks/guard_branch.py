"""Block Codex patches in the project on protected branches."""

import subprocess
import sys
from pathlib import Path

from hook_input import patch_paths, read_tool_call

PROTECTED = {"main", "master"}
REPO_ROOT = Path(__file__).resolve().parents[2]


def main() -> int:
    tool_name, command, cwd = read_tool_call()
    if tool_name != "apply_patch":
        return 0

    if not any((cwd / path).resolve().is_relative_to(REPO_ROOT) for path in patch_paths(command)):
        return 0

    try:
        result = subprocess.run(
            ["git", "symbolic-ref", "--quiet", "--short", "HEAD"],
            cwd=REPO_ROOT,
            capture_output=True,
            text=True,
            timeout=3,
        )
    except (OSError, subprocess.TimeoutExpired):
        return 0

    branch = result.stdout.strip()
    if branch in PROTECTED:
        print(f"Blocked: HEAD is '{branch}'. Create a branch first (AGENTS.md §6).", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
