"""Structural checks (CODE-1..5) for Lua / AndroLua+."""

from dataclasses import dataclass, field
from pathlib import Path
import re

from rules_config import (
    AuditResult,
    MAX_COMPLEXITY,
    MAX_FUNCTION_LINES,
    MAX_FUNCTION_PARAMS,
    MAX_NESTING_DEPTH,
    WARN_COMPLEXITY,
    WARN_FUNCTION_LINES,
)

LUA_STRIP_RE = re.compile(
    r"--\[(=*)\[[\s\S]*?\]\1\]|--[^\n]*|\[(=*)\[[\s\S]*?\]\2\]"
    r"|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\\n])*'"
)
LUA_FUNC_HEADER_RE = re.compile(
    r"\bfunction(?:\s+([A-Za-z_][\w.:]*))?\s*\(([^)]*)\)"
)
LUA_TOKEN_RE = re.compile(
    r"\b(?:function|if|elseif|for|while|repeat|until|do|end|and|or)\b"
)
LUA_SEMI_CRAM_RE = re.compile(r"[^;\s][^;]*;\s*[^;\s}]")
IGNORED_LUA_PARAMS = frozenset({"self", "..."})


@dataclass
class _LuaFrame:
    kind: str
    name: str
    start_line: int
    saved_depth: int
    complexity: int = 1


@dataclass
class _LuaState:
    file_path: Path
    control_depth: int = 0
    expect_loop_do: bool = False
    stack: list[_LuaFrame] = field(default_factory=list)
    result: AuditResult = field(default_factory=AuditResult)


def _preserve_newlines(match: re.Match[str]) -> str:
    """Replace matched comments/strings while preserving exact line counts."""
    newline_count = match.group(0).count("\n")
    return "\n" * newline_count if newline_count else " "


def _active_function(state: _LuaState) -> _LuaFrame | None:
    """Return the innermost open Lua function frame, if any."""
    for frame in reversed(state.stack):
        if frame.kind == "function":
            return frame
    return None


def _bump_complexity(state: _LuaState) -> None:
    """Increment cyclomatic complexity on the active Lua function."""
    func_frame = _active_function(state)
    if func_frame is not None:
        func_frame.complexity += 1


def _handle_lua_function(
    state: _LuaState,
    line_num: int,
    full_source: str,
    abs_pos: int,
) -> None:
    """Push a Lua function frame and validate single or multiline CODE-4 params."""
    header_match = LUA_FUNC_HEADER_RE.match(full_source, abs_pos)
    name = "<anonymous>"
    params_text = ""
    if header_match:
        name = header_match.group(1) or "<anonymous>"
        params_text = header_match.group(2) or ""
    raw_params = [part.strip() for part in params_text.split(",") if part.strip()]
    effective_params = [p for p in raw_params if p not in IGNORED_LUA_PARAMS]
    if len(effective_params) > MAX_FUNCTION_PARAMS:
        state.result.errors.append(
            f"CODE-4: {state.file_path}:{line_num} function '{name}' "
            f"has {len(effective_params)} parameters (max {MAX_FUNCTION_PARAMS})"
        )
    state.stack.append(_LuaFrame("function", name, line_num, state.control_depth))
    state.control_depth = 0


def _push_control_block(state: _LuaState, token: str, line_num: int) -> None:
    """Push a Lua control block and enforce CODE-3 nesting depth."""
    _bump_complexity(state)
    state.stack.append(_LuaFrame("control", token, line_num, state.control_depth))
    state.control_depth += 1
    if state.control_depth > MAX_NESTING_DEPTH:
        state.result.errors.append(
            f"CODE-3: {state.file_path}:{line_num} nesting depth "
            f"{state.control_depth} exceeds max {MAX_NESTING_DEPTH}"
        )


def _close_lua_frame(state: _LuaState, line_num: int) -> None:
    """Pop the top Lua frame and report CODE-1 and CODE-5 on functions."""
    if not state.stack:
        return
    frame = state.stack.pop()
    state.control_depth = frame.saved_depth
    if frame.kind != "function":
        return
    func_length = line_num - frame.start_line + 1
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


def _process_token(
    state: _LuaState,
    token: str,
    line_num: int,
    full_source: str,
    abs_pos: int,
) -> None:
    """Advance Lua block/nesting state for one structural keyword."""
    if token == "function":
        _handle_lua_function(state, line_num, full_source, abs_pos)
    elif token in ("if", "repeat"):
        _push_control_block(state, token, line_num)
    elif token in ("for", "while"):
        state.expect_loop_do = True
        _push_control_block(state, token, line_num)
    elif token == "do":
        if state.expect_loop_do:
            state.expect_loop_do = False
        else:
            state.stack.append(_LuaFrame("block", "do", line_num, state.control_depth))
    elif token in ("elseif", "and", "or"):
        _bump_complexity(state)
    elif token in ("end", "until"):
        _close_lua_frame(state, line_num)


def _check_lua_cramming(state: _LuaState, sanitized: str) -> None:
    """Detect semicolon-crammed statements on a single line (CODE-2)."""
    for line_num, line_text in enumerate(sanitized.splitlines(), start=1):
        if "{" in line_text or "}" in line_text:
            continue
        if LUA_SEMI_CRAM_RE.search(line_text):
            state.result.errors.append(
                f"CODE-2: {state.file_path}:{line_num} multiple statements on one line"
            )


def check_lua_file(file_path: Path, source_text: str) -> AuditResult:
    """Run CODE-1..5 checks on a Lua source file."""
    sanitized = LUA_STRIP_RE.sub(_preserve_newlines, source_text)
    state = _LuaState(file_path=file_path)
    _check_lua_cramming(state, sanitized)
    line_num = 1
    last_pos = 0
    for match in LUA_TOKEN_RE.finditer(sanitized):
        line_num += sanitized.count("\n", last_pos, match.start())
        last_pos = match.start()
        _process_token(state, match.group(0), line_num, sanitized, match.start())
    return state.result
