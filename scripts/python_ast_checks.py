"""Python AST static checks enforcing CODE-1, CODE-2, and CODE-3."""

import ast
from pathlib import Path

MAX_FUNCTION_LINES = 30
MAX_NESTING_DEPTH = 3
STMT_LIST_ATTRS = ("body", "orelse", "finalbody")
SCOPE_RESET_NODES = (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)


def _build_node_tuple(names: tuple[str, ...]) -> tuple[type, ...]:
    """Resolve optional AST node classes safely across Python versions."""
    resolved = [getattr(ast, name) for name in names if hasattr(ast, name)]
    return tuple(resolved)


CONTROL_FLOW_NODES = _build_node_tuple((
    "If", "For", "AsyncFor", "While", "With", "AsyncWith",
    "Try", "TryStar", "Match",
))
COMPOUND_NODES = _build_node_tuple((
    "If", "For", "AsyncFor", "While", "With", "AsyncWith", "Try", "TryStar",
    "FunctionDef", "AsyncFunctionDef", "ClassDef", "ExceptHandler", "Match",
))


def _check_function_lengths(file_path: Path, tree: ast.AST) -> list[str]:
    """Enforce CODE-1 maximum function length (30 lines) via AST."""
    violations: list[str] = []
    for node in ast.walk(tree):
        if not isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
            continue
        end_line = getattr(node, "end_lineno", node.lineno)
        func_length = end_line - node.lineno + 1
        if func_length > MAX_FUNCTION_LINES:
            violations.append(
                f"CODE-1: {file_path}:{node.lineno} function '{node.name}' "
                f"has {func_length} lines (max {MAX_FUNCTION_LINES})"
            )
    return violations


def _check_inline_header(file_path: Path, node: ast.AST) -> list[str]:
    """Detect inline compound suites such as 'if cond: return 1' (CODE-2)."""
    if not isinstance(node, COMPOUND_NODES):
        return []
    body = getattr(node, "body", None)
    node_line = getattr(node, "lineno", None)
    if not body or node_line is None or body[0].lineno != node_line:
        return []
    return [
        f"CODE-2: {file_path}:{node_line} multiple statements on one line"
    ]


def _check_stmt_list_cramming(file_path: Path, stmts: list[ast.stmt]) -> list[str]:
    """Detect sibling statements crammed onto the same line with ';' (CODE-2)."""
    violations: list[str] = []
    previous_line = -1
    for stmt in stmts:
        current_line = getattr(stmt, "lineno", -1)
        if current_line > 0 and current_line == previous_line:
            violations.append(
                f"CODE-2: {file_path}:{current_line} multiple statements on one line"
            )
        previous_line = current_line
    return violations


def _check_line_cramming(file_path: Path, tree: ast.AST) -> list[str]:
    """Enforce CODE-2 one statement per line across the Python AST."""
    violations: list[str] = []
    for node in ast.walk(tree):
        violations.extend(_check_inline_header(file_path, node))
        for attr_name in STMT_LIST_ATTRS:
            stmts = getattr(node, attr_name, None)
            if isinstance(stmts, list):
                violations.extend(_check_stmt_list_cramming(file_path, stmts))
    return violations


def _is_elif_branch(parent: ast.AST, child: ast.AST) -> bool:
    """Return True when child is an elif branch at the same column as parent."""
    if not isinstance(parent, ast.If) or not isinstance(child, ast.If):
        return False
    is_sole_orelse = len(parent.orelse) == 1 and parent.orelse[0] is child
    return is_sole_orelse and child.col_offset == parent.col_offset


def _walk_nesting(
    file_path: Path,
    node: ast.AST,
    depth: int,
    violations: list[str],
) -> None:
    """Enforce CODE-3 maximum control-flow nesting depth of 3."""
    for child in ast.iter_child_nodes(node):
        if isinstance(child, SCOPE_RESET_NODES):
            _walk_nesting(file_path, child, 0, violations)
            continue
        next_depth = depth
        if isinstance(child, CONTROL_FLOW_NODES) and not _is_elif_branch(node, child):
            next_depth = depth + 1
        if next_depth > MAX_NESTING_DEPTH and next_depth != depth:
            violations.append(
                f"CODE-3: {file_path}:{child.lineno} nesting depth "
                f"{next_depth} exceeds max {MAX_NESTING_DEPTH}"
            )
        _walk_nesting(file_path, child, next_depth, violations)


def check_python_ast(file_path: Path, source_text: str) -> list[str]:
    """Run Python AST checks for CODE-1, CODE-2, and CODE-3."""
    try:
        parsed_tree = ast.parse(source_text, filename=str(file_path))
    except SyntaxError as exc:
        return [f"SYNTAX: {file_path}:{exc.lineno}: {exc.msg}"]
    violations: list[str] = []
    violations.extend(_check_function_lengths(file_path, parsed_tree))
    violations.extend(_check_line_cramming(file_path, parsed_tree))
    _walk_nesting(file_path, parsed_tree, 0, violations)
    return violations
