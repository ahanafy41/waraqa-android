"""Structural checks (CODE-1..5) for brace languages."""

from dataclasses import dataclass, field
from pathlib import Path
import re

from brace_header_parser import (
    CONSTRUCTOR_NAMES,
    classify_header,
    count_brace_params,
    extract_header,
    is_cpp_out_of_line_ctor,
    strip_comments_and_strings,
)
from rules_config import (
    AuditResult,
    CPP_EXTENSIONS,
    MAX_COMPLEXITY,
    MAX_FUNCTION_LINES,
    MAX_FUNCTION_PARAMS,
    MAX_NESTING_DEPTH,
    WARN_COMPLEXITY,
    WARN_FUNCTION_LINES,
)

DECISION_TOKEN_RE = re.compile(
    r"\b(?:if|for|foreach|while|catch|case)\b|&&|\|\|"
)
GO_CONTROL_HEADER_RE = re.compile(r"^\s*(?:else\s+if|if|for|switch)\b")
KOTLIN_WHEN_ARM_RE = re.compile(r"->")
RUST_MATCH_ARM_RE = re.compile(r"=>")
DEFAULT_ARM_RE = re.compile(r"^(?:else|_)\s*(?:->|=>)")


@dataclass
class _BlockFrame:
    kind: str
    name: str
    start_line: int
    saved_depth: int
    complexity: int = 1


@dataclass
class _ScanState:
    file_path: Path
    suffix: str
    paren_depth: int = 0
    bracket_depth: int = 0
    control_depth: int = 0
    line_had_semi: bool = False
    in_go_control_header: bool = False
    cram_reported_line: int = 0
    segments: list[tuple[int, str]] = field(default_factory=list)
    chunk: list[str] = field(default_factory=list)
    stack: list[_BlockFrame] = field(default_factory=list)
    result: AuditResult = field(default_factory=AuditResult)


def _active_function(state: _ScanState) -> _BlockFrame | None:
    """Return the innermost open function frame, if any."""
    for frame in reversed(state.stack):
        if frame.kind == "function":
            return frame
    return None


def _active_container_name(state: _ScanState) -> str:
    """Return the innermost enclosing class/struct name, if any."""
    for frame in reversed(state.stack):
        if frame.kind == "container" and frame.name:
            return frame.name
    return ""


def _in_statement_context(state: _ScanState) -> bool:
    """Return True when current scope is top-level or inside a function/control body."""
    return not state.stack or state.stack[-1].kind in ("function", "control")


def _count_match_arms(state: _ScanState, text: str) -> int:
    """Count Kotlin 'when' or Rust 'match' decision arms outside defaults."""
    if not state.stack or state.stack[-1].kind != "control":
        return 0
    if DEFAULT_ARM_RE.match(text):
        return 0
    block_name = state.stack[-1].name
    if block_name == "when" and state.suffix in (".kt", ".kts"):
        return len(KOTLIN_WHEN_ARM_RE.findall(text))
    if block_name == "match" and state.suffix == ".rs":
        return len(RUST_MATCH_ARM_RE.findall(text))
    return 0


def _record_chunk_complexity(state: _ScanState, text: str) -> None:
    """Add decision points found in one statement chunk to the active function."""
    func_frame = _active_function(state)
    if func_frame is None or not text:
        return
    func_frame.complexity += len(DECISION_TOKEN_RE.findall(text))
    func_frame.complexity += _count_match_arms(state, text)


def _flush_chunk(state: _ScanState, line_num: int) -> None:
    """Commit buffered characters on the current line as a header segment."""
    text = "".join(state.chunk).strip()
    state.chunk.clear()
    if not text:
        return
    if state.line_had_semi and _in_statement_context(state) and state.cram_reported_line != line_num:
        state.cram_reported_line = line_num
        state.result.errors.append(
            f"CODE-2: {state.file_path}:{line_num} multiple statements on one line"
        )
    _record_chunk_complexity(state, text)
    if not text.startswith("@"):
        state.segments.append((line_num, text))


def _check_function_params(
    state: _ScanState,
    name: str,
    params_text: str,
    header: str,
    start_line: int,
) -> None:
    """Enforce CODE-4 parameter count limit while exempting constructors."""
    if name in CONSTRUCTOR_NAMES or name == _active_container_name(state):
        return
    if state.suffix in CPP_EXTENSIONS and is_cpp_out_of_line_ctor(header):
        return
    param_count = count_brace_params(params_text)
    if param_count > MAX_FUNCTION_PARAMS:
        state.result.errors.append(
            f"CODE-4: {state.file_path}:{start_line} function '{name}' "
            f"has {param_count} parameters (max {MAX_FUNCTION_PARAMS})"
        )


def _handle_open_brace(state: _ScanState, line_num: int) -> None:
    """Push a new block frame and check CODE-3 nesting and CODE-4 params."""
    state.in_go_control_header = False
    _flush_chunk(state, line_num)
    start_line, header = extract_header(state.segments)
    state.segments.clear()
    kind, name, params_text = classify_header(header, state.paren_depth)
    if kind == "control":
        state.stack.append(_BlockFrame(kind, name, line_num, state.control_depth))
        state.control_depth += 1
        if state.control_depth > MAX_NESTING_DEPTH:
            state.result.errors.append(
                f"CODE-3: {state.file_path}:{line_num} nesting depth "
                f"{state.control_depth} exceeds max {MAX_NESTING_DEPTH}"
            )
        return
    effective_start = start_line or line_num
    if kind == "function":
        _check_function_params(state, name, params_text, header, effective_start)
    saved_depth = state.control_depth
    state.stack.append(_BlockFrame(kind, name, effective_start, saved_depth))
    if kind in ("function", "container"):
        state.control_depth = 0


def _report_function_metrics(state: _ScanState, frame: _BlockFrame, end_line: int) -> None:
    """Check CODE-1 function length and CODE-5 cyclomatic complexity on close."""
    func_length = end_line - frame.start_line + 1
    if func_length > MAX_FUNCTION_LINES:
        state.result.errors.append(
            f"CODE-1: {state.file_path}:{frame.start_line} function '{frame.name}' "
            f"has {func_length} lines (max {MAX_FUNCTION_LINES})"
        )
    elif func_length > WARN_FUNCTION_LINES:
        state.result.warnings.append(
            f"CODE-1: {state.file_path}:{frame.start_line} function '{frame.name}' "
            f"has {func_length} lines (review threshold {WARN_FUNCTION_LINES})"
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


def _handle_close_brace(state: _ScanState, line_num: int) -> None:
    """Pop the active block frame and emit function metrics."""
    _flush_chunk(state, line_num)
    state.segments.clear()
    if not state.stack:
        return
    frame = state.stack.pop()
    state.control_depth = frame.saved_depth
    if frame.kind == "function":
        _report_function_metrics(state, frame, line_num)


def _handle_semicolon(state: _ScanState, line_num: int) -> None:
    """Finalize statement at top-level punctuation and track line cramming."""
    had_text = bool("".join(state.chunk).strip())
    _flush_chunk(state, line_num)
    state.segments.clear()
    if had_text and _in_statement_context(state):
        state.line_had_semi = True


def _update_delimiter_depth(state: _ScanState, ch: str) -> bool:
    """Update paren or bracket nesting depth and buffer the character."""
    if ch == "(":
        state.paren_depth += 1
    elif ch == ")":
        state.paren_depth = max(0, state.paren_depth - 1)
    elif ch == "[":
        state.bracket_depth += 1
    elif ch == "]":
        state.bracket_depth = max(0, state.bracket_depth - 1)
    else:
        return False
    state.chunk.append(ch)
    return True


def _scan_char(state: _ScanState, line_num: int, ch: str) -> None:
    """Dispatch one sanitized source character to brace and delimiter handlers."""
    if _update_delimiter_depth(state, ch):
        return
    if ch == ";" and state.paren_depth == 0 and state.bracket_depth == 0 and not state.in_go_control_header:
        _handle_semicolon(state, line_num)
    elif ch == "{":
        _handle_open_brace(state, line_num)
    elif ch == "}":
        _handle_close_brace(state, line_num)
    else:
        state.chunk.append(ch)


def _scan_line(state: _ScanState, line_num: int, line_text: str) -> None:
    """Process one sanitized source line character by character."""
    state.line_had_semi = False
    state.in_go_control_header = (
        state.suffix == ".go" and bool(GO_CONTROL_HEADER_RE.match(line_text))
    )
    for ch in line_text:
        _scan_char(state, line_num, ch)
    _flush_chunk(state, line_num)


def check_brace_language(file_path: Path, source_text: str) -> AuditResult:
    """Run CODE-1..5 structural checks on brace-delimited source files."""
    sanitized = strip_comments_and_strings(source_text, file_path.suffix)
    state = _ScanState(file_path=file_path, suffix=file_path.suffix)
    for line_num, line_text in enumerate(sanitized.splitlines(), start=1):
        _scan_line(state, line_num, line_text)
    return state.result
