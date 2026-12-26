#!/usr/bin/env python3
"""Zero-dependency production rules verifier for CODE-1..3, SEC-1..4, and TEST-5."""

import argparse
import os
import shlex
import subprocess
import sys
from pathlib import Path

from brace_lang_checks import BRACE_EXTENSIONS, check_brace_language
from python_ast_checks import check_python_ast
from security_checks import check_secret_lines, validate_target_path

MAX_FILE_LINES = 150
EXIT_OK = 0
EXIT_FAIL = 1
CODE_EXTENSIONS = frozenset({
    ".py", ".js", ".ts", ".jsx", ".tsx", ".java", ".kt", ".go", ".rs",
    ".c", ".cpp", ".h", ".hpp", ".sh", ".lua", ".rb", ".php", ".cs",
})
IGNORED_DIRS = frozenset({
    ".git", ".gradle", ".idea", ".next", ".cache",
    ".pytest_cache", ".mypy_cache", ".venv", "venv",
    "node_modules", "__pycache__", "dist", "build",
    "target", "out", "bin", "obj",
})


def iter_code_files(root_dir: Path) -> list[Path]:
    """Collect code files strictly contained inside root_dir."""
    if root_dir.is_file():
        return [root_dir] if root_dir.suffix in CODE_EXTENSIONS else []
    collected_files: list[Path] = []
    for current_root, dir_names, file_names in os.walk(root_dir):
        dir_names[:] = sorted(name for name in dir_names if name not in IGNORED_DIRS)
        for file_name in sorted(file_names):
            candidate = (Path(current_root) / file_name).resolve()
            if candidate.suffix not in CODE_EXTENSIONS:
                continue
            if root_dir in candidate.parents:
                collected_files.append(candidate)
    return collected_files


def audit_single_file(file_path: Path) -> list[str]:
    """Run line-count, secret, and structural checks on one code file."""
    try:
        source_text = file_path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as exc:
        return [f"SEC-2: Cannot read {file_path}: {exc}"]
    lines = source_text.splitlines()
    violations: list[str] = []
    if len(lines) > MAX_FILE_LINES:
        violations.append(
            f"CODE-1: {file_path} has {len(lines)} lines (max {MAX_FILE_LINES})"
        )
    violations.extend(check_secret_lines(file_path, lines))
    if file_path.suffix == ".py":
        violations.extend(check_python_ast(file_path, source_text))
    elif file_path.suffix in BRACE_EXTENSIONS:
        violations.extend(check_brace_language(file_path, source_text))
    return violations


def run_project_tests(work_dir: Path, test_cmd: str) -> list[str]:
    """Execute the configured test command safely without shell=True."""
    if "\x00" in test_cmd:
        return ["SEC-4: Test command contains null bytes."]
    try:
        cmd_parts = shlex.split(test_cmd)
    except ValueError as exc:
        return [f"SEC-2: Invalid test command syntax: {exc}"]
    if not cmd_parts:
        return ["SEC-4: Test command is empty."]
    run_cwd = work_dir if work_dir.is_dir() else work_dir.parent
    try:
        completed = subprocess.run(cmd_parts, cwd=run_cwd, check=False)
    except OSError as exc:
        return [f"SEC-2: Unable to execute test command: {exc}"]
    if completed.returncode != EXIT_OK:
        return [f"TEST-5: Test command failed with exit code {completed.returncode}"]
    return []


def collect_target_files(raw_targets: list[str]) -> tuple[list[Path], list[Path]]:
    """Validate target paths and deduplicate discovered code files."""
    resolved_targets = [validate_target_path(raw_path) for raw_path in raw_targets]
    seen: set[Path] = set()
    code_files: list[Path] = []
    for target in resolved_targets:
        for file_path in iter_code_files(target):
            if file_path not in seen:
                seen.add(file_path)
                code_files.append(file_path)
    return (resolved_targets, code_files)


def parse_cli_args(argv: list[str]) -> argparse.Namespace:
    """Parse CLI arguments for the rules verifier."""
    parser = argparse.ArgumentParser(description="Verify production code rules.")
    parser.add_argument(
        "targets",
        nargs="+",
        help="Target project directories or code files.",
    )
    parser.add_argument("--test-cmd", default="", help="Optional test command to run.")
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    """Run all configured verification checks and return status code."""
    args = parse_cli_args(sys.argv[1:] if argv is None else argv)
    try:
        resolved_targets, code_files = collect_target_files(args.targets)
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return EXIT_FAIL
    all_violations: list[str] = []
    for code_file in code_files:
        all_violations.extend(audit_single_file(code_file))
    if args.test_cmd:
        all_violations.extend(run_project_tests(resolved_targets[0], args.test_cmd))
    if all_violations:
        for violation in all_violations:
            print(violation)
        print(f"FAIL: {len(all_violations)} violation(s) across {len(code_files)} file(s).")
        return EXIT_FAIL
    print(f"PASS: 0 violations across {len(code_files)} file(s).")
    return EXIT_OK


if __name__ == "__main__":
    sys.exit(main())
