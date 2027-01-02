#!/usr/bin/env python3
# SPDX-License-Identifier: MPL-2.0
"""The checks of each part of the repository, as one runnable list.

`python3 tools/check.py` runs the checks of each area that the change touches:
the files that differ from `--base` (default `main`), with the files that git
does not track yet. `--area` selects areas by name, `--list` prints the
commands without a run, and `--all` selects each area. The repo area always
runs. `--slow` adds the checks that need a pinned nightly, a simulator, Go, or
a long build. `test_check.py` keeps this list equal to the workflows in
`.github/workflows/`: a CI command without a check here or in `CI_ONLY`, a
check here that claims a CI command that does not exist, or a claimed CI
command that is not part of the local command fails the tests. A workflow
command that is neither a known tool nor a known setup step also fails them,
and so does a `uses:` step that is neither a known setup action nor an action
with a local check.

Exit status: 0 when each selected check passes, 1 when a check fails, 2 on a
usage or git error. Standard library only (Python 3.9 or later).
"""

from __future__ import annotations

import argparse
import glob
import os
import re
import shlex
import shutil
import subprocess
import sys
from collections.abc import Iterable, Sequence
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NIGHTLY = "nightly-2026-11-28"
IOS_DESTINATION = '"${PACT_IOS_DESTINATION:-platform=iOS Simulator,name=iPhone 18 Pro Max}"'
EXCHANGE_GRADLE: tuple[str, ...] = (
    "./gradlew -Ppact.ktfmt=true -Ppact.exchange=true :exchange:ktfmtCheck :exchange:bindings:ktfmtCheck",
    "./gradlew --warning-mode=fail -Ppact.exchange=true :exchange:assembleDebug "
    ":exchange:assembleDebugAndroidTest :exchange:testDebugUnitTest :exchange:lintDebug",
)
MIRI_PACKAGES = "-p pact-types -p pact-codec -p pact-crypto -p pact-protocol -p pact-policy"
MIRI_MODULES = ("signed::", "pairing::")
MIRI_FILTERS = (*MIRI_MODULES, " ".join(f"--skip {module}" for module in MIRI_MODULES))
NOT_IOS_INPUTS: tuple[str, ...] = ("apps/android/", "docs/", "fuzz/", ".claude/", ".codex/", ".github/workflows/")
IOS_INPUTS_THERE: tuple[str, ...] = (".github/workflows/ios.yml", "apps/android/core/ffi/bindings/")
CI_ONLY: dict[str, str] = {
    'python3 ../../tools/check.py --foldables-scope >> "$GITHUB_OUTPUT"': "it selects emulator jobs for the CI event",
    'python3 ../../tools/android_foldables.py "$PROFILE"': "it runs the CI matrix on disposable Android 37 devices",
    'python3 tools/check.py --ios-scope >> "$GITHUB_OUTPUT"': "it selects the iOS jobs from the merge commit of CI",
    "nm -D --defined-only --format=just-symbols target/debug/libpact_ffi.so"
    " | grep -E '^uniffi_pact_ffi_fn_.*_(securestorageprovider|vaultfilesprovider)(_|$)'"
    " | LC_ALL=C sort"
    " | diff -u <(printf 'uniffi_pact_ffi_fn_init_callback_vtable_%s\\n' securestorageprovider vaultfilesprovider) -": (
        "it reads the exports of the Linux shared library, and a local macOS build makes a dylib"
    ),
}


@dataclass(frozen=True)
class Check:
    area: str
    name: str
    command: str
    cwd: str = "."
    slow: bool = False
    ci: tuple[str, ...] = field(default_factory=tuple)
    fallback: str = ""


def _same(command: str) -> tuple[str, ...]:
    return (command,)


CHECKS: tuple[Check, ...] = (
    Check("rust", "format", "cargo fmt --all --check", ci=_same("cargo fmt --all --check")),
    Check(
        "rust", "clippy", "cargo clippy --workspace --all-targets --all-features --locked -- -D warnings",
        ci=_same("cargo clippy --workspace --all-targets --all-features --locked -- -D warnings"),
    ),
    Check(
        "rust", "clippy without default features",
        "cargo clippy --workspace --all-targets --no-default-features --locked -- -D warnings",
        ci=_same("cargo clippy --workspace --all-targets --no-default-features --locked -- -D warnings"),
    ),
    Check(
        "rust", "documentation", "RUSTDOCFLAGS='-D warnings' cargo doc --workspace --no-deps --locked",
        ci=_same("cargo doc --workspace --no-deps --locked"),
    ),
    Check("rust", "test", "cargo test --workspace --locked", ci=_same("cargo test --workspace --locked")),
    Check(
        "rust", "Stage B exchange",
        "cargo fmt --check && cargo clippy --all-targets --locked -- -D warnings && cargo test --locked",
        cwd="tools/compatibility/approval-exchange",
        ci=("cargo fmt --check", "cargo clippy --all-targets --locked -- -D warnings", "cargo test --locked"),
    ),
    Check(
        "rust", "committed bindings are current", "tools/packaging/generate-bindings.sh --check",
        ci=_same("tools/packaging/generate-bindings.sh --check"),
    ),
    Check("rust", "cargo deny", "cargo deny --locked check", ci=_same("cargo deny --locked check")),
    Check(
        "rust", "Stage B dependencies (cargo deny, cargo vet)",
        "python3 tools/compatibility/approval-exchange/check_dependencies.py",
        ci=_same("python3 tools/compatibility/approval-exchange/check_dependencies.py"),
    ),
    Check("rust", "cargo vet", "cargo vet --locked", ci=_same("cargo vet --locked")),
    Check(
        "rust", "fuzz dependencies (cargo deny, cargo vet)", "python3 fuzz/check_dependencies.py",
        ci=_same("python3 fuzz/check_dependencies.py"),
    ),
    Check("rust", "cargo shear", "cargo shear", ci=_same("cargo shear")),
    Check(
        "rust", "no test feature or trial path in release", "python3 tools/check_release_features.py",
        ci=_same("python3 tools/check_release_features.py"),
    ),
    *(
        Check(
            "rust", f"Miri ({filters})",
            f"cargo +{NIGHTLY} miri test --locked {MIRI_PACKAGES} -- {filters}",
            slow=True,
            ci=_same(f'cargo "+${{PACT_NIGHTLY}}" miri test --locked {MIRI_PACKAGES} -- {filters}'),
        )
        for filters in MIRI_FILTERS
    ),
    Check(
        "rust", "Miri on the slot ABI", f"cargo +{NIGHTLY} miri test --locked -p pact-ffi --lib storage::transfer",
        slow=True,
        ci=_same('cargo "+${PACT_NIGHTLY}" miri test --locked -p pact-ffi --lib storage::transfer'),
    ),
    Check("rust", "fuzz smoke run", "tools/fuzz.sh 30", slow=True, ci=_same("tools/fuzz.sh 30")),
    Check(
        "rust", "Go reference exchanges", "go test -count=1 tools/compatibility/*_test.go", slow=True,
        ci=_same('GOTOOLCHAIN=local "$work/go/bin/go" test -count=1 tools/compatibility/*_test.go'),
    ),
    Check("android", "format", "./gradlew -Ppact.ktfmt=true ktfmtCheck", cwd="apps/android",
          ci=_same("./gradlew -Ppact.ktfmt=true ktfmtCheck")),
    Check(
        "android", "build, lint, module rules",
        "./gradlew --warning-mode=fail assembleDebug :app:assembleDebugAndroidTest :core:ffi:assembleDebugAndroidTest :core:platform:assembleDebugAndroidTest :app:lintRelease checkModuleRules", cwd="apps/android",
        ci=_same("./gradlew --warning-mode=fail assembleDebug :app:assembleDebugAndroidTest :core:ffi:assembleDebugAndroidTest :core:platform:assembleDebugAndroidTest :app:lintRelease checkModuleRules"),
    ),
    Check("android", "Lint SARIF paths", "python3 ../../tools/android_sarif.py", cwd="apps/android",
          ci=_same("python3 ../../tools/android_sarif.py")),
    Check(
        "android", "Stage B application",
        " && ".join(EXCHANGE_GRADLE),
        cwd="apps/android", slow=True,
        ci=EXCHANGE_GRADLE,
    ),
    Check("android", "build logic tests", "./gradlew -p build-logic --warning-mode=fail test", cwd="apps/android",
          ci=_same("./gradlew -p build-logic --refresh-dependencies --warning-mode=fail test")),
    Check("android", "unit tests", "./gradlew --warning-mode=fail testDebugUnitTest :app:testReleaseUnitTest", cwd="apps/android",
          ci=_same("./gradlew --warning-mode=fail testDebugUnitTest :app:testReleaseUnitTest")),
    Check("android", "screenshot tests", "./gradlew --warning-mode=fail verifyRoborazziDebug", cwd="apps/android",
          ci=_same("./gradlew --warning-mode=fail verifyRoborazziDebug")),
    Check(
        "android", "release build and bundle", "./gradlew --warning-mode=fail assembleRelease bundleRelease",
        cwd="apps/android", slow=True, ci=_same("./gradlew --warning-mode=fail assembleRelease bundleRelease"),
    ),
    Check(
        "android", "APK and bundle isolation", "python3 ../../tools/check_release_artifacts.py --android app/build/outputs",
        cwd="apps/android", slow=True, ci=_same("python3 ../../tools/check_release_artifacts.py --android app/build/outputs"),
    ),
    Check("android", "detekt (advisory)", "./gradlew -Ppact.detekt=true detektMain detektTest",
          cwd="apps/android", slow=True, ci=_same("./gradlew -Ppact.detekt=true detektMain detektTest")),
    Check("android", "detekt SARIF", "python3 ../../tools/android_sarif.py --detekt",
          cwd="apps/android", slow=True, ci=_same("python3 ../../tools/android_sarif.py --detekt")),
    Check("ios", "XCFramework", "tools/packaging/build-xcframework.sh",
          ci=_same("tools/packaging/build-xcframework.sh")),
    Check("ios", "Release app with the release framework", "apps/ios/check-enhanced-security.sh", slow=True,
          ci=_same("apps/ios/check-enhanced-security.sh")),
    Check("ios", "XCFramework with the trial path", "tools/packaging/build-xcframework.sh --trial",
          ci=_same("tools/packaging/build-xcframework.sh --trial")),
    Check("ios", "format", "apps/ios/format.sh --check", ci=_same("apps/ios/format.sh --check")),
    Check("ios", "SwiftLint", "apps/ios/lint.sh", ci=_same("apps/ios/lint.sh")),
    Check("ios", "SwiftLint analyzer", "apps/ios/analyze.sh", ci=_same("apps/ios/analyze.sh")),
    Check("ios", "iPhone Duo", "apps/ios/duo.sh", slow=True, ci=_same("apps/ios/duo.sh")),
    Check("ios", "Enhanced Security", "apps/ios/check-enhanced-security.sh", slow=True,
          ci=_same("apps/ios/check-enhanced-security.sh")),
    Check("ios", "application and package tests", "apps/ios/test.sh", slow=True, ci=_same("apps/ios/test.sh")),
    Check("ios", "UI test variants", "apps/ios/test.sh variants", slow=True, ci=_same("apps/ios/test.sh variants")),
    Check(
        "ios", "Stage B application",
        "apps/ios/Exchange/build.sh && xcodebuild -quiet -project apps/ios/Exchange/Exchange.xcodeproj "
        f"-scheme Stage -destination {IOS_DESTINATION} -parallel-testing-enabled NO build-for-testing && "
        "xcodebuild -quiet -project apps/ios/Exchange/Exchange.xcodeproj "
        f"-scheme Stage -destination {IOS_DESTINATION} -parallel-testing-enabled NO test-without-building",
        slow=True,
        ci=(
            "apps/ios/Exchange/build.sh",
            "xcodebuild -quiet -project apps/ios/Exchange/Exchange.xcodeproj -scheme Stage "
            '-destination "$PACT_IOS_DESTINATION" -parallel-testing-enabled NO build-for-testing',
            "xcodebuild -quiet -project apps/ios/Exchange/Exchange.xcodeproj -scheme Stage "
            '-destination "$PACT_IOS_DESTINATION" -parallel-testing-enabled NO test-without-building',
        ),
    ),
    Check("ios", "Address Sanitizer", "apps/ios/sanitize.sh address", slow=True,
          ci=_same("apps/ios/sanitize.sh address")),
    Check("ios", "Thread Sanitizer", "apps/ios/sanitize.sh thread", slow=True,
          ci=_same("apps/ios/sanitize.sh thread")),
    Check("ios", "test inventories", "python3 tools/ios_results.py compare", slow=True,
          ci=_same("python3 tools/ios_results.py compare")),
    Check("repo", "licenses", "reuse lint",
          fallback="uvx --from 'reuse[charset-normalizer]==6.3.0' reuse lint"),
    Check("repo", "spelling", "typos", ci=_same("typos")),
    Check("repo", "links and anchors",
          "git ls-files -z -- '*.md' | xargs -0 lychee --offline --include-fragments --no-progress --",
          ci=_same("git ls-files -z -- '*.md' | xargs -0 lychee --offline --include-fragments --no-progress --")),
    Check("repo", "workflow syntax", "actionlint", ci=_same("actionlint")),
    Check("repo", "workflow security", "zizmor --persona=pedantic --offline .",
          ci=_same("zizmor --persona=pedantic --offline .")),
    Check("repo", "file length", "python3 tools/check_size.py", ci=_same("python3 tools/check_size.py")),
    Check("repo", "comment ban", "python3 tools/check_comments.py", ci=_same("python3 tools/check_comments.py")),
    Check("repo", "absolute claims", "python3 tools/check_claims.py", ci=_same("python3 tools/check_claims.py")),
    Check("repo", "exact pins", "python3 tools/check_pins.py", ci=_same("python3 tools/check_pins.py")),
    Check("repo", "tools tests", "python3 -m unittest discover -s tools",
          ci=_same("python3 -m unittest discover -s tools")),
    Check("repo", "agent hook tests", "python3 -m unittest discover -s .claude/hooks",
          ci=_same("python3 -m unittest discover -s .claude/hooks")),
)

AREAS: tuple[str, ...] = ("rust", "android", "ios", "repo")

AREA_PREFIXES: dict[str, tuple[str, ...]] = {
    "rust": ("crates/", "fuzz/", "protocol/", "Cargo.", "rust-toolchain.toml", "rustfmt.toml", "clippy.toml",
             "deny.toml", "supply-chain/", "tools/packaging/", "tools/compatibility/", "tools/fuzz.sh",
             "tools/workspace_dependencies.py"),
    "android": ("apps/android/", "crates/pact-ffi/", "tools/android_sarif.py", "tools/android_foldables.py", ".github/workflows/android.yml"),
    "ios": ("apps/ios/", "crates/pact-ffi/", "tools/packaging/", "tools/ios_results.py", ".github/workflows/ios.yml"),
}


def areas_for(paths: Iterable[str]) -> list[str]:
    touched = {"repo"}
    for path in paths:
        for area, prefixes in AREA_PREFIXES.items():
            if path.startswith(prefixes):
                touched.add(area)
    return [area for area in AREAS if area in touched]


def select(areas: Sequence[str], slow: bool) -> list[Check]:
    return [check for check in CHECKS if check.area in areas and (slow or not check.slow)]


def changed_paths(base: str) -> list[str]:
    def git(*args: str) -> list[str]:
        return subprocess.run(
            ["git", *args], cwd=ROOT, check=True, capture_output=True, text=True
        ).stdout.splitlines()

    merge_base = git("merge-base", base, "HEAD")[0]
    return git("diff", "--name-only", "--no-renames", merge_base) + git("ls-files", "--others", "--exclude-standard")


def foldables_changed() -> bool:
    """Compare the PR merge with its first parent, or the entire push with the previous main."""
    base = "HEAD^1"
    if os.environ.get("GITHUB_EVENT_NAME") != "pull_request":
        base = os.environ.get("PUSH_BEFORE", "")
        if not re.fullmatch("[a-f0-9]{40}", base) or base == "0" * 40:
            return True
    inputs = (
        *AREA_PREFIXES["android"], "crates/", "Cargo.toml", "Cargo.lock", "rust-toolchain.toml",
        "tools/check.py", "tools/test_check.py", "tools/test_android_foldables.py",
    )
    difference = subprocess.run(["git", "diff", "--quiet", base, "HEAD", "--", *inputs], cwd=ROOT)
    return difference.returncode != 0


def needs_ios(paths: Sequence[str]) -> bool:
    """True when a change can alter a result of the iOS jobs. A path that no rule names runs them."""
    return not paths or any(
        path.startswith(IOS_INPUTS_THERE)
        or not (path.startswith(NOT_IOS_INPUTS) or ("/" not in path and path.endswith(".md")))
        for path in paths
    )


OPERATORS = frozenset("();|&")
RESERVED = frozenset(
    {"{", "}", "!", "if", "then", "elif", "else", "fi", "while", "until", "do", "done", "for", "case", "esac"}
    | {"select", "function", "time"}
)
WRAPPERS: dict[str, frozenset[str]] = {
    "xargs": frozenset({"-n", "-I", "-J", "-P", "-L", "-s", "-E", "-d", "-a", "--max-args", "--max-procs"}),
    "env": frozenset({"-u", "-C", "-S", "-P", "--unset", "--chdir"}),
}
BUILTINS = frozenset(
    {"cd", "set", "export", "unset", "test", "true", "false", ":", "[", "[[", "source", ".", "eval", "exec", "exit"}
    | {"read", "wait", "trap", "shift", "return", "pushd", "popd", "local", "declare"}
)


CARGO_COMPONENTS = frozenset({"fmt", "clippy", "miri"})
CARGO_EXTERNAL = frozenset({"deny", "vet", "shear", "fuzz", "ndk", "nextest"})


def invocations(command: str) -> list[list[str]]:
    lexer = shlex.shlex(command, posix=True, punctuation_chars=True)
    lexer.whitespace_split = True
    found: list[list[str]] = []
    expect, wrapper, value, loop = True, "", False, False
    for word in lexer:
        if set(word) <= OPERATORS:
            expect, wrapper, value, loop = True, "", False, False
        elif not expect:
            if found and not loop:
                found[-1].append(word)
        elif loop:
            continue
        elif word in RESERVED and not wrapper:
            loop = word in ("for", "case", "select", "function")
        elif value:
            value = False
        elif wrapper and word.startswith("-"):
            value = word in WRAPPERS[wrapper]
        elif "=" in word:
            continue
        elif word in WRAPPERS:
            wrapper = word
        else:
            found.append([word])
            expect, wrapper = False, ""
    return found


def programs(command: str) -> list[str]:
    return [words[0] for words in invocations(command)]


HOST_TRIPLE = r"-[a-z0-9_]+-[a-z0-9_]+-[a-z0-9_]+(?:-[a-z0-9_]+)?"


def toolchain_dirs(toolchain: str) -> list[str]:
    home = os.environ.get("RUSTUP_HOME") or os.path.join(os.path.expanduser("~"), ".rustup")
    name = re.compile(re.escape(toolchain) + HOST_TRIPLE)
    found = glob.glob(os.path.join(home, "toolchains", glob.escape(toolchain) + "-*"))
    return sorted(path for path in found if name.fullmatch(os.path.basename(path)))


def missing_cargo_part(arguments: list[str]) -> str | None:
    toolchain = arguments[0][1:] if arguments and arguments[0].startswith("+") else ""
    rest = arguments[1:] if toolchain else arguments
    subcommand = rest[0] if rest and not rest[0].startswith("-") else ""
    if toolchain:
        found = toolchain_dirs(toolchain)
        if not found:
            return f"Rust toolchain {toolchain}"
        if subcommand in CARGO_COMPONENTS and not any(
            os.path.isfile(os.path.join(path, "bin", f"cargo-{subcommand}")) for path in found
        ):
            return f"cargo-{subcommand} of {toolchain}"
        if subcommand == "miri" and not any(
            os.path.isdir(os.path.join(path, "lib", "rustlib", "src")) for path in found
        ):
            return f"rust-src of {toolchain}"
    if subcommand in CARGO_EXTERNAL and not shutil.which(f"cargo-{subcommand}"):
        return f"cargo-{subcommand}"
    return None


def missing_tool(check: Check) -> str | None:
    try:
        found = invocations(check.command)
    except ValueError:
        return None
    for words in found:
        tool = words[0]
        if "/" in tool or tool in BUILTINS:
            continue
        if not shutil.which(tool):
            return tool
        if tool == "cargo":
            part = missing_cargo_part(words[1:])
            if part:
                return part
    return None


def runnable(check: Check) -> tuple[str, str | None]:
    """Returns the command to run and the missing tool, if neither the command nor its fallback can run."""
    tool = missing_tool(check)
    if tool and check.fallback and not missing_tool(Check(check.area, check.name, check.fallback)):
        return check.fallback, None
    return check.command, tool


def run(checks: Sequence[Check]) -> int:
    failed: list[str] = []
    for check in checks:
        print(f"== {check.area}: {check.name}: {check.command}", flush=True)
        command, tool = runnable(check)
        if command != check.command:
            print(f"== `{programs(check.command)[0]}` is not installed; the fallback runs: {command}", flush=True)
        if tool:
            print(f"== `{tool}` is not installed: tools/README.md, section \"Toolchain\", gives the setup", flush=True)
            failed.append(f"{check.area}: {check.name} (`{tool}` is not installed)")
            continue
        code = subprocess.run(
            command, shell=True, cwd=ROOT / check.cwd, env=os.environ, check=False
        ).returncode
        print(f"== exit {code}", flush=True)
        if code != 0:
            failed.append(f"{check.area}: {check.name} (exit {code})")
    for line in failed:
        print(f"FAILED {line}")
    return 1 if failed else 0


def main(argv: Sequence[str]) -> int:
    parser = argparse.ArgumentParser(description="Run the checks of the touched areas.")
    parser.add_argument("--base", default="main")
    parser.add_argument("--area", action="append", choices=AREAS)
    parser.add_argument("--all", action="store_true")
    parser.add_argument("--slow", action="store_true")
    parser.add_argument("--list", action="store_true")
    parser.add_argument("--ios-scope", action="store_true", help="CI: print ios=true when HEAD needs the iOS jobs")
    parser.add_argument("--foldables-scope", action="store_true", help="CI: select the Fold and Flip jobs")
    options = parser.parse_args(argv)
    if options.foldables_scope:
        print(f"foldables={str(foldables_changed()).lower()}")
        return 0
    if options.ios_scope:
        pull_request = os.environ.get("GITHUB_EVENT_NAME") == "pull_request"
        print(f"ios={str(not pull_request or needs_ios(changed_paths('HEAD^1'))).lower()}")
        return 0
    try:
        if options.all:
            areas = list(AREAS)
        elif options.area:
            areas = sorted(set(options.area) | {"repo"}, key=AREAS.index)
        else:
            areas = areas_for(changed_paths(options.base))
    except (OSError, subprocess.CalledProcessError, IndexError) as error:
        print(f"check: cannot find the changed files: {error}", file=sys.stderr)
        return 2
    checks = select(areas, options.slow)
    if options.list:
        for check in checks:
            print(f"{check.area}\t{check.cwd}\t{check.command}")
        for command, reason in CI_ONLY.items():
            print(f"ci-only\t.\t{command}: {reason}")
        return 0
    return run(checks)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
