import json
import subprocess
import sys
import unittest
from pathlib import Path

HOOK = Path(__file__).resolve().parents[1] / "guard_env.py"


def run(tool, command):
    return subprocess.run(
        [sys.executable, str(HOOK)],
        input=json.dumps({"tool_name": tool, "tool_input": {"command": command}}),
        capture_output=True,
        text=True,
        check=False,
    )


class GuardEnvTest(unittest.TestCase):
    def test_blocks_shell_access_to_real_env(self):
        for command in (
            "cat .env",
            "grep JWT backend/.env",
            'cat "test config/.env.local"',
            "docker compose --env-file=./.env config",
            "cat .env.example.local",
        ):
            with self.subTest(command=command):
                result = run("Bash", command)
                self.assertEqual(2, result.returncode)
                self.assertIn("AGENTS.md", result.stderr)

    def test_allows_shell_commands_without_direct_secret_references(self):
        for command in ("git add -A", "diff .env.example docs/x", "cat .env.example&&true", "./gradlew test"):
            with self.subTest(command=command):
                self.assertEqual(0, run("Bash", command).returncode)

    def test_blocks_patch_of_env_variant(self):
        self.assertEqual(2, run("apply_patch", "*** Update File: /repo/backend/.env.local").returncode)

    def test_blocks_patch_that_moves_a_file_to_env(self):
        patch = "*** Update File: docs/example\n*** Move to: .env"
        self.assertEqual(2, run("apply_patch", patch).returncode)

    def test_allows_example_and_documentation_that_mentions_env(self):
        for patch in ("*** Update File: /repo/.env.example", "*** Update File: docs/env.md\n+Use .env locally"):
            with self.subTest(patch=patch):
                self.assertEqual(0, run("apply_patch", patch).returncode)

    def test_malformed_input_fails_open(self):
        result = subprocess.run(
            [sys.executable, str(HOOK)], input="not json", capture_output=True, text=True, check=False
        )
        self.assertEqual(0, result.returncode)


if __name__ == "__main__":
    unittest.main()
