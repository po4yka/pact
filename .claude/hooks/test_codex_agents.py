# SPDX-License-Identifier: MPL-2.0
"""Tests of the Codex agent generator. Run: python3 -m unittest discover -s .claude/hooks -v"""

from __future__ import annotations

import io
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import codex_agents as gen

try:
    import tomllib  # Python 3.11 and later
except ModuleNotFoundError:  # Python 3.9 and 3.10 have no TOML parser in the standard library
    tomllib = None

AUDITORS: tuple[str, ...] = (
    "ffi-boundary-auditor",
    "layer-auditor",
    "privacy-reviewer",
    "unsafe-auditor",
    "vector-reviewer",
)


class DriftTests(unittest.TestCase):
    def test_generated_files_are_current(self) -> None:
        # Fails when a Markdown agent changed and the TOML was not generated again.
        self.assertEqual(gen.main(["--check"]), 0, "run: python3 .claude/hooks/codex_agents.py")

    def test_each_auditor_has_a_codex_role(self) -> None:
        names = sorted(path.stem for path in gen.TARGET_DIR.glob("*.toml"))
        self.assertEqual(names, sorted(AUDITORS))

    def test_each_file_has_spdx_and_read_only_sandbox(self) -> None:
        for name in AUDITORS:
            text = (gen.TARGET_DIR / f"{name}.toml").read_text(encoding="utf-8")
            self.assertTrue(text.startswith(f"# {gen.SPDX_TAG}\n"), name)
            self.assertIn('\nsandbox_mode = "read-only"\n', text, name)


@unittest.skipIf(tomllib is None, "tomllib needs Python 3.11; DriftTests still compare the text on 3.9")
class TomlContentTests(unittest.TestCase):
    """The TOML parses, and its fields equal the Markdown source."""

    def test_fields_equal_markdown(self) -> None:
        for name in AUDITORS:
            source = gen.SOURCE_DIR / f"{name}.md"
            fields, body = gen.split_front_matter(source.read_text(encoding="utf-8"), source.name)
            with (gen.TARGET_DIR / f"{name}.toml").open("rb") as handle:
                role = tomllib.load(handle)
            self.assertEqual(set(role), {"name", "description", "sandbox_mode", "developer_instructions"}, name)
            self.assertEqual(role["name"], fields["name"])
            self.assertEqual(role["description"], gen.toml_description(fields["description"]))
            self.assertNotIn("no Edit or Write tool", role["description"], name)
            self.assertTrue(role["developer_instructions"].endswith(body), name)
            self.assertNotIn("SPDX", role["developer_instructions"], name)
            for skill in fields.get("skills", []):
                self.assertIn(f"`{skill}`", role["developer_instructions"].splitlines()[0], name)

    def test_quotes_and_backslashes_round_trip(self) -> None:
        multiline = 'a "quoted" \\ value with """ three quotes\n'
        single = 'q "x" \\ y'
        document = "x = " + gen.toml_multiline(multiline) + "\ny = " + gen.toml_basic(single) + "\n"
        parsed = tomllib.loads(document)
        self.assertEqual(parsed["x"], multiline)
        self.assertEqual(parsed["y"], single)


AGENT_MD = (
    "---\nname: probe\ndescription: Probe; it has no Edit or Write tool and its prompt forbids changes.\n"
    "tools: Read\nskills:\n  - a:b\n---\n\n" + gen.SPDX_COMMENT + "\n\nDo not edit files.\n"
)


class GeneratorRunTests(unittest.TestCase):
    """main() on a temporary repository: write, check, stale, and extra files."""

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        repo = Path(self.tmp.name).resolve()
        self.saved = (gen.REPO, gen.SOURCE_DIR, gen.TARGET_DIR)
        gen.REPO, gen.SOURCE_DIR, gen.TARGET_DIR = repo, repo / ".claude/agents", repo / ".codex/agents"
        gen.SOURCE_DIR.mkdir(parents=True)
        (gen.SOURCE_DIR / "probe.md").write_text(AGENT_MD, encoding="utf-8")

    def tearDown(self) -> None:
        gen.REPO, gen.SOURCE_DIR, gen.TARGET_DIR = self.saved
        self.tmp.cleanup()

    def run_main(self, *args: str) -> int:
        with redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
            return gen.main(list(args))

    def test_missing_file_fails_check_then_write_fixes_it(self) -> None:
        self.assertEqual(self.run_main("--check"), 1)
        self.assertEqual(self.run_main(), 0)
        self.assertEqual(self.run_main("--check"), 0)

    def test_stale_file_fails_check(self) -> None:
        self.run_main()
        target = gen.TARGET_DIR / "probe.toml"
        target.write_text(target.read_text(encoding="utf-8") + "# edited\n", encoding="utf-8")
        self.assertEqual(self.run_main("--check"), 1)

    def test_extra_file_fails_check(self) -> None:
        self.run_main()
        (gen.TARGET_DIR / "orphan.toml").write_text("name = 'orphan'\n", encoding="utf-8")
        self.assertEqual(self.run_main("--check"), 1)

    def test_description_claim_is_replaced(self) -> None:
        text = gen.render(gen.SOURCE_DIR / "probe.md")
        self.assertNotIn("no Edit or Write tool", text)
        self.assertIn("apply_patch", text.split("\n")[3])

    def test_other_wording_of_tool_claim_is_an_error(self) -> None:
        source = gen.SOURCE_DIR / "probe.md"
        source.write_text(AGENT_MD.replace("and its prompt forbids changes", "at all"), encoding="utf-8")
        with self.assertRaises(gen.FrontMatterError):
            gen.render(source)

    def test_name_differs_from_file_name_is_an_error(self) -> None:
        (gen.SOURCE_DIR / "other.md").write_text(AGENT_MD, encoding="utf-8")
        with self.assertRaises(gen.FrontMatterError):
            gen.render(gen.SOURCE_DIR / "other.md")

    def test_missing_description_is_an_error(self) -> None:
        source = gen.SOURCE_DIR / "probe.md"
        without = "\n".join(line for line in AGENT_MD.split("\n") if not line.startswith("description:"))
        source.write_text(without, encoding="utf-8")
        with self.assertRaises(gen.FrontMatterError):
            gen.render(source)

    def test_skills_value_not_a_list_is_an_error(self) -> None:
        source = gen.SOURCE_DIR / "probe.md"
        source.write_text(AGENT_MD.replace("skills:\n  - a:b\n", "skills: a:b\n"), encoding="utf-8")
        with self.assertRaises(gen.FrontMatterError):
            gen.render(source)


class TomlStringTests(unittest.TestCase):
    def test_control_character_is_an_error(self) -> None:
        for value in ("a\x00b", "a\x7fb", "a\x0cb"):
            with self.assertRaises(gen.FrontMatterError):
                gen.toml_basic(value)
            with self.assertRaises(gen.FrontMatterError):
                gen.toml_multiline(value)

    def test_tab_is_permitted(self) -> None:
        self.assertEqual(gen.toml_basic("a\tb"), '"a\tb"')


class FrontMatterTests(unittest.TestCase):
    def test_unknown_key_is_an_error(self) -> None:
        with self.assertRaises(gen.FrontMatterError):
            gen.split_front_matter("---\nname: a\nmodel: x\n---\nBody\n", "a.md")

    def test_quoted_value_is_an_error(self) -> None:
        with self.assertRaises(gen.FrontMatterError):
            gen.split_front_matter('---\nname: "a"\n---\nBody\n', "a.md")

    def test_form_feed_in_body_is_kept(self) -> None:
        _, body = gen.split_front_matter("---\nname: a\n---\nx\x0cy\n", "a.md")
        self.assertEqual(body, "x\x0cy\n")

    def test_reads_values_and_list(self) -> None:
        text = "---\nname: a\ndescription: b: c\nskills:\n  - x:y\n  - z\n---\n\n" + gen.SPDX_COMMENT + "\n\nBody.\n"
        fields, body = gen.split_front_matter(text, "a.md")
        self.assertEqual(fields, {"name": "a", "description": "b: c", "skills": ["x:y", "z"]})
        self.assertEqual(body, "Body.\n")

    def test_unsupported_line_is_an_error(self) -> None:
        with self.assertRaises(gen.FrontMatterError):
            gen.split_front_matter("---\nname: a\n  indented: x\n---\nBody\n", "a.md")

    def test_missing_closing_line_is_an_error(self) -> None:
        with self.assertRaises(gen.FrontMatterError):
            gen.split_front_matter("---\nname: a\nBody\n", "a.md")

    def test_duplicate_key_is_an_error(self) -> None:
        with self.assertRaises(gen.FrontMatterError):
            gen.split_front_matter("---\nname: a\nname: b\n---\nBody\n", "a.md")


if __name__ == "__main__":
    unittest.main()
