# SPDX-License-Identifier: MPL-2.0
"""Unit tests of check.py, with the drift test against the workflows."""

from __future__ import annotations

import re
import unittest

import check

TOOL = re.compile(
    r"^(?:cargo|\./gradlew|python3|tools/|apps/ios/|typos|actionlint|zizmor|git ls-files|xcodebuild|GOTOOLCHAIN=|go |nm )"
)
SETUP = re.compile(r"\binstall\b|rustup| -?-version$")
RUN = re.compile(r"^(\s*)(?:- )?run:\s*(.*)$")
NOT_LOCAL_GATES = frozenset({"codeql.yml", "scheduled.yml"})
INSTALL_ARGUMENTS = frozenset({"zizmor"})
LOCAL_FORM: tuple[tuple[str, str], ...] = (
    ('"+${PACT_NIGHTLY}"', f"+{check.NIGHTLY}"),
    ('"$PACT_IOS_DESTINATION"', check.IOS_DESTINATION),
    ('GOTOOLCHAIN=local "$work/go/bin/go"', "go"),
    (" --refresh-dependencies", ""),
)


def run_blocks(text: str) -> list[str]:
    blocks: list[str] = []
    lines = text.splitlines()
    index = 0
    while index < len(lines):
        match = RUN.match(lines[index])
        index += 1
        if not match:
            continue
        indent, rest = len(match.group(1)), match.group(2).strip()
        if rest not in ("|", "|-", ">", ">-"):
            blocks.append(rest)
            continue
        body: list[str] = []
        while index < len(lines) and (
            not lines[index].strip() or len(lines[index]) - len(lines[index].lstrip()) > indent
        ):
            body.append(lines[index].strip())
            index += 1
        separator = " " if rest.startswith(">") else "\n"
        blocks.append(separator.join(line for line in body if line))
    return blocks


def commands(block: str) -> list[str]:
    joined = re.sub(r"\s*\\\n", " ", block)
    joined = re.sub(r"\|\n", "| ", joined)
    return [" ".join(line.split()) for line in joined.splitlines() if line.strip()]


def workflow_commands() -> set[str]:
    found: set[str] = set()
    for workflow in sorted((check.ROOT / ".github" / "workflows").glob("*.yml")):
        if workflow.name in NOT_LOCAL_GATES:
            continue
        for block in run_blocks(workflow.read_text(encoding="utf-8")):
            for command in commands(block):
                if TOOL.match(command) and not SETUP.search(command):
                    found.add(command)
    return found - INSTALL_ARGUMENTS


def ci_only(command: str) -> bool:
    return command.startswith(tuple(check.CI_ONLY))


class DriftTest(unittest.TestCase):
    def test_each_ci_command_has_a_check(self) -> None:
        claimed = {line for item in check.CHECKS for line in item.ci}
        missing = sorted(line for line in workflow_commands() - claimed if not ci_only(line))
        self.assertEqual(missing, [], "a CI command has no entry in tools/check.py")

    def test_each_claimed_ci_command_exists(self) -> None:
        found = workflow_commands()
        stale = sorted(line for item in check.CHECKS for line in item.ci if line not in found)
        self.assertEqual(stale, [], "tools/check.py claims a CI command that no workflow has")

    def test_each_ci_only_entry_matches_a_command(self) -> None:
        found = workflow_commands()
        for prefix in check.CI_ONLY:
            self.assertTrue(any(line.startswith(prefix) for line in found), prefix)

    def test_local_command_runs_each_claimed_ci_command(self) -> None:
        for item in check.CHECKS:
            for line in item.ci:
                local = line
                for ci_form, local_form in LOCAL_FORM:
                    local = local.replace(ci_form, local_form)
                self.assertIn(local, item.command, item.name)

    def test_nightly_pin_is_the_same_everywhere(self) -> None:
        for path in (".github/workflows/rust.yml", ".github/workflows/scheduled.yml"):
            text = (check.ROOT / path).read_text(encoding="utf-8")
            self.assertEqual(re.findall(r"PACT_NIGHTLY:\s*(\S+)", text), [check.NIGHTLY], path)
        fuzz = (check.ROOT / "tools" / "fuzz.sh").read_text(encoding="utf-8")
        self.assertEqual(re.findall(r"PACT_FUZZ_TOOLCHAIN:-([^}]+)\}", fuzz), [check.NIGHTLY])

    def test_working_directories_exist(self) -> None:
        for item in check.CHECKS:
            self.assertTrue((check.ROOT / item.cwd).is_dir(), item.cwd)


class ParserTest(unittest.TestCase):
    def test_folded_and_continued_lines_join(self) -> None:
        text = "      - run: >-\n          cargo test\n          -p a\n      - run: |\n          ./gradlew x \\\n            y\n"
        self.assertEqual(
            [command for block in run_blocks(text) for command in commands(block)],
            ["cargo test -p a", "./gradlew x y"],
        )


class SelectionTest(unittest.TestCase):
    def test_repo_always_runs(self) -> None:
        self.assertEqual(check.areas_for([]), ["repo"])
        self.assertEqual(check.areas_for(["docs/DESIGN.md"]), ["repo"])

    def test_ffi_change_touches_each_platform(self) -> None:
        self.assertEqual(
            check.areas_for(["crates/pact-ffi/src/lib.rs"]), ["rust", "android", "ios", "repo"]
        )

    def test_protocol_and_format_files_run_the_rust_checks(self) -> None:
        self.assertEqual(check.areas_for(["protocol/schemas/signed-object.md"]), ["rust", "repo"])
        self.assertEqual(check.areas_for(["rustfmt.toml"]), ["rust", "repo"])

    def test_app_change(self) -> None:
        self.assertEqual(check.areas_for(["apps/android/app/build.gradle.kts"]), ["android", "repo"])
        self.assertEqual(check.areas_for(["apps/ios/test.sh"]), ["ios", "repo"])

    def test_missing_tool_is_named(self) -> None:
        absent = check.Check("repo", "x", "pact-no-such-tool --flag")
        self.assertEqual(check.missing_tool(absent), "pact-no-such-tool")
        self.assertIsNone(check.missing_tool(check.Check("repo", "x", "RUSTDOCFLAGS='-D warnings' python3 -V")))
        self.assertIsNone(check.missing_tool(check.Check("repo", "x", "tools/fuzz.sh 30")))

    def test_slow_checks_need_the_flag(self) -> None:
        fast = check.select(["rust"], slow=False)
        self.assertFalse(any(item.slow for item in fast))
        self.assertGreater(len(check.select(["rust"], slow=True)), len(fast))


if __name__ == "__main__":
    unittest.main()
