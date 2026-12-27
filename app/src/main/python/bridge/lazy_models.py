"""Lazy wrappers for optional ONNX models and native thread-pool clamping."""

from __future__ import annotations

DEFAULT_NATIVE_THREADS = 2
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


def _close_delegate(delegate: object | None) -> None:
    if delegate is None:
        return
    session_obj = getattr(delegate, "session", None)
    target = delegate if session_obj is None else session_obj
    close_fn = getattr(target, "close", None)
    if callable(close_fn):
        close_fn()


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
        _close_delegate(self._delegate)
        self._delegate = None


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
        _close_delegate(self._delegate)
        self._delegate = None
