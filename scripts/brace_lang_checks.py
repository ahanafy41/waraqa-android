"""Structural checks (CODE-1 function length and CODE-3 nesting) for brace languages."""

from dataclasses import dataclass, field
from pathlib import Path

from brace_header_parser import (
    BRACE_EXTENSIONS,
    classify_header,
    extract_header,
    strip_comments_and_strings,
)

MAX_FUNCTION_LINES = 30
MAX_NESTING_DEPTH = 3

__all__ = ["BRACE_EXTENSIONS", "check_brace_language"]


@dataclass
class _ScanState:
    file_path: Path
    paren_depth: int = 0
    control_depth: int = 0
    segments: list[tuple[int, str]] = field(default_factory=list)
    chunk: list[str] = field(default_factory=list)
    stack: list[tuple[str, str, int, int]] = field(default_factory=list)
    violations: list[str] = field(default_factory=list)


def _flush_chunk(state: _ScanState, line_num: int) -> None:
    """Commit buffered characters on the current line as a header segment."""
    text = "".join(state.chunk).strip()
    state.chunk.clear()
    if text and not text.startswith("@"):
        state.segments.append((line_num, text))


def _handle_open_brace(state: _ScanState, line_num: int) -> None:
    """Push a new block frame and check CODE-3 nesting depth."""
    _flush_chunk(state, line_num)
    start_line, header = extract_header(state.segments)
    state.segments.clear()
    kind, name = classify_header(header, state.paren_depth)
    if kind == "control":
        state.stack.append((kind, name, line_num, state.control_depth))
        state.control_depth += 1
        if state.control_depth > MAX_NESTING_DEPTH:
            state.violations.append(
                f"CODE-3: {state.file_path}:{line_num} nesting depth "
                f"{state.control_depth} exceeds max {MAX_NESTING_DEPTH}"
            )
        return
    saved_depth = state.control_depth
    state.stack.append((kind, name, start_line or line_num, saved_depth))
    if kind in ("function", "container"):
        state.control_depth = 0


def _handle_close_brace(state: _ScanState, line_num: int) -> None:
    """Pop the active block frame and check CODE-1 function length."""
    state.chunk.clear()
    state.segments.clear()
    if not state.stack:
        return
    kind, name, start_line, saved_depth = state.stack.pop()
    state.control_depth = saved_depth
    if kind != "function":
        return
    func_length = line_num - start_line + 1
    if func_length > MAX_FUNCTION_LINES:
        state.violations.append(
            f"CODE-1: {state.file_path}:{start_line} function '{name}' "
            f"has {func_length} lines (max {MAX_FUNCTION_LINES})"
        )


def _scan_line(state: _ScanState, line_num: int, line_text: str) -> None:
    """Process one sanitized source line character by character."""
    for ch in line_text:
        if ch == "(":
            state.paren_depth += 1
            state.chunk.append(ch)
        elif ch == ")":
            state.paren_depth = max(0, state.paren_depth - 1)
            state.chunk.append(ch)
        elif ch == ";" and state.paren_depth == 0:
            state.chunk.clear()
            state.segments.clear()
        elif ch == "{":
            _handle_open_brace(state, line_num)
        elif ch == "}":
            _handle_close_brace(state, line_num)
        else:
            state.chunk.append(ch)
    _flush_chunk(state, line_num)


def check_brace_language(file_path: Path, source_text: str) -> list[str]:
    """Run CODE-1 and CODE-3 checks on a brace-delimited source file."""
    sanitized = strip_comments_and_strings(source_text, file_path.suffix)
    state = _ScanState(file_path=file_path)
    for line_num, line_text in enumerate(sanitized.splitlines(), start=1):
        _scan_line(state, line_num, line_text)
    return state.violations
