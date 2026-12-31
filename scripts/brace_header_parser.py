"""Sanitization, header parsing, and parameter counting for brace languages."""

import re

KOTLIN_JAVA_EXTENSIONS = frozenset({".kt", ".kts", ".java", ".scala", ".groovy"})
JS_TS_EXTENSIONS = frozenset({
    ".js", ".jsx", ".mjs", ".cjs", ".ts", ".tsx", ".vue", ".svelte",
})
RUST_STRIP_RE = re.compile(
    r"//[^\n]*|/\*[\s\S]*?\*/|r(#*)\"[\s\S]*?\"\1|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\\n])'"
)
TRIPLE_QUOTE_STRIP_RE = re.compile(
    r"//[^\n]*|/\*[\s\S]*?\*/|\"\"\"[\s\S]*?\"\"\"|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\\n])*'"
)
JS_TS_STRIP_RE = re.compile(
    r"//[^\n]*|/\*[\s\S]*?\*/"
    r"|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\])*`"
    r"|(?:(?<=^)|(?<=\n)|(?<=[(\[{,;:=!?&|^~+\-*%])|(?<=\breturn)|(?<=\bcase)|(?<=\bthrow))"
    r"[ \t]*/(?![/*])(?:\\.|\[(?:\\.|[^\]\\\n])*\]|[^/\\\n])+/[gimsuydv]*"
)
GO_STRIP_RE = re.compile(
    r"//[^\n]*|/\*[\s\S]*?\*/|`[^`]*`|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\\n])*'"
)
PHP_STRIP_RE = re.compile(
    r"//[^\n]*|#(?!\[)[^\n]*|/\*[\s\S]*?\*/|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\])*'"
)
DEFAULT_STRIP_RE = re.compile(
    r"//[^\n]*|/\*[\s\S]*?\*/|\"(?:\\.|[^\"\\])*\"|'(?:\\.|[^'\\\n])*'|`(?:\\.|[^`\\])*`"
)
SCRIPT_TAG_RE = re.compile(
    r"<script\b[^>]*>([\s\S]*?)</script>",
    re.IGNORECASE,
)
CONTROL_START_RE = re.compile(
    r"^(else\s+if|if|else|for|foreach|while|do|switch|try|catch|finally"
    r"|match|when|loop|synchronized|using|defer|guard)\b"
)
EXPR_CONTROL_RE = re.compile(r"(?:^|\breturn\s+|=\s*)(match|when)(?=\s|\(|$)")
CONTAINER_RE = re.compile(
    r"\b(?:class|interface|enum|struct|trait|impl|namespace|object|union|protocol|extension)\b"
    r"(?:\s+(?:[A-Za-z_]\w*\s+for\s+)?([A-Za-z_]\w*))?"
)
EXPLICIT_FUNC_RE = re.compile(
    r"\b(?:function|fun|func|fn|def)\s+"
    r"(?:<[^<>]*>\s*)?"
    r"(?:\([^)]*\)\s*)?"
    r"(?:[A-Za-z_]\w*(?:<[^<>]*>)?\.)?"
    r"([A-Za-z_]\w*)\s*(?:<[^<>]*>)?\s*\("
)
CPP_CTOR_RE = re.compile(r"\b([A-Za-z_]\w*)(?:<[^<>]*>)?::\1\s*\(")
CONT_START_RE = re.compile(r"^(?:(?:throws|where|extends|implements)\b|:|->|=>)")
NON_FUNC_PREFIX_RE = re.compile(r"\b(?:new|return|throw|yield|case|await|typeof|sizeof)\b")
ANNOTATION_RE = re.compile(r"@[A-Za-z_]\w*(?:\([^)]*\))?")
TRAILING_IDENT_RE = re.compile(r"([A-Za-z_]\w*)(?:<[^<>]*>)?\s*$")
ASSIGN_IDENT_RE = re.compile(r"\b([A-Za-z_]\w*)\s*(?::[^=]+)?=")
CONSTRUCTOR_NAMES = frozenset({"constructor", "init", "__construct"})
RECEIVER_TOKEN_RE = re.compile(r"^(?:(?:&\s*)?(?:mut\s+)?self|this)\b")


def _preserve_newlines(match: re.Match[str]) -> str:
    """Keep exact line numbers when stripping comments and string literals."""
    newline_count = match.group(0).count("\n")
    return "\n" * newline_count if newline_count else " "


def strip_comments_and_strings(source_text: str, suffix: str) -> str:
    """Replace comments, strings, and regex literals while preserving line numbers."""
    if suffix == ".rs":
        return RUST_STRIP_RE.sub(_preserve_newlines, source_text)
    if suffix in KOTLIN_JAVA_EXTENSIONS:
        return TRIPLE_QUOTE_STRIP_RE.sub(_preserve_newlines, source_text)
    if suffix in JS_TS_EXTENSIONS:
        return JS_TS_STRIP_RE.sub(_preserve_newlines, source_text)
    if suffix == ".go":
        return GO_STRIP_RE.sub(_preserve_newlines, source_text)
    if suffix == ".php":
        return PHP_STRIP_RE.sub(_preserve_newlines, source_text)
    return DEFAULT_STRIP_RE.sub(_preserve_newlines, source_text)


def is_cpp_out_of_line_ctor(header: str) -> bool:
    """Return True when header matches a C++ out-of-line ClassName::ClassName() ctor."""
    return bool(CPP_CTOR_RE.search(header))


def extract_sfc_scripts(source_text: str) -> str:
    """Extract <script> blocks from .vue/.svelte files while keeping line numbers."""
    out_lines = [""] * len(source_text.splitlines())
    for match in SCRIPT_TAG_RE.finditer(source_text):
        start_line = source_text.count("\n", 0, match.start(1))
        for offset, line in enumerate(match.group(1).splitlines()):
            target_idx = start_line + offset
            if target_idx < len(out_lines):
                out_lines[target_idx] = line
    return "\n".join(out_lines)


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


def _extract_balanced_parens(text: str, open_idx: int) -> str:
    """Return substring inside the balanced parentheses starting at open_idx."""
    if open_idx < 0 or open_idx >= len(text) or text[open_idx] != "(":
        return ""
    depth = 0
    for idx in range(open_idx, len(text)):
        if text[idx] == "(":
            depth += 1
        elif text[idx] == ")":
            depth -= 1
            if depth == 0:
                return text[open_idx + 1 : idx]
    return ""


def _extract_arrow_params(header: str) -> str:
    """Extract the parameter list for a JS/TS arrow function."""
    assign_idx = header.find("=")
    if assign_idx != -1 and header[assign_idx : assign_idx + 2] != "=>":
        open_idx = header.find("(", assign_idx + 1)
        if open_idx != -1:
            return _extract_balanced_parens(header, open_idx)
    arrow_idx = header.rfind("=>")
    prefix = header[:arrow_idx].rstrip()
    close_idx = prefix.rfind(")")
    if close_idx == -1:
        return ""
    depth = 0
    for idx in range(close_idx, -1, -1):
        if prefix[idx] == ")":
            depth += 1
        elif prefix[idx] == "(":
            depth -= 1
            if depth == 0:
                return prefix[idx + 1 : close_idx]
    return ""


def _is_arrow_angle(ch: str, prev_ch: str) -> bool:
    """Return True when '>' closes an arrow operator ('->' or '=>')."""
    return ch == ">" and prev_ch in ("-", "=")


def _split_top_level_params(params_text: str) -> list[str]:
    """Split a parameter list on top-level commas, ignoring nested brackets."""
    parts: list[str] = []
    current: list[str] = []
    depth = 0
    prev_ch = ""
    for ch in params_text:
        if ch == "," and depth == 0:
            parts.append("".join(current).strip())
            current.clear()
        else:
            if ch in "([{<":
                depth += 1
            elif ch in ")]}>" and not _is_arrow_angle(ch, prev_ch):
                depth = max(0, depth - 1)
            current.append(ch)
        prev_ch = ch
    parts.append("".join(current).strip())
    return [item for item in parts if item]


def count_brace_params(params_text: str) -> int:
    """Count effective parameters excluding self/this receivers and C void."""
    stripped = params_text.strip()
    if not stripped or stripped == "void":
        return 0
    raw_params = _split_top_level_params(stripped)
    effective = [
        param for param in raw_params if not RECEIVER_TOKEN_RE.match(param.strip())
    ]
    return len(effective)


def _classify_function_header(header: str) -> tuple[str, str, str]:
    """Match an explicit or implicit function declaration header."""
    explicit = EXPLICIT_FUNC_RE.search(header)
    if explicit:
        open_idx = explicit.end() - 1
        return ("function", explicit.group(1), _extract_balanced_parens(header, open_idx))
    open_idx = header.find("(")
    before_paren = header[:open_idx].strip()
    if "=" in before_paren or NON_FUNC_PREFIX_RE.search(before_paren):
        return ("other", "", "")
    ident = TRAILING_IDENT_RE.search(before_paren)
    if not ident:
        return ("other", "", "")
    return ("function", ident.group(1), _extract_balanced_parens(header, open_idx))


def _classify_container_or_expr(header: str) -> tuple[str, str, str] | None:
    """Match container blocks or Rust/Kotlin expression match/when headers."""
    container_match = CONTAINER_RE.search(header)
    if container_match:
        return ("container", container_match.group(1) or "", "")
    expr_control = EXPR_CONTROL_RE.search(header)
    if expr_control and not EXPLICIT_FUNC_RE.search(header):
        return ("control", expr_control.group(1), "")
    return None


def _classify_arrow_header(header: str) -> tuple[str, str, str]:
    """Build function classification tuple for an arrow function header."""
    assigned = ASSIGN_IDENT_RE.search(header)
    name = assigned.group(1) if assigned else "<arrow>"
    return ("function", name, _extract_arrow_params(header))


def classify_header(header: str, paren_depth: int) -> tuple[str, str, str]:
    """Classify a block header into (kind, name, params_text)."""
    control_match = CONTROL_START_RE.match(header)
    if control_match:
        return ("control", control_match.group(1), "")
    if header.endswith("=>"):
        return _classify_arrow_header(header)
    block_hit = _classify_container_or_expr(header)
    if block_hit is not None:
        return block_hit
    if paren_depth != 0 or "(" not in header or ")" not in header:
        return ("other", "", "")
    return _classify_function_header(header)
