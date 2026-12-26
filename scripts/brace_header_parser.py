"""Sanitization and header classification helpers for brace-delimited languages."""

import re

BRACE_EXTENSIONS = frozenset({
    ".java", ".kt", ".js", ".ts", ".jsx", ".tsx",
    ".go", ".rs", ".c", ".cpp", ".h", ".hpp", ".cs", ".php",
})
DEFAULT_STRIP_RE = re.compile(
    r"//[^\n]*|/\*[\s\S]*?\*/|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\])*`"
)
RUST_STRIP_RE = re.compile(
    r"//[^\n]*|/\*[\s\S]*?\*/|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\\n])'"
)
CONTROL_START_RE = re.compile(
    r"^(?:else\s+if|if|else|for|foreach|while|do|switch|try|catch|finally"
    r"|match|when|loop|synchronized|using)\b"
)
CONTAINER_RE = re.compile(
    r"\b(?:class|interface|enum|struct|trait|impl|namespace|object|union)\b"
)
EXPLICIT_FUNC_RE = re.compile(
    r"\b(?:function|fun|func|fn)\s+(?:\([^)]*\)\s*)?([A-Za-z_]\w*)\s*[<(]"
)
CONT_START_RE = re.compile(r"^(?:(?:throws|where|extends|implements)\b|:|->|=>)")
NON_FUNC_PREFIX_RE = re.compile(r"\b(?:new|return|throw|yield|case)\b")
ANNOTATION_RE = re.compile(r"@[A-Za-z_]\w*(?:\([^)]*\))?")
TRAILING_IDENT_RE = re.compile(r"([A-Za-z_]\w*)(?:<[^<>]*>)?\s*$")
ASSIGN_IDENT_RE = re.compile(r"\b([A-Za-z_]\w*)\s*=")


def _preserve_newlines(match: re.Match[str]) -> str:
    """Keep exact line numbers when stripping comments and string literals."""
    newline_count = match.group(0).count("\n")
    return "\n" * newline_count if newline_count else " "


def strip_comments_and_strings(source_text: str, suffix: str) -> str:
    """Replace comments and string literals while preserving line numbers."""
    pattern = RUST_STRIP_RE if suffix == ".rs" else DEFAULT_STRIP_RE
    return pattern.sub(_preserve_newlines, source_text)


def extract_header(segments: list[tuple[int, str]]) -> tuple[int, str]:
    """Assemble the complete declaration header leading up to an opening brace."""
    if not segments:
        return (0, "")
    idx = len(segments) - 1
    start_line, combined = segments[idx]
    balance = combined.count(")") - combined.count("(")
    while idx > 0 and (balance > 0 or CONT_START_RE.match(combined)):
        idx -= 1
        prev_line, prev_text = segments[idx]
        start_line = prev_line
        combined = f"{prev_text} {combined}"
        balance += prev_text.count(")") - prev_text.count("(")
    cleaned = ANNOTATION_RE.sub("", combined).strip()
    return (start_line, cleaned)


def classify_header(header: str, paren_depth: int) -> tuple[str, str]:
    """Classify a block header as control, container, function, or other."""
    if CONTROL_START_RE.match(header):
        return ("control", "")
    if header.endswith("=>"):
        assigned = ASSIGN_IDENT_RE.search(header)
        return ("function", assigned.group(1) if assigned else "<arrow>")
    if CONTAINER_RE.search(header):
        return ("container", "")
    if paren_depth != 0 or "(" not in header or ")" not in header:
        return ("other", "")
    explicit = EXPLICIT_FUNC_RE.search(header)
    if explicit:
        return ("function", explicit.group(1))
    before_paren = header[: header.find("(")].strip()
    if "=" in before_paren or NON_FUNC_PREFIX_RE.search(before_paren):
        return ("other", "")
    ident = TRAILING_IDENT_RE.search(before_paren)
    return ("function", ident.group(1)) if ident else ("other", "")
