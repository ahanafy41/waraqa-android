"""Lazy wrappers for optional ONNX models and native thread-pool clamping."""

from __future__ import annotations

from typing import Any

DEFAULT_NATIVE_THREADS = 2
_PRIMITIVES = (type(None), bool, int, float, str, bytes, bytearray)
_threads_configured = False


def configure_native_threads(max_threads: int = DEFAULT_NATIVE_THREADS) -> None:
    """Clamp OpenCV thread pool so it does not starve ONNX Runtime or TalkBack."""
    global _threads_configured
    if _threads_configured:
        return
    try:
        import cv2
    except ImportError:
        _threads_configured = True
        return
    cv2.setNumThreads(max(1, int(max_threads)))
    _threads_configured = True


def _safe_getattr(target: Any, attr_name: str, default: Any = None) -> Any:
    try:
        return getattr(target, attr_name, default)
    except Exception:
        return default


def close_recursively(obj: Any, _seen: set[int] | None = None) -> None:
    """Safely close sessions and nested delegates without raising during teardown."""
    if isinstance(obj, _PRIMITIVES):
        return
    seen = set() if _seen is None else _seen
    obj_id = id(obj)
    if obj_id in seen:
        return
    seen.add(obj_id)

    delegate = _safe_getattr(obj, "_delegate")
    if delegate is not None:
        close_recursively(delegate, seen)
        try:
            setattr(obj, "_delegate", None)
        except Exception:
            pass

    session_obj = _safe_getattr(obj, "session")
    if session_obj is not None and session_obj is not obj:
        close_recursively(session_obj, seen)

    close_fn = _safe_getattr(obj, "close")
    if callable(close_fn):
        try:
            close_fn()
        except Exception:
            pass


class LazyEnglishReader:
    """Defers loading EnglishReader ONNX weights until an English crop appears."""

    def __init__(self, model_path: str) -> None:
        self._model_path = str(model_path)
        self._delegate = None

    def _ensure_loaded(self):
        if self._delegate is None:
            from waraqa.book.english import EnglishReader
            self._delegate = EnglishReader(self._model_path)
        return self._delegate

    def read(self, crop):
        return self._ensure_loaded().read(crop)

    def close(self) -> None:
        delegate = self._delegate
        self._delegate = None
        if delegate is not None:
            close_recursively(delegate)


class LazyTableModel:
    """Defers loading TableModel ONNX weights until a table box appears."""

    def __init__(self, model_path: str) -> None:
        self._model_path = str(model_path)
        self._delegate = None

    def _ensure_loaded(self):
        if self._delegate is None:
            from waraqa.book.tables import TableModel
            self._delegate = TableModel(self._model_path)
        return self._delegate

    def cells(self, gray, box):
        return self._ensure_loaded().cells(gray, box)

    def close(self) -> None:
        delegate = self._delegate
        self._delegate = None
        if delegate is not None:
            close_recursively(delegate)
