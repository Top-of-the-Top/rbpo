import json
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

CODEX_DIR = Path(__file__).resolve().parents[2]


class GuardBranchTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.repo = Path(self.temp.name).resolve() / "repo with spaces"
        self.repo.mkdir()
        self.subdir = self.repo / "backend"
        self.subdir.mkdir()
        subprocess.run(["git", "init", "-q", "-b", "main"], cwd=self.repo, check=True)
        hooks_dir = self.repo / ".codex/hooks"
        hooks_dir.mkdir(parents=True)
        for name in ("guard_branch.py", "hook_input.py"):
            shutil.copyfile(CODEX_DIR / "hooks" / name, hooks_dir / name)
        config = json.loads((CODEX_DIR / "hooks.json").read_text())
        self.command = config["hooks"]["PreToolUse"][0]["hooks"][0]["command"]

    def run_patch(self, patch):
        return subprocess.run(
            ["sh", "-c", self.command],
            cwd=self.subdir,
            input=json.dumps({"cwd": str(self.subdir), "tool_name": "apply_patch", "tool_input": {"command": patch}}),
            capture_output=True,
            text=True,
            check=False,
        )

    def test_blocks_patch_on_main_or_master_from_nested_directory(self):
        for branch in ("main", "master"):
            with self.subTest(branch=branch):
                subprocess.run(["git", "symbolic-ref", "HEAD", f"refs/heads/{branch}"], cwd=self.repo, check=True)
                result = self.run_patch("*** Update File: feature.java")
                self.assertEqual(2, result.returncode)
                self.assertIn(branch, result.stderr)

    def test_allows_patch_on_task_branch(self):
        subprocess.run(["git", "symbolic-ref", "HEAD", "refs/heads/chore/test"], cwd=self.repo, check=True)
        self.assertEqual(0, self.run_patch("*** Add File: feature.java").returncode)

    def test_ignores_a_patch_to_another_checkout(self):
        self.assertEqual(0, self.run_patch("*** Update File: ../../another-checkout/README.md").returncode)

    def test_blocks_move_into_protected_checkout(self):
        patch = "*** Update File: ../../another-checkout/README.md\n*** Move to: README.md"
        self.assertEqual(2, self.run_patch(patch).returncode)


if __name__ == "__main__":
    unittest.main()
