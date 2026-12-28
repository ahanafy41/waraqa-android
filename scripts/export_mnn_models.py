"""Download pinned Waraqa ONNX models and export MNN FP16 + metadata sidecar."""

from __future__ import annotations

import json
from pathlib import Path
import subprocess
import sys
import urllib.request
import onnxruntime as ort

ROOT = Path(__file__).resolve().parent.parent
MANIFEST = ROOT / "app/src/main/assets/model_manifest.json"


def _fetch(url: str, target: Path) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    if target.is_file() and target.stat().st_size > 0:
        return
    print(f"Downloading {target.name}...")
    urllib.request.urlretrieve(url, target)


def _convert_fp16(src: Path, dst: Path) -> None:
    cmd = ["mnnconvert", "-f", "ONNX", "--modelFile", str(src), "--MNNModel", str(dst), "--fp16", "1", "--bizCode", "waraqa"]
    subprocess.run(cmd, check=True)


def main(out_dir_arg: str) -> None:
    out_dir = Path(out_dir_arg)
    out_dir.mkdir(parents=True, exist_ok=True)
    data = json.loads(MANIFEST.read_text(encoding="utf-8"))
    commit = data["hf_commit"]
    tmpl = data["base_url_template"]
    by_id = {item["id"]: item for item in data["models"]}
    tmp = out_dir / "_onnx_tmp"
    for model_id, mnn_name in (("lines", "lines_fp16.mnn"), ("v1", "v1_fp16.mnn")):
        desc = by_id[model_id]
        onnx_file = tmp / desc["localFileName"]
        _fetch(tmpl.format(commit=commit, path=desc["hfRelativePath"]), onnx_file)
        _convert_fp16(onnx_file, out_dir / mnn_name)
        if model_id == "v1":
            sess = ort.InferenceSession(str(onnx_file), providers=["CPUExecutionProvider"])
            meta = dict(sess.get_modelmeta().custom_metadata_map)
            (out_dir / "v1_fp16.meta.json").write_text(json.dumps(meta, ensure_ascii=False), encoding="utf-8")
    for leftover in tmp.glob("*"):
        leftover.unlink()
    tmp.rmdir()


if __name__ == "__main__":
    main(sys.argv[1])
