"""Optional Alibaba MNN FP16 model resolver with safe fallback to ONNX."""

from __future__ import annotations

from collections.abc import Mapping
from pathlib import Path

MNN_SUBDIR = "mnn"
MNN_READER_FILE = "v1_fp16.mnn"
MNN_READER_META = "v1_fp16.meta.json"
MNN_LINES_FILE = "lines_fp16.mnn"


def apply_mnn_paths(
    resolved: dict[str, str | None],
    config: Mapping[str, object],
    models_dir: Path,
) -> dict[str, str | None]:
    """Swap reader/lines to MNN FP16 when requested and installed locally."""
    provider = str(config.get("executionProvider") or "")
    if not provider.startswith("MNN_") or config.get("customModelPath"):
        return resolved
    mnn_dir = models_dir / MNN_SUBDIR
    reader_mnn = mnn_dir / MNN_READER_FILE
    meta_json = mnn_dir / MNN_READER_META
    lines_mnn = mnn_dir / MNN_LINES_FILE
    if reader_mnn.is_file() and meta_json.is_file():
        resolved["reader"] = str(reader_mnn)
    if lines_mnn.is_file() and resolved.get("lines") is not None:
        resolved["lines"] = str(lines_mnn)
    return resolved
