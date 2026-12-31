"""Security and path-validation checks enforcing SEC-1, SEC-3, and SEC-4."""

from collections import Counter
import math
from pathlib import Path
import re

HEX_SECRET_MIN_LEN = 32
HIGH_ENTROPY_MIN_LEN = 20
KEY_ASSIGN_MIN_LEN = 12
HEX_ENTROPY_THRESHOLD = 3.5
KEY_ENTROPY_THRESHOLD = 3.5
MIXED_ENTROPY_THRESHOLD = 4.0

SAFE_PLACEHOLDERS = frozenset({
    "redacted", "[redacted]", "placeholder", "example", "changeme",
    "none", "null", "true", "false", "******", "xxxxxxxx",
})

SECRET_PATTERNS = (
    ("AWS_KEY", re.compile(r"\bAKIA[0-9A-Z]{16}\b")),
    (
        "PRIVATE_KEY",
        re.compile(r"-----BEGIN (?:RSA |EC |DSA |OPENSSH |PGP )?PRIVATE KEY-----"),
    ),
    (
        "GITHUB_TOKEN",
        re.compile(
            r"\b(?:ghp_[A-Za-z0-9]{36}|gho_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{22,82})\b"
        ),
    ),
    ("GOOGLE_API_KEY", re.compile(r"\bAIza[0-9A-Za-z\-_]{35}\b")),
    ("ANTHROPIC_API_KEY", re.compile(r"\bsk-ant-[A-Za-z0-9\-_]{20,}\b")),
    (
        "OPENAI_OR_STRIPE_KEY",
        re.compile(
            r"\b(?:sk-(?:proj-|live-|test-)?[A-Za-z0-9\-_]{20,}|rk_live_[A-Za-z0-9]{20,})\b"
        ),
    ),
    ("GROQ_API_KEY", re.compile(r"\bgsk_[A-Za-z0-9]{20,}\b")),
    ("HUGGINGFACE_TOKEN", re.compile(r"\bhf_[A-Za-z0-9]{20,}\b")),
    ("TELEGRAM_BOT_TOKEN", re.compile(r"\b\d{8,10}:AA[A-Za-z0-9_-]{33}\b")),
    ("SLACK_TOKEN", re.compile(r"\bxox[baprs]-[0-9A-Za-z\-]{10,}\b")),
    (
        "JWT_TOKEN",
        re.compile(
            r"\beyJ[A-Za-z0-9\-_]{10,}\.[A-Za-z0-9\-_]{10,}\.[A-Za-z0-9\-_]{10,}\b"
        ),
    ),
    ("BEARER_TOKEN", re.compile(r"(?i)['\"`]Bearer\s+[A-Za-z0-9\-_.=]{20,}['\"`]")),
    (
        "URL_CREDENTIALS",
        re.compile(
            r"\b[a-zA-Z][a-zA-Z0-9+.-]*://[^/\s:@'\"`]+:[^/\s@'\"`{}$]{6,}@[^\s'\"`]+"
        ),
    ),
)
GENERIC_SECRET_ASSIGN_RE = re.compile(
    r"(?i)\b[A-Za-z0-9_]*(?:secret|token|passwd|password|apikey|api_key"
    r"|credential|private_key|signing_key|master_key|encryption_key)[A-Za-z0-9_]*\b"
    r"['\"]?\s*[:=]\s*['\"`]([^'\"`\s]{8,})['\"`]"
)
EXPLICIT_PASSWORD_ASSIGN_RE = re.compile(
    r"(?i)\b[A-Za-z0-9_]*(?:passwd|password)[A-Za-z0-9_]*\b"
    r"['\"]?\s*[:=]\s*['\"`]([^'\"`\s]{6,})['\"`]"
)
KEY_LIKE_ASSIGN_RE = re.compile(
    r"(?i)\b[A-Za-z0-9_]*(?:key|auth|pass|pwd|cred|sig|hook|bot)[A-Za-z0-9_]*\b"
    r"['\"]?\s*[:=]\s*['\"`]([A-Za-z0-9_\-+=]{12,})['\"`]"
)
ENV_SECRET_ASSIGN_RE = re.compile(
    r"(?i)^\s*(?:export\s+)?[A-Za-z0-9_]*(?:secret|token|passwd|password|apikey|api_key"
    r"|credential|private_key|signing_key)[A-Za-z0-9_]*\s*[:=]\s*([^\s'\"`#]{6,})"
)
QUOTED_TOKEN_RE = re.compile(r"['\"`]([A-Za-z0-9_\-+=]{20,})['\"`]")
HEX_ONLY_RE = re.compile(r"^[0-9a-fA-F]+$")


def validate_target_path(raw_path: str) -> Path:
    """Block null bytes and traversal segments before resolving the target."""
    if not raw_path or "\x00" in raw_path:
        raise ValueError("SEC-4: Target path is empty or contains null bytes.")
    if ".." in Path(raw_path).parts:
        raise ValueError("SEC-4: Path traversal segment '..' is forbidden.")
    resolved_target = Path(raw_path).resolve()
    if not resolved_target.exists():
        raise ValueError(f"SEC-4: Target path does not exist: {raw_path}")
    return resolved_target


def _shannon_entropy(text: str) -> float:
    """Compute Shannon entropy in bits per character."""
    if not text:
        return 0.0
    length = len(text)
    counts = Counter(text)
    return -sum((freq / length) * math.log2(freq / length) for freq in counts.values())


def _is_safe_literal(value: str) -> bool:
    """Return True for URLs, template interpolations, or safe placeholders."""
    lowered = value.lower()
    if lowered in SAFE_PLACEHOLDERS:
        return True
    if value.startswith(("http://", "https://", "${", "$")):
        return True
    return "${" in value or "{{" in value


def _is_high_entropy_secret(candidate: str) -> bool:
    """Detect unknown vendor secrets using character diversity and entropy."""
    if len(candidate) >= HEX_SECRET_MIN_LEN and HEX_ONLY_RE.fullmatch(candidate):
        has_mix = any(ch.isdigit() for ch in candidate) and any(
            ch.isalpha() for ch in candidate
        )
        return has_mix and _shannon_entropy(candidate) >= HEX_ENTROPY_THRESHOLD
    if len(candidate) < HIGH_ENTROPY_MIN_LEN:
        return False
    has_upper = any(ch.isupper() for ch in candidate)
    has_lower = any(ch.islower() for ch in candidate)
    has_digit = any(ch.isdigit() for ch in candidate)
    if not (has_upper and has_lower and has_digit):
        return False
    return _shannon_entropy(candidate) >= MIXED_ENTROPY_THRESHOLD


def _is_key_like_secret(value: str) -> bool:
    """Return True when a key-like assignment looks like a real secret."""
    if len(value) < KEY_ASSIGN_MIN_LEN:
        return False
    has_mix = any(ch.isdigit() for ch in value) and any(ch.isalpha() for ch in value)
    return has_mix and _shannon_entropy(value) >= KEY_ENTROPY_THRESHOLD


NAMED_SECRET_RULES = (
    ("GENERIC_SECRET", GENERIC_SECRET_ASSIGN_RE),
    ("HARDCODED_PASSWORD", EXPLICIT_PASSWORD_ASSIGN_RE),
)


def _match_named_secret(line_text: str, is_config: bool) -> str | None:
    """Check named secret, password, key-like, and config-file assignments."""
    for label, pattern in NAMED_SECRET_RULES:
        hit = pattern.search(line_text)
        if hit and not _is_safe_literal(hit.group(1)):
            return label
    key_match = KEY_LIKE_ASSIGN_RE.search(line_text)
    if key_match and _is_key_like_secret(key_match.group(1)):
        return "GENERIC_KEY_SECRET"
    if not is_config:
        return None
    env_match = ENV_SECRET_ASSIGN_RE.search(line_text)
    if env_match and not _is_safe_literal(env_match.group(1)):
        return "CONFIG_SECRET"
    return None


def _detect_generic_secret(line_text: str, is_config: bool = False) -> str | None:
    """Detect unknown-vendor secrets via sensitive names, passwords, or entropy."""
    named_hit = _match_named_secret(line_text, is_config)
    if named_hit is not None:
        return named_hit
    for literal_match in QUOTED_TOKEN_RE.finditer(line_text):
        if _is_high_entropy_secret(literal_match.group(1)):
            return "HIGH_ENTROPY_SECRET"
    return None


def _detect_line_secret_label(line_text: str, is_config: bool = False) -> str | None:
    """Return the first matching secret rule label for one source line."""
    for rule_label, pattern in SECRET_PATTERNS:
        if pattern.search(line_text):
            return rule_label
    return _detect_generic_secret(line_text, is_config=is_config)


def check_secret_lines(
    file_path: Path,
    lines: list[str],
    is_config: bool = False,
) -> list[str]:
    """Enforce SEC-1 without echoing secret values (SEC-3)."""
    violations: list[str] = []
    for line_number, line_text in enumerate(lines, start=1):
        matched_label = _detect_line_secret_label(line_text, is_config=is_config)
        if matched_label:
            violations.append(
                f"SEC-1: {file_path}:{line_number} potential {matched_label} detected"
            )
    return violations
