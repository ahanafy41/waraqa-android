"""Unit tests for optional Alibaba MNN FP16 path resolver."""

from __future__ import annotations

from pathlib import Path
import tempfile
import unittest

from bridge import mnn_resolver


class MnnResolverTests(unittest.TestCase):
    def test_leaves_onnx_paths_when_provider_is_cpu_mlas(self) -> None:
        base = {"reader": "/m/v1.onnx", "lines": "/m/lines.onnx"}
        result = mnn_resolver.apply_mnn_paths(dict(base), {"executionProvider": "CPU_MLAS"}, Path("/m"))
        self.assertEqual(result, base)

    def test_swaps_to_mnn_when_installed_and_requested(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            models_dir = Path(tmp)
            mnn_dir = models_dir / "mnn"
            mnn_dir.mkdir(parents=True)
            for name in ("v1_fp16.mnn", "v1_fp16.meta.json", "lines_fp16.mnn"):
                (mnn_dir / name).write_bytes(b"ok")
            resolved = {"reader": str(models_dir / "v1.onnx"), "lines": str(models_dir / "lines.onnx")}
            out = mnn_resolver.apply_mnn_paths(resolved, {"executionProvider": "MNN_CPU_FP16"}, models_dir)
            self.assertTrue(str(out["reader"]).endswith("v1_fp16.mnn"))
            self.assertTrue(str(out["lines"]).endswith("lines_fp16.mnn"))

    def test_falls_back_to_onnx_when_mnn_missing(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            models_dir = Path(tmp)
            resolved = {"reader": str(models_dir / "v1.onnx"), "lines": str(models_dir / "lines.onnx")}
            out = mnn_resolver.apply_mnn_paths(dict(resolved), {"executionProvider": "MNN_OPENCL_GPU"}, models_dir)
            self.assertEqual(out, resolved)
