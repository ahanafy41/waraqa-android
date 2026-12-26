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
    (
        "OPENAI_OR_STRIPE_KEY",
        re.compile(
            r"\b(?:sk-(?:proj-|live-|test-)?[A-Za-z0-9\-_]{20,}|rk_live_[A-Za-z0-9]{20,})\b"
        ),
    ),
    ("SLACK_TOKEN", re.compile(r"\bxox[baprs]-[0-9A-Za-z\-]{10,}\b")),
    (
        "JWT_TOKEN",
        re.compile(
            r"\beyJ[A-Za-z0-9\-_]{10,}\.[A-Za-z0-9\-_]{10,}\.[A-Za-z0-9\-_]{10,}\b"
        ),
    ),
    ("BEARER_TOKEN", re.compile(r"(?i)['\"]Bearer\s+[A-Za-z0-9\-_.=]{20,}['\"]")),
    (
        "URL_CREDENTIALS",
        re.compile(r"\b[a-zA-Z][a-zA-Z0-9+.-]*://[^/\s:@'\"`]+:[^/\s@'\"`{}$]{6,}@[^\s'\"`]+"),
    ),
)
GENERIC_SECRET_ASSIGN_RE = re.compile(
    r"(?i)\b[A-Za-z0-9_]*(?:secret|token|passwd|password|apikey|api_key"
    r"|credential|private_key|signing_key|master_key|encryption_key)[A-Za-z0-9_]*\b"
    r"\s*[:=]\s*['\"]([^'\"\s]{8,})['\"]"
)
KEY_LIKE_ASSIGN_RE = re.compile(
    r"(?i)\b[A-Za-z0-9_]*(?:key|auth|pass|pwd|cred|sig|hook|bot)[A-Za-z0-9_]*\b"
    r"\s*[:=]\s*['\"]([A-Za-z0-9_\-+=]{12,})['\"]"
)
QUOTED_TOKEN_RE = re.compile(r"['\"]([A-Za-z0-9_\-+=]{20,})['\"]")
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


def _is_high_entropy_secret(candidate: str) -> bool:
    """Detect unknown vendor secrets using character diversity and entropy."""
    if len(candidate) >= HEX_SECRET_MIN_LEN and HEX_ONLY_RE.fullmatch(candidate):
        has_mix = any(ch.isdigit() for ch in candidate) and any(ch.isalpha() for ch in candidate)
        return has_mix and _shannon_entropy(candidate) >= HEX_ENTROPY_THRESHOLD
    if len(candidate) < HIGH_ENTROPY_MIN_LEN:
        return False
    has_upper = any(ch.isupper() for ch in candidate)
    has_lower = any(ch.islower() for ch in candidate)
    has_digit = any(ch.isdigit() for ch in candidate)
    if not (has_upper and has_lower and has_digit):
        return False
    return _shannon_entropy(candidate) >= MIXED_ENTROPY_THRESHOLD


def _detect_generic_secret(line_text: str) -> str | None:
    """Detect unknown-vendor secrets via sensitive names or high entropy."""
    generic_match = GENERIC_SECRET_ASSIGN_RE.search(line_text)
    if generic_match:
        value = generic_match.group(1)
        if not value.startswith(("http://", "https://")):
            return "GENERIC_SECRET"
    key_match = KEY_LIKE_ASSIGN_RE.search(line_text)
    if key_match:
        value = key_match.group(1)
        has_mix = any(ch.isdigit() for ch in value) and any(ch.isalpha() for ch in value)
        if len(value) >= KEY_ASSIGN_MIN_LEN and has_mix and _shannon_entropy(value) >= KEY_ENTROPY_THRESHOLD:
            return "GENERIC_KEY_SECRET"
    for literal_match in QUOTED_TOKEN_RE.finditer(line_text):
        if _is_high_entropy_secret(literal_match.group(1)):
            return "HIGH_ENTROPY_SECRET"
    return None


def _detect_line_secret_label(line_text: str) -> str | None:
    """Return the first matching secret rule label for one source line."""
    for rule_label, pattern in SECRET_PATTERNS:
        if pattern.search(line_text):
            return rule_label
    return _detect_generic_secret(line_text)


def check_secret_lines(file_path: Path, lines: list[str]) -> list[str]:
    """Enforce SEC-1 without echoing secret values (SEC-3)."""
    violations: list[str] = []
    for line_number, line_text in enumerate(lines, start=1):
        matched_label = _detect_line_secret_label(line_text)
        if matched_label:
            violations.append(
                f"SEC-1: {file_path}:{line_number} potential {matched_label} detected"
            )
    return violations
