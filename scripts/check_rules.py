#!/usr/bin/env python3
"""Zero-dependency production rules verifier for CODE-1..5, SEC-1..4, and TEST-5."""

import argparse
import os
from pathlib import Path
import shlex
import subprocess
import sys

from brace_header_parser import extract_sfc_scripts
from brace_lang_checks import check_brace_language
from lua_checks import check_lua_file
from python_ast_checks import check_python_ast
from rules_config import (
    AuditResult,
    BRACE_EXTENSIONS,
    EXIT_FAIL,
    EXIT_OK,
    IGNORED_DIRS,
    LUA_EXTENSIONS,
    MAX_FILE_LINES,
    PYTHON_EXTENSIONS,
    SFC_EXTENSIONS,
    SHELL_EXTENSIONS,
    WARN_FILE_LINES,
    is_auditable_file,
    is_secret_config_file,
)
from security_checks import check_secret_lines, validate_target_path
from shell_checks import check_shell_file


def iter_code_files(root_dir: Path) -> list[Path]:
    """Collect auditable code and secret-config files strictly inside root_dir."""
    if root_dir.is_file():
        return [root_dir] if is_auditable_file(root_dir) else []
    collected_files: list[Path] = []
    for current_root, dir_names, file_names in os.walk(root_dir):
        dir_names[:] = sorted(name for name in dir_names if name not in IGNORED_DIRS)
        for file_name in sorted(file_names):
            candidate = (Path(current_root) / file_name).resolve()
            if not is_auditable_file(candidate):
                continue
            if root_dir in candidate.parents:
                collected_files.append(candidate)
    return collected_files


def _check_file_length(file_path: Path, line_count: int, result: AuditResult) -> None:
    """Enforce CODE-1 file review threshold (300) and hard cap (450)."""
    if line_count > MAX_FILE_LINES:
        result.errors.append(
            f"CODE-1: {file_path} has {line_count} lines (max {MAX_FILE_LINES})"
        )
    elif line_count > WARN_FILE_LINES:
        result.warnings.append(
            f"CODE-1: {file_path} has {line_count} lines (review threshold {WARN_FILE_LINES})"
        )


def audit_single_file(file_path: Path) -> AuditResult:
    """Run line-count, secret, and language-specific structural checks on one file."""
    result = AuditResult()
    try:
        source_text = file_path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as exc:
        result.errors.append(f"SEC-2: Cannot read {file_path}: {exc}")
        return result
    lines = source_text.splitlines()
    if is_secret_config_file(file_path):
        result.errors.extend(check_secret_lines(file_path, lines, is_config=True))
        return result
    _check_file_length(file_path, len(lines), result)
    result.errors.extend(check_secret_lines(file_path, lines))
    suffix = file_path.suffix
    if suffix in PYTHON_EXTENSIONS:
        result.extend(check_python_ast(file_path, source_text))
    elif suffix in BRACE_EXTENSIONS:
        result.extend(check_brace_language(file_path, source_text))
    elif suffix in SFC_EXTENSIONS:
        script_source = extract_sfc_scripts(source_text)
        result.extend(check_brace_language(file_path, script_source))
    elif suffix in LUA_EXTENSIONS:
        result.extend(check_lua_file(file_path, source_text))
    elif suffix in SHELL_EXTENSIONS:
        result.extend(check_shell_file(file_path, source_text))
    return result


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
    """Validate target paths and deduplicate discovered auditable files."""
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
    parser.add_argument(
        "--strict",
        action="store_true",
        help="Treat advisory review warnings as blocking failures.",
    )
    return parser.parse_args(argv)


def _print_summary(report: AuditResult, file_count: int, strict: bool) -> int:
    """Print findings separated by severity and return process exit code."""
    for warning in report.warnings:
        print(f"WARNING: {warning}")
    for error in report.errors:
        print(f"ERROR: {error}")
    err_count = len(report.errors)
    warn_count = len(report.warnings)
    if err_count or (strict and warn_count):
        print(
            f"FAIL: {err_count} error(s), {warn_count} warning(s) "
            f"across {file_count} file(s)."
        )
        return EXIT_FAIL
    if warn_count:
        print(
            f"PASS WITH WARNINGS: 0 errors, {warn_count} warning(s) "
            f"across {file_count} file(s). Review warnings above."
        )
        return EXIT_OK
    print(f"PASS: 0 errors, 0 warnings across {file_count} file(s).")
    return EXIT_OK


def main(argv: list[str] | None = None) -> int:
    """Run all configured verification checks and return status code."""
    args = parse_cli_args(sys.argv[1:] if argv is None else argv)
    try:
        resolved_targets, code_files = collect_target_files(args.targets)
    except ValueError as exc:
        print(str(exc), file=sys.stderr)
        return EXIT_FAIL
    report = AuditResult()
    for code_file in code_files:
        report.extend(audit_single_file(code_file))
    if args.test_cmd:
        report.errors.extend(run_project_tests(resolved_targets[0], args.test_cmd))
    return _print_summary(report, len(code_files), args.strict)


if __name__ == "__main__":
    sys.exit(main())
