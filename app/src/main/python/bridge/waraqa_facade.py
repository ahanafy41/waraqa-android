"""JNI/Chaquopy facade exposing analyze_page_file, read_single_image, and export_book."""

from __future__ import annotations

from collections.abc import Callable, Mapping
import json
from pathlib import Path
from types import SimpleNamespace
from typing import Any
import warnings
from PIL import Image, UnidentifiedImageError
from bridge import book_exporter, page_codec, shim_loader

MAX_IMAGE_PIXELS, VALID_RECOGNIZERS = 40_000_000, frozenset({"v1.onnx", "v1-int8.onnx"})
ERR_MODEL_MISSING, ERR_CORRUPT_IMAGE, ERR_OOM, ERR_INVALID_CONFIG, ERR_ENGINE_ERROR = "MODEL_MISSING", "CORRUPT_IMAGE", "OOM", "INVALID_CONFIG", "ENGINE_ERROR"
_MODEL_CACHE, _READER_CACHE = {}, {}
_NOOP_MODEL = SimpleNamespace(detect=lambda *_a: [], pairs=lambda *_a: [])

class _FacadeError(Exception):
    def __init__(self, error_code: str, message: str) -> None:
        super().__init__(message)
        self.error_code, self.message = error_code, message
def clear_model_cache() -> None:
    _MODEL_CACHE.clear()
    _READER_CACHE.clear()
def _validate_path(raw_value: Any, label: str) -> str:
    if not isinstance(raw_value, str) or not raw_value or "\x00" in raw_value or ".." in Path(raw_value).parts:
        raise _FacadeError(ERR_INVALID_CONFIG, f"Invalid or unsafe {label} path.")
    return raw_value
def _parse_config(config_json: str) -> dict[str, Any]:
    try:
        parsed = json.loads(config_json)
    except (TypeError, json.JSONDecodeError) as exc:
        raise _FacadeError(ERR_INVALID_CONFIG, f"Malformed config_json: {exc}") from exc
    if not isinstance(parsed, dict):
        raise _FacadeError(ERR_INVALID_CONFIG, "config_json must be a JSON object.")
    _validate_path(parsed.get("modelsDir"), "modelsDir")
    if parsed.get("recognizerFile", "v1.onnx") not in VALID_RECOGNIZERS:
        raise _FacadeError(ERR_INVALID_CONFIG, f"Unsupported recognizerFile: {parsed.get('recognizerFile')!r}")
    for opt_key in ("customModelPath", "customLayoutPath", "arabicFontPath"):
        if parsed.get(opt_key):
            _validate_path(parsed[opt_key], opt_key)
    return parsed
def _open_checked_image(safe_path: str) -> Image.Image:
    with Image.open(safe_path) as opened:
        width, height = opened.size
        if width <= 0 or height <= 0 or width * height > MAX_IMAGE_PIXELS:
            raise _FacadeError(ERR_CORRUPT_IMAGE, f"Image size {width}x{height} exceeds pixel limit.")
        opened.load()
        return opened.copy()
def _load_safe_image(image_path: str) -> Image.Image:
    safe_path = _validate_path(image_path, "image_path")
    Image.MAX_IMAGE_PIXELS = MAX_IMAGE_PIXELS
    try:
        with warnings.catch_warnings():
            warnings.simplefilter("error", Image.DecompressionBombWarning)
            return _open_checked_image(safe_path)
    except _FacadeError:
        raise
    except (Image.DecompressionBombError, Image.DecompressionBombWarning, UnidentifiedImageError, OSError, ValueError) as exc:
        raise _FacadeError(ERR_CORRUPT_IMAGE, f"Cannot decode image: {exc}") from exc
def _assert_models_ready(config: Mapping[str, Any], *, full_page: bool) -> dict[str, str | None]:
    models_dir = Path(config["modelsDir"])
    reader = str(config.get("customModelPath") or (models_dir / config.get("recognizerFile", "v1.onnx")))
    lines, couplets, layout = str(models_dir / "lines.onnx"), str(models_dir / "couplets.onnx"), str(config.get("customLayoutPath") or (models_dir / "layout.onnx"))
    use_layout, use_couplets = bool(config.get("useLayout", True)), bool(config.get("useCouplets", True))
    required = [reader] + ([lines] if full_page else []) + ([layout] if full_page and use_layout else []) + ([couplets] if full_page and use_couplets else [])
    missing = [path for path in required if not Path(path).is_file()]
    if missing:
        raise _FacadeError(ERR_MODEL_MISSING, f"Missing ONNX model file(s): {', '.join(missing)}")
    if not shim_loader.is_initialized():
        raise _FacadeError(ERR_ENGINE_ERROR, "shim_loader.init() must be called before inference.")
    eng, tbl = models_dir / "english.onnx", models_dir / "tables.onnx"
    return {"reader": reader, "lines": lines if Path(lines).is_file() else None, "layout": layout if use_layout else None, "couplets": couplets if use_couplets else None, "english": None if config.get("noEnglish", False) or not eng.is_file() else str(eng), "tables": str(tbl) if config.get("useTables", True) and tbl.is_file() else None}

def _load_full_models(resolved: Mapping[str, str | None]) -> Any:
    cache_key = tuple(resolved.items())
    if cache_key not in _MODEL_CACHE:
        from waraqa.book import analyze, couplets, english, layout_detector, tables, text_lines
        from waraqa.ocr import Waraqa
        _MODEL_CACHE[cache_key] = analyze.Models(reader=Waraqa(resolved["reader"]), lines=text_lines.TextLineDetector(resolved["lines"]), layout=layout_detector.LayoutDetector(resolved["layout"]) if resolved["layout"] else _NOOP_MODEL, couplets=couplets.CoupletModel(resolved["couplets"]) if resolved["couplets"] else _NOOP_MODEL, english=english.EnglishReader(resolved["english"]) if resolved["english"] else None, tables=tables.TableModel(resolved["tables"]) if resolved["tables"] else None)
    return _MODEL_CACHE[cache_key]

def _run_line_reader(image: Image.Image, resolved: Mapping[str, str | None], config: Mapping[str, Any]) -> tuple[str, str]:
    use_split = not bool(config.get("noSplit", False))
    lines_arg = resolved["lines"] if use_split else None
    cache_key = (resolved["reader"], lines_arg)
    if cache_key not in _READER_CACHE:
        from waraqa.ocr import Waraqa
        _READER_CACHE[cache_key] = Waraqa(resolved["reader"], lines=lines_arg)
    rec = _READER_CACHE[cache_key].recognize([image], crop=not bool(config.get("noCrop", False)), split=use_split)[0]
    return rec.text, rec.visual

def _guarded_call(action: Callable[[], dict[str, Any]]) -> str:
    try:
        return json.dumps(action(), ensure_ascii=False)
    except _FacadeError as exc:
        return json.dumps({"ok": False, "errorCode": exc.error_code, "message": exc.message}, ensure_ascii=False)
    except MemoryError:
        return json.dumps({"ok": False, "errorCode": ERR_OOM, "message": "Out of memory."}, ensure_ascii=False)
    except Exception as exc:
        code = ERR_MODEL_MISSING if isinstance(exc, FileNotFoundError) else (ERR_INVALID_CONFIG if isinstance(exc, ValueError) else ERR_ENGINE_ERROR)
        return json.dumps({"ok": False, "errorCode": code, "message": str(exc)}, ensure_ascii=False)

def analyze_page_file(image_path: str, page_number: int, config_json: str) -> str:
    def _run() -> dict[str, Any]:
        if isinstance(page_number, bool) or not isinstance(page_number, int) or page_number < 1:
            raise _FacadeError(ERR_INVALID_CONFIG, "page_number must be an integer >= 1.")
        config, image = _parse_config(config_json), _load_safe_image(image_path)
        from waraqa.book.analyze import analyze_page
        return page_codec.encode_page(analyze_page(_load_full_models(_assert_models_ready(config, full_page=True)), f"p{page_number:04d}", image).page, page_number)
    return _guarded_call(_run)

def read_single_image(image_path: str, config_json: str) -> str:
    def _run() -> dict[str, Any]:
        config = _parse_config(config_json)
        if bool(config.get("fullPage", False)):
            return json.loads(analyze_page_file(image_path, 1, config_json))
        image = _load_safe_image(image_path)
        text, visual = _run_line_reader(image, _assert_models_ready(config, full_page=False), config)
        return page_codec.encode_page(page_codec.build_single_image_page(image.width, image.height, text, visual), 1)
    return _guarded_call(_run)

def export_book(book_dir: str, out_dir: str, title: str, formats_json: str, config_json: str, render_page_cb: Any = None) -> str:
    def _run() -> dict[str, Any]:
        config, formats = _parse_config(config_json), json.loads(formats_json)
        if not isinstance(formats, list):
            raise _FacadeError(ERR_INVALID_CONFIG, "formats_json must be a JSON array.")
        return {"ok": True, "files": book_exporter.export_book_files(book_dir, out_dir, str(title or "book"), formats, config, render_page_cb)}
    return _guarded_call(_run)
