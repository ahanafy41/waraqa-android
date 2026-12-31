"""Shared thresholds, language extensions, and audit models for check_rules."""

from dataclasses import dataclass, field
from pathlib import Path

WARN_FILE_LINES = 300
MAX_FILE_LINES = 450

WARN_FUNCTION_LINES = 50
MAX_FUNCTION_LINES = 75

MAX_NESTING_DEPTH = 3
MAX_FUNCTION_PARAMS = 5

WARN_COMPLEXITY = 10
MAX_COMPLEXITY = 12

EXIT_OK = 0
EXIT_FAIL = 1

PYTHON_EXTENSIONS = frozenset({".py", ".pyi"})
LUA_EXTENSIONS = frozenset({".lua"})
SFC_EXTENSIONS = frozenset({".vue", ".svelte"})
SHELL_EXTENSIONS = frozenset({".sh", ".bash", ".zsh"})
CPP_EXTENSIONS = frozenset({".c", ".cpp", ".cc", ".cxx", ".h", ".hpp"})
BRACE_EXTENSIONS = frozenset({
    ".kt", ".kts", ".java", ".rs", ".ts", ".tsx", ".js", ".jsx", ".mjs", ".cjs",
    ".go", ".dart", ".swift", ".c", ".cpp", ".cc", ".cxx", ".h", ".hpp",
    ".cs", ".php", ".groovy", ".scala", ".zig",
})
CONFIG_SECRET_EXTENSIONS = frozenset({
    ".json", ".yaml", ".yml", ".toml", ".ini", ".cfg",
})

CODE_EXTENSIONS = (
    PYTHON_EXTENSIONS
    | LUA_EXTENSIONS
    | SFC_EXTENSIONS
    | SHELL_EXTENSIONS
    | BRACE_EXTENSIONS
)

IGNORED_DIRS = frozenset({
    ".git", ".gradle", ".idea", ".vscode", ".next", ".nuxt", ".svelte-kit",
    ".cache", ".pytest_cache", ".mypy_cache", ".ruff_cache", ".turbo",
    ".vercel", ".dart_tool", ".pub-cache", ".cargo", ".cxx", ".android-build",
    ".venv", "venv", "env", "node_modules", "__pycache__", "dist", "build",
    "target", "out", "bin", "obj", "vendor", "Pods", "DerivedData", "coverage",
})

IGNORED_FILES = frozenset({
    "package-lock.json", "yarn.lock", "poetry.lock", "Cargo.lock",
    "composer.lock", "pnpm-lock.yaml", ".env.example", ".env.sample",
    ".env.template",
})


def is_secret_config_file(file_path: Path) -> bool:
    """Return True when file_path is a config/env file audited for SEC-1 secrets."""
    name = file_path.name
    if name in IGNORED_FILES:
        return False
    if name == ".env" or name.startswith(".env."):
        return True
    return file_path.suffix in CONFIG_SECRET_EXTENSIONS


def is_auditable_file(file_path: Path) -> bool:
    """Return True for code files or secret-audited config files."""
    if file_path.name in IGNORED_FILES:
        return False
    return file_path.suffix in CODE_EXTENSIONS or is_secret_config_file(file_path)


@dataclass
class AuditResult:
    """Structured findings separated into blocking errors and review warnings."""

    errors: list[str] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)

    def extend(self, other: "AuditResult") -> None:
        """Merge another AuditResult into this instance."""
        self.errors.extend(other.errors)
        self.warnings.extend(other.warnings)

    @property
    def has_errors(self) -> bool:
        """Return True if at least one blocking violation exists."""
        return bool(self.errors)

    @property
    def has_warnings(self) -> bool:
        """Return True if at least one advisory warning exists."""
        return bool(self.warnings)
