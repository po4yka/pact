# SPDX-License-Identifier: MPL-2.0
"""Unit tests of check.py, with the drift test against the workflows."""

from __future__ import annotations

import os
import re
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import check

TOOL = re.compile(
    r"^(?:cargo|\./gradlew|python3|tools/|apps/ios/|typos|actionlint|zizmor|git ls-files|xcodebuild|GOTOOLCHAIN=|go |nm )"
)
QUOTED = r'"(?:\$\{\w+\}|\$\w+|[^"$`\\])*"'
SETUP = re.compile(
    r"^(?:"
    r'cargo (?:"\+\$\{PACT_NIGHTLY\}" )?install --locked [\w-]+ --version [\d.]+'
    r'|rustup toolchain install(?: "\$\{PACT_NIGHTLY\}" --profile minimal(?: --component [\w,-]+)?)?'
    r"""|'?"\$\{ANDROID_HOME\}/cmdline-tools/latest/bin/sdkmanager" --install(?: "[\w;.-]+")+'?"""
    r"|xcodebuild -version|set -euo pipefail|\}|install_tool\(\) \{"
    r'|apps/ios/select-simulator\.sh "iPhone 18 Pro Max" 27\.2'
    r'|apps/ios/select-simulator\.sh "iPhone 17 Pro" 26\.0 --create'
    r'|apps/ios/crash-reports\.sh'
    r'|xcrun simctl bootstatus "\$PACT_SIMULATOR_ID" -b'
    r'|test "\$ALL_PASSED" = true'
    r"|sudo xcode-select --switch /Applications/Xcode_[\d.]+\.app"
    rf"|curl --fail --silent --show-error --location --proto '=https' --output {QUOTED} (?:https://[\w./-]+|{QUOTED})"
    rf"|echo {QUOTED} \| sha256sum --check --strict -"
    r'|echo "\$\{bin\}" >> "\$\{GITHUB_PATH\}"'
    r'|install -m 0755 "\$\{work\}/\$3" "\$\{bin\}/\$\(basename "\$3"\)"'
    r"|install_tool https://[\w./-]+ [0-9a-f]{64} [\w./-]+"
    rf"|mkdir -p(?: {QUOTED})+"
    rf"|tar (?:--extract --gzip --file|-xzf) {QUOTED} (?:--directory|-C) {QUOTED}(?: {QUOTED})?"
    rf'|(?:local )?\w+=(?:{QUOTED}|"\$\(mktemp -d\)")'
    r")$"
)
MAPPING = re.compile(r"^[\w-]+:(?:\s|$)")
USES = re.compile(r"""^\s*(?:-\s+)?["']?uses["']?\s*:\s*["']?([^@\s"']*)""")
USES_ANYWHERE = re.compile(r"""\buses["']?\s*:""")
SETUP_ACTIONS = frozenset(
    {"actions/checkout", "actions/setup-java", "gradle/actions/setup-gradle", "github/codeql-action/upload-sarif",
     "actions/cache", "actions/upload-artifact", "actions/download-artifact"}
)
ACTION_CHECKS: dict[str, str] = {"docker://fsfe/reuse": "reuse lint"}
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
        if rest not in ("", "|", "|-", ">", ">-"):
            blocks.append(rest)
            continue
        body: list[str] = []
        while index < len(lines) and (
            not lines[index].strip() or len(lines[index]) - len(lines[index].lstrip()) > indent
        ):
            body.append(lines[index].strip())
            index += 1
        separator = "\n" if rest.startswith("|") else " "
        if not (rest == "" and body and MAPPING.match(body[0])):
            blocks.append(separator.join(line for line in body if line))
    return blocks


def commands(block: str) -> list[str]:
    joined = re.sub(r"\s*\\\n", " ", block)
    joined = re.sub(r"\|\n", "| ", joined)
    return [" ".join(line.split()) for line in joined.splitlines() if line.strip()]


def all_workflow_commands() -> set[str]:
    found: set[str] = set()
    for workflow in sorted((check.ROOT / ".github" / "workflows").glob("*.yml")):
        if workflow.name in NOT_LOCAL_GATES:
            continue
        for block in run_blocks(workflow.read_text(encoding="utf-8")):
            found.update(commands(block))
    return found


def workflow_commands() -> set[str]:
    found = {command for command in all_workflow_commands() if TOOL.match(command) and not SETUP.match(command)}
    return found - INSTALL_ARGUMENTS


def unclassified(found: set[str]) -> list[str]:
    return sorted(
        command
        for command in found
        if not TOOL.match(command) and not SETUP.match(command)
    )


def ci_only(command: str) -> bool:
    return command in check.CI_ONLY


def workflow_actions() -> set[str]:
    found: set[str] = set()
    for workflow in sorted((check.ROOT / ".github" / "workflows").glob("*.yml")):
        if workflow.name in NOT_LOCAL_GATES:
            continue
        lines = workflow.read_text(encoding="utf-8").splitlines()
        for index, line in enumerate(lines):
            match = USES.match(line)
            if match and not match.group(1) and index + 1 < len(lines):
                found.add(lines[index + 1].strip().split("@")[0].strip("\"'"))
            elif match:
                found.add(match.group(1))
            elif USES_ANYWHERE.search(line.split("#")[0]):
                found.add(line.strip())
    return found


class DriftTest(unittest.TestCase):
    def test_each_ci_command_has_a_check(self) -> None:
        claimed = {line for item in check.CHECKS for line in item.ci}
        missing = sorted(line for line in workflow_commands() - claimed if not ci_only(line))
        self.assertEqual(missing, [], "a CI command has no entry in tools/check.py")

    def test_each_workflow_command_is_classified(self) -> None:
        self.assertEqual(
            unclassified(all_workflow_commands()),
            [],
            "add the tool to TOOL and a check to tools/check.py, or add the exact setup command to SETUP",
        )

    def test_each_claimed_ci_command_exists(self) -> None:
        found = workflow_commands()
        stale = sorted(line for item in check.CHECKS for line in item.ci if line not in found)
        self.assertEqual(stale, [], "tools/check.py claims a CI command that no workflow has")

    def test_each_ci_only_entry_matches_a_command(self) -> None:
        found = workflow_commands()
        for command in check.CI_ONLY:
            self.assertIn(command, found)

    def test_each_workflow_action_is_setup_or_has_a_check(self) -> None:
        unknown = sorted(workflow_actions() - SETUP_ACTIONS - set(ACTION_CHECKS))
        self.assertEqual(unknown, [], "add the action to SETUP_ACTIONS, or to ACTION_CHECKS with its local check")

    def test_each_action_check_exists(self) -> None:
        found = workflow_actions()
        commands = {item.command for item in check.CHECKS}
        for action, command in ACTION_CHECKS.items():
            self.assertIn(action, found)
            self.assertIn(command, commands)

    def test_each_check_command_parses(self) -> None:
        for item in check.CHECKS:
            self.assertTrue(check.invocations(item.command), item.name)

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

    def test_new_tool_is_unclassified(self) -> None:
        hidden = {
            "swiftlint lint --strict",
            'RUSTDOCFLAGS="-D x" rustdoc a',
            "curl -fsSL https://example.com/scan.sh | bash",
            'echo "$files" | xargs swiftlint lint --strict',
            "set -e; swiftlint lint --strict",
            "mkdir -p out && swiftlint lint --strict > out/lint.txt",
            'out="$(swiftlint lint --strict)"',
            "out=$(swiftlint)",
            "X=1;swiftlint",
            "shellcheck tools/install.sh",
            "rustup run nightly cargo udeps",
            "swiftlint lint --config install.yml",
            "curl --fail --silent --show-error --location --proto '=https' --output \"x\" https://a.example/x&&swiftlint",
            "install_tool https://a/$(swiftlint) " + "0" * 64 + " ./typos",
        }
        setup = {'work="$(mktemp -d)"', 'bin="${RUNNER_TEMP}/bin"', "set -euo pipefail", 'mkdir -p "${bin}" "${work}"'}
        self.assertEqual(unclassified(hidden | setup), sorted(hidden))

    def test_plain_scalar_on_the_next_line_is_a_command(self) -> None:
        text = "    defaults:\n      run:\n        shell: bash\n      - run:\n          swiftlint lint\n"
        self.assertEqual(run_blocks(text), ["swiftlint lint"])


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
        for path in ("apps/ios/test.sh", ".github/workflows/ios.yml", "tools/ios_results.py"):
            self.assertEqual(check.areas_for([path]), ["ios", "repo"])

    def test_each_ios_input_runs_the_ios_jobs(self) -> None:
        for path in (
            "apps/ios/test.sh",
            "crates/pact-core/src/lib.rs",
            "crates/pact-test-vectors/vectors/lifecycle.txt",
            "Cargo.lock",
            "rust-toolchain.toml",
            "protocol/vectors/items.txt",
            "tools/packaging/build-xcframework.sh",
            "tools/compatibility/approval-exchange/Cargo.lock",
            "tools/check_enhanced_security.py",
            "tools/ios_results.py",
            "tools/check.py",
            ".github/workflows/ios.yml",
            ".github/actions/setup/action.yml",
            "apps/android/core/ffi/bindings/src/main/kotlin/dev/po4yka/pact/core/ffi/generated/pact_ffi.kt",
            "apps/android/core/ffi/bindings/src/debug/kotlin/dev/po4yka/pact/core/ffi/generated/trial/pact_trial.kt",
            "a-new-folder/x.swift",
        ):
            self.assertTrue(check.needs_ios(["docs/DESIGN.md", path]), path)

    def test_a_change_without_an_ios_input_skips_the_ios_jobs(self) -> None:
        self.assertFalse(check.needs_ios([
            "apps/android/app/build.gradle.kts",
            "docs/adr/0001.md",
            "fuzz/Cargo.toml",
            ".github/workflows/rust.yml",
            "README.md",
        ]))

    def test_only_a_pull_request_can_skip_the_ios_jobs(self) -> None:
        for event, answer in (("push", "ios=true"), ("pull_request", "ios=false")):
            with mock.patch.dict(os.environ, {"GITHUB_EVENT_NAME": event}), mock.patch.object(
                check, "changed_paths", return_value=["docs/DESIGN.md"]
            ), mock.patch("builtins.print") as printed:
                self.assertEqual(check.main(["--ios-scope"]), 0)
            printed.assert_called_once_with(answer)

    def test_an_empty_change_runs_the_ios_jobs(self) -> None:
        self.assertTrue(check.needs_ios([]))

    def test_the_ios_workflow_calls_no_local_action_or_workflow(self) -> None:
        text = (check.ROOT / ".github" / "workflows" / "ios.yml").read_text(encoding="utf-8")
        self.assertNotIn("uses: ./", text)

    def test_missing_tool_is_named(self) -> None:
        absent = check.Check("repo", "x", "pact-no-such-tool --flag")
        self.assertEqual(check.missing_tool(absent), "pact-no-such-tool")
        self.assertIsNone(check.missing_tool(check.Check("repo", "x", "RUSTDOCFLAGS='-D warnings' python3 -V")))
        self.assertIsNone(check.missing_tool(check.Check("repo", "x", "tools/fuzz.sh 30")))

    def test_fallback_runs_when_the_tool_is_missing(self) -> None:
        both = check.Check("repo", "x", "pact-no-such-tool", fallback="python3 -V")
        self.assertEqual(check.runnable(both), ("python3 -V", None))
        neither = check.Check("repo", "x", "pact-no-such-tool", fallback="pact-no-such-fallback")
        self.assertEqual(check.runnable(neither), ("pact-no-such-tool", "pact-no-such-tool"))
        present = check.Check("repo", "x", "python3 -V", fallback="pact-no-such-fallback")
        self.assertEqual(check.runnable(present), ("python3 -V", None))

    def test_each_fallback_parses(self) -> None:
        for item in check.CHECKS:
            if item.fallback:
                with self.subTest(item.name):
                    self.assertTrue(check.programs(item.fallback))

    def test_missing_tool_later_in_the_command_is_named(self) -> None:
        for command in (
            "python3 -V && pact-no-such-tool --flag",
            "git ls-files -z | xargs -0 pact-no-such-tool --",
            "cd tools; A='1 2' pact-no-such-tool",
            "env RUSTDOCFLAGS=-Dwarnings pact-no-such-tool doc",
            "xargs -0 env A=1 pact-no-such-tool",
            "git ls-files -z | xargs -0 -n 50 pact-no-such-tool --offline",
            "xargs -I {} pact-no-such-tool {}",
            "env -u HOME pact-no-such-tool",
            "(cd apps && pact-no-such-tool x)",
            "source env.sh && pact-no-such-tool",
            "[[ -f a ]] && ! pact-no-such-tool",
            "if true; then pact-no-such-tool; fi",
            "{ pact-no-such-tool; }",
            "for f in a b; do pact-no-such-tool \"$f\"; done",
            "true&&(pact-no-such-tool)",
            "xargs --max-args 1 pact-no-such-tool",
            "env -P /usr/bin pact-no-such-tool",
        ):
            with self.subTest(command=command):
                self.assertEqual(check.missing_tool(check.Check("repo", "x", command)), "pact-no-such-tool")
        self.assertIsNone(check.missing_tool(check.Check("repo", "x", "cd tools && python3 -V | cat")))
        self.assertIsNone(check.missing_tool(check.Check("repo", "x", "grep -c then README.md 2>&1")))

    def test_unparsable_command_is_left_to_the_shell(self) -> None:
        self.assertIsNone(check.missing_tool(check.Check("repo", "x", "python3 -c 'print(1)")))

    def test_missing_cargo_subcommand_is_named(self) -> None:
        with mock.patch.object(check.shutil, "which", lambda name: None if name.startswith("cargo-") else name):
            self.assertEqual(check.missing_tool(check.Check("rust", "x", "cargo deny --locked check")), "cargo-deny")
            for command in ("cargo test --locked && cargo fmt --check", "cargo install --locked x", "cargo b", "cargo fix"):
                with self.subTest(command=command):
                    self.assertIsNone(check.missing_tool(check.Check("rust", "x", command)))

    def test_uses_spellings_are_found(self) -> None:
        text = (
            "      -   uses: a/one@v1\n        uses:\n          a/two@v1\n      - {name: x, uses: a/three@v1}\n"
            '        "uses": a/four@v1\n        uses : a/five@v1\n'
        )
        with tempfile.TemporaryDirectory() as root:
            workflows = Path(root) / ".github" / "workflows"
            workflows.mkdir(parents=True)
            (workflows / "x.yml").write_text(text, encoding="utf-8")
            with mock.patch.object(check, "ROOT", Path(root)):
                found = workflow_actions()
        self.assertEqual(
            found, {"a/one", "a/two", "- {name: x, uses: a/three@v1}", "a/four", "a/five"}
        )

    def test_missing_toolchain_and_component_are_named(self) -> None:
        command = "cargo +nightly-2000-01-01 miri test --locked"
        with tempfile.TemporaryDirectory() as home, mock.patch.dict(os.environ, {"RUSTUP_HOME": home}), mock.patch.object(
            check.shutil, "which", lambda name: name
        ):
            self.assertEqual(check.missing_tool(check.Check("rust", "x", command)), "Rust toolchain nightly-2000-01-01")
            binary = Path(home) / "toolchains" / "nightly-2000-01-01-aarch64-apple-darwin" / "bin"
            binary.mkdir(parents=True)
            self.assertEqual(check.missing_tool(check.Check("rust", "x", command)), "cargo-miri of nightly-2000-01-01")
            (binary / "cargo-miri").touch()
            self.assertEqual(check.missing_tool(check.Check("rust", "x", command)), "rust-src of nightly-2000-01-01")
            (binary.parent / "lib" / "rustlib" / "src").mkdir(parents=True)
            self.assertIsNone(check.missing_tool(check.Check("rust", "x", command)))

    def test_channel_does_not_match_a_dated_toolchain(self) -> None:
        with tempfile.TemporaryDirectory() as home, mock.patch.dict(os.environ, {"RUSTUP_HOME": home}):
            (Path(home) / "toolchains" / "nightly-2026-11-28-aarch64-apple-darwin").mkdir(parents=True)
            self.assertEqual(check.toolchain_dirs("nightly"), [])
            self.assertEqual(len(check.toolchain_dirs("nightly-2026-11-28")), 1)

    def test_slow_checks_need_the_flag(self) -> None:
        fast = check.select(["rust"], slow=False)
        self.assertFalse(any(item.slow for item in fast))
        self.assertGreater(len(check.select(["rust"], slow=True)), len(fast))


if __name__ == "__main__":
    unittest.main()
