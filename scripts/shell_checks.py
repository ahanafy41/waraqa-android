"""Structural checks (CODE-1, CODE-3, CODE-5) for POSIX Shell, Bash, and Zsh."""

from dataclasses import dataclass, field
from pathlib import Path
import re

from rules_config import (
    AuditResult,
    MAX_COMPLEXITY,
    MAX_FUNCTION_LINES,
    MAX_NESTING_DEPTH,
    WARN_COMPLEXITY,
    WARN_FUNCTION_LINES,
)

SHELL_STRIP_RE = re.compile(
    r"#[^\n]*|\"(?:\\.|[^\"\\])*\"|'[^']*'"
)
SHELL_FUNC_RE = re.compile(
    r"^\s*(?:function\s+([A-Za-z_]\w*)(?:\s*\(\s*\))?|([A-Za-z_]\w*)\s*\(\s*\))\s*\{"
)
SHELL_TOKEN_RE = re.compile(
    r"\b(?:if|elif|fi|for|while|until|done|case|esac)\b|&&|\|\||[{}]"
)
SHELL_CASE_ARM_RE = re.compile(r"^\s*(?!\*\))[^;\s][^)]*\)")


@dataclass
class _ShellFrame:
    kind: str
    name: str
    start_line: int
    saved_depth: int
    complexity: int = 1


@dataclass
class _ShellState:
    file_path: Path
    control_depth: int = 0
    stack: list[_ShellFrame] = field(default_factory=list)
    result: AuditResult = field(default_factory=AuditResult)


def _preserve_newlines(match: re.Match[str]) -> str:
    """Replace comments/strings while preserving exact line numbers."""
    newlines = match.group(0).count("\n")
    return "\n" * newlines if newlines else " "


def _active_function(state: _ShellState) -> _ShellFrame | None:
    """Return the innermost open shell function frame, if any."""
    for frame in reversed(state.stack):
        if frame.kind == "function":
            return frame
    return None


def _bump_complexity(state: _ShellState) -> None:
    """Increment cyclomatic complexity on the active shell function."""
    func = _active_function(state)
    if func is not None:
        func.complexity += 1


def _push_control(state: _ShellState, name: str, line_num: int) -> None:
    """Push a shell control block and enforce CODE-3 max nesting depth."""
    if name != "case":
        _bump_complexity(state)
    state.stack.append(_ShellFrame("control", name, line_num, state.control_depth))
    state.control_depth += 1
    if state.control_depth > MAX_NESTING_DEPTH:
        state.result.errors.append(
            f"CODE-3: {state.file_path}:{line_num} nesting depth "
            f"{state.control_depth} exceeds max {MAX_NESTING_DEPTH}"
        )


def _pop_matching(state: _ShellState, expected_names: tuple[str, ...]) -> None:
    """Pop the most recent matching control block from the shell stack."""
    for idx in range(len(state.stack) - 1, -1, -1):
        if state.stack[idx].kind == "control" and state.stack[idx].name in expected_names:
            frame = state.stack.pop(idx)
            state.control_depth = frame.saved_depth
            return


def _close_brace(state: _ShellState, line_num: int) -> None:
    """Pop a brace/function frame and emit CODE-1 and CODE-5 metrics."""
    if not state.stack:
        return
    frame = state.stack.pop()
    state.control_depth = frame.saved_depth
    if frame.kind != "function":
        return
    length = line_num - frame.start_line + 1
    if length > MAX_FUNCTION_LINES:
        state.result.errors.append(
            f"CODE-1: {state.file_path}:{frame.start_line} function '{frame.name}' "
            f"has {length} lines (max {MAX_FUNCTION_LINES})"
        )
    elif length > WARN_FUNCTION_LINES:
        state.result.warnings.append(
            f"CODE-1: {state.file_path}:{frame.start_line} function '{frame.name}' "
            f"has {length} lines (review threshold {WARN_FUNCTION_LINES})"
        )
    if frame.complexity > MAX_COMPLEXITY:
        state.result.errors.append(
            f"CODE-5: {state.file_path}:{frame.start_line} function '{frame.name}' "
            f"has cyclomatic complexity {frame.complexity} (max {MAX_COMPLEXITY})"
        )
    elif frame.complexity >= WARN_COMPLEXITY:
        state.result.warnings.append(
            f"CODE-5: {state.file_path}:{frame.start_line} function '{frame.name}' "
            f"has cyclomatic complexity {frame.complexity} (review threshold {WARN_COMPLEXITY})"
        )


def _process_shell_token(state: _ShellState, token: str, line_num: int) -> None:
    """Update shell structural stack for one keyword or brace."""
    if token in ("if", "for", "while", "until", "case"):
        _push_control(state, token, line_num)
    elif token in ("elif", "&&", "||"):
        _bump_complexity(state)
    elif token == "fi":
        _pop_matching(state, ("if",))
    elif token == "done":
        _pop_matching(state, ("for", "while", "until"))
    elif token == "esac":
        _pop_matching(state, ("case",))
    elif token == "{":
        state.stack.append(_ShellFrame("block", "{", line_num, state.control_depth))
    elif token == "}":
        _close_brace(state, line_num)


def _scan_shell_line(state: _ShellState, line_num: int, line_text: str) -> None:
    """Scan one sanitized shell source line for functions, controls, and case arms."""
    func_match = SHELL_FUNC_RE.match(line_text)
    if func_match:
        func_name = func_match.group(1) or func_match.group(2) or "<shell>"
        state.stack.append(_ShellFrame("function", func_name, line_num, state.control_depth))
        state.control_depth = 0
        line_text = line_text[func_match.end() :]
    if state.stack and state.stack[-1].name == "case" and SHELL_CASE_ARM_RE.match(line_text):
        _bump_complexity(state)
    for match in SHELL_TOKEN_RE.finditer(line_text):
        _process_shell_token(state, match.group(0), line_num)


def check_shell_file(file_path: Path, source_text: str) -> AuditResult:
    """Run CODE-1, CODE-3, and CODE-5 structural checks on a shell script."""
    sanitized = SHELL_STRIP_RE.sub(_preserve_newlines, source_text)
    state = _ShellState(file_path=file_path)
    for line_num, line_text in enumerate(sanitized.splitlines(), start=1):
        _scan_shell_line(state, line_num, line_text)
    return state.result
