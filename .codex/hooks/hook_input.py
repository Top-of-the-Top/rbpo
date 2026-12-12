import json
import re
import sys
from pathlib import Path

PATCH_TARGET = re.compile(r"^\*\*\* (?:Add File|Update File|Delete File|Move to): (.+)$", re.MULTILINE)


def read_tool_call() -> tuple[str, str, Path]:
    try:
        payload = json.load(sys.stdin)
        tool_name = payload["tool_name"]
        command = payload["tool_input"]["command"]
        cwd = Path(payload.get("cwd") or Path.cwd())
    except (AttributeError, KeyError, TypeError, ValueError):
        return "", "", Path.cwd()
    if not isinstance(tool_name, str) or not isinstance(command, str):
        return "", "", cwd
    return tool_name, command, cwd


def patch_paths(command: str) -> list[Path]:
    return [Path(path.strip()) for path in PATCH_TARGET.findall(command)]
