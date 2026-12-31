"""Unit tests for lazy_models.close_recursively, waraqa_facade cache clearing, and ort_shim.__del__."""

from __future__ import annotations

from pathlib import Path
import sys
from types import SimpleNamespace
import unittest

PYTHON_SRC = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "python"
if str(PYTHON_SRC) not in sys.path:
    sys.path.insert(0, str(PYTHON_SRC))

from bridge import lazy_models, ort_shim, waraqa_facade


class _BrokenAttr:
    @property
    def session(self):
        raise RuntimeError("boom")

    def close(self) -> None:
        raise RuntimeError("close boom")


class _TrackingSession:
    def __init__(self) -> None:
        self.closed = 0

    def close(self) -> None:
        self.closed += 1


class _FakeBridge:
    def __init__(self, fail_on_close: bool = False) -> None:
        self.closed_ids: list[int] = []
        self.fail_on_close = fail_on_close

    def openSession(self, *_args) -> int:
        return 7

    def closeSession(self, session_id: int) -> None:
        if self.fail_on_close:
            raise RuntimeError("interpreter shutting down")
        self.closed_ids.append(session_id)


class LazyModelsAndFacadeTest(unittest.TestCase):
    def test_close_recursively_handles_primitives_cycles_and_zeroes_delegate(self) -> None:
        for primitive in (None, True, 42, 3.14, "abc", b"xy"):
            lazy_models.close_recursively(primitive)

        session = _TrackingSession()
        wrapper = SimpleNamespace(session=session)
        lazy_obj = SimpleNamespace(_delegate=wrapper)
        wrapper.parent = lazy_obj

        lazy_models.close_recursively(lazy_obj)
        self.assertEqual(session.closed, 1)
        self.assertIsNone(lazy_obj._delegate)

    def test_close_recursively_ignores_broken_attributes_and_close_errors(self) -> None:
        lazy_models.close_recursively(_BrokenAttr())

    def test_facade_clear_model_cache_closes_cached_sessions(self) -> None:
        session = _TrackingSession()
        bundle = SimpleNamespace(reader=SimpleNamespace(session=session))
        waraqa_facade._MODEL_CACHE[("k",)] = bundle
        waraqa_facade._READER_CACHE[("r",)] = SimpleNamespace(session=session)

        waraqa_facade.clear_model_cache()
        self.assertEqual(len(waraqa_facade._MODEL_CACHE), 0)
        self.assertEqual(len(waraqa_facade._READER_CACHE), 0)
        self.assertEqual(session.closed, 2)

    def test_ort_shim_del_closes_once_and_swallows_shutdown_runtime_error(self) -> None:
        bridge = _FakeBridge(fail_on_close=False)
        ort_shim.bind_bridge(bridge)
        sess = ort_shim.InferenceSession("/tmp/demo.onnx")
        sess.__del__()
        sess.__del__()
        self.assertEqual(bridge.closed_ids, [7])

        failing_bridge = _FakeBridge(fail_on_close=True)
        ort_shim.bind_bridge(failing_bridge)
        sess2 = ort_shim.InferenceSession("/tmp/demo.onnx")
        sess2.__del__()


if __name__ == "__main__":
    unittest.main()
