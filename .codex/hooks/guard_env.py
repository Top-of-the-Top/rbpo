"""Block direct references to real .env files in Codex shell commands and patches."""

import re
import sys

from hook_input import patch_paths, read_tool_call

SECRET_ENV_NAME = re.compile(r"\.env(?:\.[\w.-]*)?\Z")
ENV_IN_COMMAND = re.compile(r"(?:^|[\s/'\"=<>;&|()])(?P<name>\.env(?:\.[\w.-]*)?)(?=$|[\s/'\"<>;&|()])")


def is_secret_name(name: str) -> bool:
    return name != ".env.example" and SECRET_ENV_NAME.fullmatch(name) is not None


def main() -> int:
    tool_name, command, _ = read_tool_call()
    if tool_name == "apply_patch":
        blocked = any(is_secret_name(path.name) for path in patch_paths(command))
    elif tool_name == "Bash":
        blocked = any(is_secret_name(match["name"]) for match in ENV_IN_COMMAND.finditer(command))
    else:
        return 0

    if blocked:
        print("Blocked: real .env files hold secrets (AGENTS.md §11). Use .env.example.", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
