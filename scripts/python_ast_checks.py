"""Python AST static checks enforcing CODE-1 through CODE-5."""

import ast
from pathlib import Path

from rules_config import (
    AuditResult,
    MAX_COMPLEXITY,
    MAX_FUNCTION_LINES,
    MAX_FUNCTION_PARAMS,
    MAX_NESTING_DEPTH,
    WARN_COMPLEXITY,
    WARN_FUNCTION_LINES,
)

STMT_LIST_ATTRS = ("body", "orelse", "finalbody")
SCOPE_RESET_NODES = (ast.FunctionDef, ast.AsyncFunctionDef, ast.ClassDef)
IGNORED_RECEIVERS = frozenset({"self", "cls"})
EXEMPT_CONSTRUCTORS = frozenset({"__init__", "__new__"})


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
COMPLEXITY_NODES = _build_node_tuple((
    "If", "For", "AsyncFor", "While", "ExceptHandler", "IfExp",
))
MATCH_CASE_TYPE = getattr(ast, "match_case", None)
MATCH_AS_TYPE = getattr(ast, "MatchAs", None)


def _is_wildcard_case(node: ast.AST) -> bool:
    """Return True for a bare wildcard 'case _:' without a guard."""
    if MATCH_CASE_TYPE is None or not isinstance(node, MATCH_CASE_TYPE):
        return False
    if node.guard is not None:
        return False
    return (
        MATCH_AS_TYPE is not None
        and isinstance(node.pattern, MATCH_AS_TYPE)
        and node.pattern.name is None
    )


def _calc_function_complexity(func_node: ast.AST) -> int:
    """Compute McCabe cyclomatic complexity for a single Python function."""
    complexity = 1
    stack = list(ast.iter_child_nodes(func_node))
    while stack:
        current = stack.pop()
        if isinstance(current, SCOPE_RESET_NODES):
            continue
        if isinstance(current, COMPLEXITY_NODES):
            complexity += 1
        elif isinstance(current, ast.BoolOp):
            complexity += max(0, len(current.values) - 1)
        elif isinstance(current, ast.comprehension):
            complexity += len(current.ifs)
        elif MATCH_CASE_TYPE is not None and isinstance(current, MATCH_CASE_TYPE):
            if not _is_wildcard_case(current):
                complexity += 1
        stack.extend(ast.iter_child_nodes(current))
    return complexity


def _count_effective_params(func_node: ast.FunctionDef | ast.AsyncFunctionDef) -> int:
    """Count explicit function parameters excluding leading self/cls receivers."""
    positional = list(func_node.args.posonlyargs) + list(func_node.args.args)
    if positional and positional[0].arg in IGNORED_RECEIVERS:
        positional = positional[1:]
    return len(positional) + len(func_node.args.kwonlyargs)


def _check_function_metrics(file_path: Path, tree: ast.AST, result: AuditResult) -> None:
    """Enforce CODE-1 length, CODE-4 parameter count, and CODE-5 complexity."""
    for node in ast.walk(tree):
        if not isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)):
            continue
        end_line = getattr(node, "end_lineno", node.lineno)
        func_length = end_line - node.lineno + 1
        if func_length > MAX_FUNCTION_LINES:
            result.errors.append(
                f"CODE-1: {file_path}:{node.lineno} function '{node.name}' "
                f"has {func_length} lines (max {MAX_FUNCTION_LINES})"
            )
        elif func_length > WARN_FUNCTION_LINES:
            result.warnings.append(
                f"CODE-1: {file_path}:{node.lineno} function '{node.name}' "
                f"has {func_length} lines (review threshold {WARN_FUNCTION_LINES})"
            )
        if node.name not in EXEMPT_CONSTRUCTORS:
            param_count = _count_effective_params(node)
            if param_count > MAX_FUNCTION_PARAMS:
                result.errors.append(
                    f"CODE-4: {file_path}:{node.lineno} function '{node.name}' "
                    f"has {param_count} parameters (max {MAX_FUNCTION_PARAMS})"
                )
        complexity = _calc_function_complexity(node)
        if complexity > MAX_COMPLEXITY:
            result.errors.append(
                f"CODE-5: {file_path}:{node.lineno} function '{node.name}' "
                f"has cyclomatic complexity {complexity} (max {MAX_COMPLEXITY})"
            )
        elif complexity >= WARN_COMPLEXITY:
            result.warnings.append(
                f"CODE-5: {file_path}:{node.lineno} function '{node.name}' "
                f"has cyclomatic complexity {complexity} (review threshold {WARN_COMPLEXITY})"
            )


def _check_inline_match_case(file_path: Path, node: ast.AST) -> list[str]:
    """Detect inline suites on Python match/case arms (CODE-2)."""
    body = getattr(node, "body", None)
    anchor = node.guard if node.guard is not None else node.pattern
    anchor_line = getattr(anchor, "end_lineno", getattr(anchor, "lineno", None))
    if body and anchor_line is not None and body[0].lineno == anchor_line:
        return [f"CODE-2: {file_path}:{anchor_line} multiple statements on one line"]
    return []


def _check_inline_header(file_path: Path, node: ast.AST) -> list[str]:
    """Detect inline compound suites such as 'if cond: return 1' (CODE-2)."""
    if MATCH_CASE_TYPE is not None and isinstance(node, MATCH_CASE_TYPE):
        return _check_inline_match_case(file_path, node)
    if not isinstance(node, COMPOUND_NODES):
        return []
    body = getattr(node, "body", None)
    node_line = getattr(node, "lineno", None)
    if not body or node_line is None or body[0].lineno != node_line:
        return []
    return [f"CODE-2: {file_path}:{node_line} multiple statements on one line"]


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


def check_python_ast(file_path: Path, source_text: str) -> AuditResult:
    """Run Python AST checks for CODE-1 through CODE-5."""
    result = AuditResult()
    try:
        parsed_tree = ast.parse(source_text, filename=str(file_path))
    except SyntaxError as exc:
        result.errors.append(f"SYNTAX: {file_path}:{exc.lineno}: {exc.msg}")
        return result
    _check_function_metrics(file_path, parsed_tree, result)
    result.errors.extend(_check_line_cramming(file_path, parsed_tree))
    _walk_nesting(file_path, parsed_tree, 0, result.errors)
    return result
