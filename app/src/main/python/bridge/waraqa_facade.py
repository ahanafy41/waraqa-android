"""JNI/Chaquopy facade exposing analyze_page_file, read_single_image, and export_book."""

from __future__ import annotations

from collections.abc import Callable, Mapping
import gc
import json
from pathlib import Path
from types import SimpleNamespace
from typing import Any
import warnings
from PIL import Image, UnidentifiedImageError
from bridge import book_exporter, lazy_models, mnn_resolver, page_codec, shim_loader

MAX_IMAGE_PIXELS = 40_000_000
VALID_RECOGNIZERS = frozenset({"v1.onnx", "v1-int8.onnx"})
ERR_MODEL_MISSING = "MODEL_MISSING"
ERR_CORRUPT_IMAGE = "CORRUPT_IMAGE"
ERR_OOM = "OOM"
ERR_INVALID_CONFIG = "INVALID_CONFIG"
ERR_ENGINE_ERROR = "ENGINE_ERROR"
_MODEL_CACHE: dict[Any, Any] = {}
_READER_CACHE: dict[Any, Any] = {}
_NOOP_MODEL = SimpleNamespace(detect=lambda *_a: [], pairs=lambda *_a: [])
_close_cached_obj = lazy_models.close_recursively


class _FacadeError(Exception):
    def __init__(self, error_code: str, message: str) -> None:
        super().__init__(message)
        self.error_code = error_code
        self.message = message


def clear_model_cache() -> None:
    """Close all cached model sessions and trigger garbage collection."""
    for bundle in _MODEL_CACHE.values():
        for attr in ("reader", "lines", "layout", "couplets", "english", "tables"):
            _close_cached_obj(getattr(bundle, attr, None))
    for reader_obj in _READER_CACHE.values():
        _close_cached_obj(reader_obj)
    _MODEL_CACHE.clear()
    _READER_CACHE.clear()
    gc.collect()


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
        return opened.convert("L")


def _load_safe_image(image_path: str) -> Image.Image:
    safe_path = _validate_path(image_path, "image_path")
    Image.MAX_IMAGE_PIXELS = MAX_IMAGE_PIXELS
    try:
        with warnings.catch_warnings():
            warnings.simplefilter("error", Image.DecompressionBombWarning)
            return _open_checked_image(safe_path)
    except _FacadeError:
        raise
    except (
        Image.DecompressionBombError,
        Image.DecompressionBombWarning,
        UnidentifiedImageError,
        OSError,
        ValueError,
    ) as exc:
        raise _FacadeError(ERR_CORRUPT_IMAGE, f"Cannot decode image: {exc}") from exc


def _resolve_reader_path(config: Mapping[str, Any], models_dir: Path) -> str:
    if config.get("customModelPath"):
        return str(config["customModelPath"])
    preferred = models_dir / config.get("recognizerFile", "v1.onnx")
    fallback = models_dir / ("v1-int8.onnx" if preferred.name == "v1.onnx" else "v1.onnx")
    if preferred.is_file():
        return str(preferred)
    if fallback.is_file():
        return str(fallback)
    return str(preferred)


def _optional_path(candidate: Path, enabled: bool) -> str | None:
    return str(candidate) if enabled and candidate.is_file() else None


def _assert_models_ready(config: Mapping[str, Any], *, full_page: bool) -> dict[str, str | None]:
    models_dir = Path(config["modelsDir"])
    reader = _resolve_reader_path(config, models_dir)
    lines_path = models_dir / "lines.onnx"
    custom_layout = config.get("customLayoutPath")
    layout_path = Path(custom_layout) if custom_layout else (models_dir / "layout.onnx")
    use_layout = bool(config.get("useLayout", True))
    required = [reader]
    if full_page:
        required.append(str(lines_path))
        if use_layout and custom_layout:
            required.append(str(custom_layout))
    missing = [path for path in required if not Path(path).is_file()]
    if missing:
        raise _FacadeError(ERR_MODEL_MISSING, f"Missing ONNX model file(s): {', '.join(missing)}")
    if not shim_loader.is_initialized():
        raise _FacadeError(ERR_ENGINE_ERROR, "shim_loader.init() must be called before inference.")
    raw_map = {
        "reader": reader,
        "lines": _optional_path(lines_path, True),
        "layout": _optional_path(layout_path, use_layout),
        "couplets": _optional_path(models_dir / "couplets.onnx", bool(config.get("useCouplets", True))),
        "english": _optional_path(models_dir / "english.onnx", not bool(config.get("noEnglish", False))),
        "tables": _optional_path(models_dir / "tables.onnx", bool(config.get("useTables", True))),
    }
    return mnn_resolver.apply_mnn_paths(raw_map, config, models_dir)


def _load_full_models(resolved: Mapping[str, str | None]) -> Any:
    cache_key = tuple(resolved.items())
    if cache_key not in _MODEL_CACHE:
        lazy_models.configure_native_threads(2)
        from waraqa.book import analyze, couplets, layout_detector, text_lines
        from waraqa.ocr import Waraqa

        _MODEL_CACHE[cache_key] = analyze.Models(
            reader=Waraqa(resolved["reader"]),
            lines=text_lines.TextLineDetector(resolved["lines"]),
            layout=layout_detector.LayoutDetector(resolved["layout"]) if resolved["layout"] else _NOOP_MODEL,
            couplets=couplets.CoupletModel(resolved["couplets"]) if resolved["couplets"] else _NOOP_MODEL,
            english=lazy_models.LazyEnglishReader(resolved["english"]) if resolved["english"] else None,
            tables=lazy_models.LazyTableModel(resolved["tables"]) if resolved["tables"] else None,
        )
    return _MODEL_CACHE[cache_key]


def _run_line_reader(
    image: Image.Image,
    resolved: Mapping[str, str | None],
    config: Mapping[str, Any],
) -> tuple[str, str]:
    use_split = not bool(config.get("noSplit", False))
    lines_arg = resolved["lines"] if use_split else None
    cache_key = (resolved["reader"], lines_arg)
    if cache_key not in _READER_CACHE:
        lazy_models.configure_native_threads(2)
        from waraqa.ocr import Waraqa

        _READER_CACHE[cache_key] = Waraqa(resolved["reader"], lines=lines_arg)
    rec = _READER_CACHE[cache_key].recognize(
        [image],
        crop=not bool(config.get("noCrop", False)),
        split=use_split,
    )[0]
    return rec.text, rec.visual


def _guarded_call(action: Callable[[], dict[str, Any]]) -> str:
    try:
        return json.dumps(action(), ensure_ascii=False)
    except _FacadeError as exc:
        return json.dumps({"ok": False, "errorCode": exc.error_code, "message": exc.message}, ensure_ascii=False)
    except MemoryError:
        return json.dumps({"ok": False, "errorCode": ERR_OOM, "message": "Out of memory."}, ensure_ascii=False)
    except Exception as exc:
        code = (
            ERR_MODEL_MISSING
            if isinstance(exc, FileNotFoundError)
            else (ERR_INVALID_CONFIG if isinstance(exc, ValueError) else ERR_ENGINE_ERROR)
        )
        return json.dumps({"ok": False, "errorCode": code, "message": str(exc)}, ensure_ascii=False)


def analyze_page_file(image_path: str, page_number: int, config_json: str) -> str:
    def _run() -> dict[str, Any]:
        if isinstance(page_number, bool) or not isinstance(page_number, int) or page_number < 1:
            raise _FacadeError(ERR_INVALID_CONFIG, "page_number must be an integer >= 1.")
        config = _parse_config(config_json)
        image = _load_safe_image(image_path)
        from waraqa.book.analyze import analyze_page

        models = _load_full_models(_assert_models_ready(config, full_page=True))
        result = analyze_page(models, f"p{page_number:04d}", image)
        return page_codec.encode_page(result.page, page_number)

    return _guarded_call(_run)


def read_single_image(image_path: str, config_json: str) -> str:
    def _run() -> dict[str, Any]:
        config = _parse_config(config_json)
        if bool(config.get("fullPage", False)):
            return json.loads(analyze_page_file(image_path, 1, config_json))
        image = _load_safe_image(image_path)
        text, visual = _run_line_reader(image, _assert_models_ready(config, full_page=False), config)
        return page_codec.encode_page(
            page_codec.build_single_image_page(image.width, image.height, text, visual),
            1,
        )

    return _guarded_call(_run)


def export_book(
    book_spec_json: str,
    formats_json: str,
    config_json: str,
    render_page_cb: Any = None,
) -> str:
    def _run() -> dict[str, Any]:
        spec = json.loads(book_spec_json)
        if not isinstance(spec, dict):
            raise _FacadeError(ERR_INVALID_CONFIG, "book_spec_json must be a JSON object.")
        book_dir = _validate_path(spec.get("bookDir"), "bookDir")
        out_dir = _validate_path(spec.get("outDir"), "outDir")
        title = str(spec.get("title") or "book")
        config = _parse_config(config_json)
        formats = json.loads(formats_json)
        if not isinstance(formats, list):
            raise _FacadeError(ERR_INVALID_CONFIG, "formats_json must be a JSON array.")
        files = book_exporter.export_book_files(book_dir, out_dir, title, formats, config, render_page_cb)
        return {"ok": True, "files": files}

    return _guarded_call(_run)
