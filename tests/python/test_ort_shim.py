"""Unit tests for bridge.ort_shim, bridge.pdf_stubs, and bridge.shim_loader."""

from __future__ import annotations

import json
import sys
import unittest
from pathlib import Path
from types import SimpleNamespace

import numpy as np

PYTHON_SRC = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "python"
if str(PYTHON_SRC) not in sys.path:
    sys.path.insert(0, str(PYTHON_SRC))
from bridge import ort_shim, shim_loader  # noqa: E402

MAX_CHUNK_BYTES = 4194304
SHIM_KEYS = ("onnxruntime", "pyclipper", "pypdfium2", "pypdfium2.raw", "pikepdf")
_MISSING = object()


class _GetterMeta:
    def __init__(self, slot: int, dtype: str, shape: list[int], size: int) -> None:
        self._fields = (slot, dtype, shape, size)
    def getSlotIndex(self) -> int:
        return self._fields[0]
    def getDtype(self) -> str:
        return self._fields[1]
    def getShape(self) -> list[int]:
        return self._fields[2]
    def getByteLength(self) -> int:
        return self._fields[3]


class _FakeOrtBridge:
    def __init__(self) -> None:
        self.opened, self.closed, self.write_sizes, self.read_sizes = [], [], [], []
        self.finish_count, self.return_empty, self.fail_execute = 0, False, False
        self._in_slots, self._out_slots = {}, {}
    def openSession(self, model_path: str, options_json: str, is_layout_role: bool) -> int:
        self.opened.append((model_path, json.loads(options_json), is_layout_role))
        return len(self.opened)
    def getMetadataJson(self, session_id: int) -> str:
        return json.dumps({"character": "ا\nب", "session": str(session_id)})
    def getInputsJson(self, session_id: int) -> str:
        return json.dumps([{"name": "image", "shape": [1, 3, 640, 640], "type": "tensor(float)"}])
    def beginRunInput(self, slot_index: int, byte_length: int) -> None:
        self._in_slots[slot_index] = bytearray(byte_length)
    def writeRunInputChunk(self, slot_index: int, offset: int, chunk: bytes) -> None:
        self.write_sizes.append(len(chunk))
        self._in_slots[slot_index][offset : offset + len(chunk)] = chunk
    def executeRun(self, session_id, output_names, input_names, input_dtypes, input_shapes_json):
        if self.fail_execute:
            raise RuntimeError("native inference failed")
        if self.return_empty:
            return [_GetterMeta(0, "float32", [1, 0, 4], 0)]
        metas = []
        for idx, (dtype_name, shape) in enumerate(zip(input_dtypes, json.loads(input_shapes_json))):
            raw_bytes = bytes(self._in_slots[idx])
            self._out_slots[idx] = raw_bytes
            meta = SimpleNamespace(slotIndex=idx, dtype=dtype_name, shape=shape, byteLength=len(raw_bytes)) if idx % 2 == 0 else _GetterMeta(idx, dtype_name, shape, len(raw_bytes))
            metas.append(meta)
        return metas
    def readRunOutputChunk(self, slot_index: int, offset: int, length: int) -> bytes:
        self.read_sizes.append(length)
        return self._out_slots[slot_index][offset : offset + length]
    def finishRun(self) -> None:
        self.finish_count += 1
        self._in_slots.clear()
        self._out_slots.clear()
    def closeSession(self, session_id: int) -> None:
        self.closed.append(session_id)


class OrtShimAndLoaderTests(unittest.TestCase):
    def setUp(self) -> None:
        self._saved_path = list(sys.path)
        self._saved_mods = {key: sys.modules.get(key, _MISSING) for key in SHIM_KEYS}
        self._saved_bridge = (ort_shim._ort_bridge, ort_shim._layout_model_path, shim_loader._initialized)
        self.bridge = _FakeOrtBridge()
        shim_loader.init(self.bridge, layout_model_path="/models/v1/layout.onnx")
    def tearDown(self) -> None:
        sys.path[:] = self._saved_path
        for key, prev in self._saved_mods.items():
            if prev is _MISSING:
                sys.modules.pop(key, None)
            else:
                sys.modules[key] = prev
        ort_shim._ort_bridge, ort_shim._layout_model_path, shim_loader._initialized = self._saved_bridge
    def test_shim_loader_registers_modules_and_pdf_stubs(self) -> None:
        self.assertTrue(shim_loader.is_initialized() and sys.path[0].endswith("vendor"))
        for mod_name in SHIM_KEYS:
            self.assertIn(mod_name, sys.modules)
        import pikepdf
        from pikepdf import Array, ContentStreamInstruction, Dictionary, Name, Operator, Stream
        from pypdfium2 import raw as pdfium_raw
        self.assertTrue(all(sym is not None for sym in (Array, ContentStreamInstruction, Dictionary, Name, Operator, Stream, pdfium_raw)))
        with self.assertRaises(pikepdf.PdfError):
            Array()
    def test_single_chunk_transfer_under_4mb_and_finish_on_error(self) -> None:
        session = ort_shim.InferenceSession("/models/v1/v1.onnx")
        small_tensor = np.arange(3 * 350 * 350, dtype=np.float32).reshape(1, 3, 350, 350)
        outputs = session.run(None, {"image": small_tensor})
        self.assertTrue(outputs[0].flags.writeable and np.array_equal(outputs[0], small_tensor))
        self.assertEqual((self.bridge.write_sizes, self.bridge.read_sizes), ([small_tensor.nbytes], [small_tensor.nbytes]))
        self.bridge.fail_execute = True
        with self.assertRaises(RuntimeError):
            session.run(None, {"image": np.zeros((1, 2), dtype=np.float32)})
        self.assertEqual(self.bridge.finish_count, 2)
    def test_multi_chunk_transfer_over_4mb(self) -> None:
        session = ort_shim.InferenceSession("/models/v1/v1.onnx")
        big_tensor = np.arange(3 * 600 * 800, dtype=np.float32).reshape(1, 3, 600, 800)
        outputs = session.run(None, {"image": big_tensor})
        self.assertTrue(outputs[0].flags.writeable and np.array_equal(outputs[0], big_tensor))
        self.assertEqual((len(self.bridge.write_sizes), len(self.bridge.read_sizes)), (2, 2))
        self.assertTrue(all(size <= MAX_CHUNK_BYTES for size in self.bridge.write_sizes + self.bridge.read_sizes))
        self.assertEqual(self.bridge.finish_count, 1)
    def test_all_six_dtypes_and_zero_element_output(self) -> None:
        session = ort_shim.InferenceSession("/models/v1/v1.onnx")
        samples = {"f32": np.array([[1.5, -2.25]], dtype=np.float32), "i64": np.array([10, 20], dtype=np.int64), "i32": np.array([-7, 42], dtype=np.int32), "u8": np.array([0, 255], dtype=np.uint8), "bl": np.array([True, False], dtype=np.bool_), "f16": np.array([0.5, -1.0], dtype=np.float16)}
        for expected, actual in zip(samples.values(), session.run(None, samples)):
            self.assertEqual(actual.dtype, expected.dtype)
            self.assertTrue(np.array_equal(actual, expected))
        self.bridge.return_empty = True
        self.bridge.read_sizes.clear()
        empty_out = session.run(None, {"image": np.zeros((1, 1), dtype=np.float32)})[0]
        self.assertEqual((empty_out.shape, self.bridge.read_sizes), ((1, 0, 4), []))
    def test_options_metadata_inputs_layout_role_and_close(self) -> None:
        opts = ort_shim.SessionOptions()
        opts.intra_op_num_threads = 4
        layout_sess = ort_shim.InferenceSession("/models/v1/layout.onnx", opts)
        self.assertEqual((self.bridge.opened[0][2], self.bridge.opened[0][1]["intra_op_num_threads"]), (True, 4))
        self.assertEqual(layout_sess.get_modelmeta().custom_metadata_map["character"], "ا\nب")
        inp = layout_sess.get_inputs()[0]
        self.assertEqual((inp.name, inp.shape, inp.type), ("image", [1, 3, 640, 640], "tensor(float)"))
        layout_sess.close()
        self.assertEqual(self.bridge.closed, [1])
        with self.assertRaises(RuntimeError):
            layout_sess.run(None, {"image": np.zeros((1,), dtype=np.float32)})
