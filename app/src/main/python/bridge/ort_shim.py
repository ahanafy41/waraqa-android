"""ONNX Runtime Python shim routing InferenceSession calls to Kotlin OrtBridge."""

from __future__ import annotations

from collections import namedtuple
import json
import math
import os

import numpy as np

MAX_CHUNK_BYTES, DEFAULT_LOG_SEVERITY, DEFAULT_PROVIDER = 4194304, 3, "CPUExecutionProvider"
ORT_TO_LE_DTYPE: dict[str, np.dtype] = {
    "float32": np.dtype("<f4"), "int64": np.dtype("<i8"), "int32": np.dtype("<i4"),
    "uint8": np.dtype("u1"), "bool": np.dtype("?"), "float16": np.dtype("<f2"),
}
_ort_bridge = None
_layout_model_path: str | None = None
_ModelMeta = namedtuple("_ModelMeta", ("custom_metadata_map",))
_InputDesc = namedtuple("_InputDesc", ("name", "shape", "type"))

def bind_bridge(ort_bridge, layout_model_path: str | None = None) -> None:
    global _ort_bridge, _layout_model_path
    _ort_bridge = ort_bridge
    _layout_model_path = None if layout_model_path is None else os.path.realpath(str(layout_model_path))

def get_bridge():
    if _ort_bridge is None:
        raise RuntimeError("OrtBridge is not bound; call bridge.shim_loader.init() first.")
    return _ort_bridge

def get_available_providers() -> list[str]:
    return [DEFAULT_PROVIDER]

def _is_layout_model(model_path: str) -> bool:
    return _layout_model_path is not None and os.path.realpath(model_path) == _layout_model_path

class GraphOptimizationLevel:
    ORT_DISABLE_ALL, ORT_ENABLE_BASIC, ORT_ENABLE_EXTENDED, ORT_ENABLE_ALL = 0, 1, 2, 99

class SessionOptions:
    def __init__(self) -> None:
        self.log_severity_level = DEFAULT_LOG_SEVERITY
        self.intra_op_num_threads = 0
        self.inter_op_num_threads = 0
        self.graph_optimization_level = GraphOptimizationLevel.ORT_ENABLE_ALL
    def to_json(self) -> str:
        return json.dumps(
            {"log_severity_level": int(self.log_severity_level), "intra_op_num_threads": int(self.intra_op_num_threads), "inter_op_num_threads": int(self.inter_op_num_threads), "graph_optimization_level": int(self.graph_optimization_level)}
        )


def _read_meta_field(meta_obj, attr_name: str, getter_name: str):
    if hasattr(meta_obj, attr_name):
        field_val = getattr(meta_obj, attr_name)
        return field_val() if callable(field_val) else field_val
    return getattr(meta_obj, getter_name)()


def _prepare_input_array(raw_value) -> tuple[np.ndarray, str]:
    array = np.asarray(raw_value)
    dtype_name = array.dtype.name
    if dtype_name not in ORT_TO_LE_DTYPE:
        raise TypeError(f"Unsupported ONNX input dtype: {dtype_name}")
    return np.ascontiguousarray(array, dtype=ORT_TO_LE_DTYPE[dtype_name]), dtype_name


def _stream_input_tensor(bridge, slot_index: int, tensor: np.ndarray) -> None:
    byte_view = memoryview(tensor).cast("B")
    total_bytes = len(byte_view)
    bridge.beginRunInput(slot_index, total_bytes)
    if total_bytes == 0:
        return
    if total_bytes <= MAX_CHUNK_BYTES:
        bridge.writeRunInputChunk(slot_index, 0, bytes(byte_view))
        return
    offset = 0
    while offset < total_bytes:
        end = min(offset + MAX_CHUNK_BYTES, total_bytes)
        bridge.writeRunInputChunk(slot_index, offset, bytes(byte_view[offset:end]))
        offset = end

def _read_output_tensor(bridge, meta_obj) -> np.ndarray:
    slot_index = int(_read_meta_field(meta_obj, "slotIndex", "getSlotIndex"))
    dtype_name = str(_read_meta_field(meta_obj, "dtype", "getDtype"))
    shape = tuple(int(dim) for dim in _read_meta_field(meta_obj, "shape", "getShape"))
    byte_length = int(_read_meta_field(meta_obj, "byteLength", "getByteLength"))
    if dtype_name not in ORT_TO_LE_DTYPE:
        raise TypeError(f"Unsupported ONNX output dtype: {dtype_name}")
    target_dtype = ORT_TO_LE_DTYPE[dtype_name]
    if byte_length != math.prod(shape) * target_dtype.itemsize:
        raise ValueError(f"Output byte length mismatch for shape {shape} and dtype {dtype_name}")
    if byte_length == 0:
        return np.empty(shape, dtype=target_dtype)
    if byte_length <= MAX_CHUNK_BYTES:
        single_view = memoryview(bridge.readRunOutputChunk(slot_index, 0, byte_length)).cast("B")
        if len(single_view) != byte_length:
            raise RuntimeError("Unexpected short chunk from OrtBridge.readRunOutputChunk")
        return np.frombuffer(single_view, dtype=target_dtype).copy().reshape(shape)
    output_buf = bytearray(byte_length)
    offset = 0
    while offset < byte_length:
        chunk_len = min(MAX_CHUNK_BYTES, byte_length - offset)
        chunk_view = memoryview(bridge.readRunOutputChunk(slot_index, offset, chunk_len)).cast("B")
        if len(chunk_view) == 0:
            raise RuntimeError("Unexpected empty chunk from OrtBridge.readRunOutputChunk")
        output_buf[offset : offset + len(chunk_view)] = chunk_view
        offset += len(chunk_view)
    return np.frombuffer(output_buf, dtype=target_dtype).reshape(shape)

class InferenceSession:
    def __init__(self, path_or_bytes, sess_options: SessionOptions | None = None, providers=None, **kwargs) -> None:
        model_path = str(path_or_bytes)
        if not model_path or "\x00" in model_path:
            raise ValueError("Invalid ONNX model path.")
        self._bridge = get_bridge()
        options = sess_options if sess_options is not None else SessionOptions()
        self._session_id = int(self._bridge.openSession(model_path, options.to_json(), _is_layout_model(model_path)))
        self._closed = False
    def get_modelmeta(self) -> _ModelMeta:
        raw_map = json.loads(self._bridge.getMetadataJson(self._session_id))
        return _ModelMeta({str(k): str(v) for k, v in raw_map.items()})
    def get_inputs(self) -> list[_InputDesc]:
        raw_inputs = json.loads(self._bridge.getInputsJson(self._session_id))
        return [_InputDesc(item["name"], item.get("shape", []), item.get("type", "")) for item in raw_inputs]
    def run(self, output_names, input_feed: dict, run_options=None) -> list[np.ndarray]:
        if self._closed:
            raise RuntimeError("Cannot run inference on a closed InferenceSession.")
        names, dtypes, shapes, tensors = [], [], [], []
        for input_name, raw_value in input_feed.items():
            tensor, dtype_name = _prepare_input_array(raw_value)
            names.append(str(input_name))
            dtypes.append(dtype_name)
            shapes.append([int(dim) for dim in tensor.shape])
            tensors.append(tensor)
        try:
            for slot_index, tensor in enumerate(tensors):
                _stream_input_tensor(self._bridge, slot_index, tensor)
            out_metas = self._bridge.executeRun(self._session_id, output_names, names, dtypes, json.dumps(shapes))
            return [_read_output_tensor(self._bridge, meta) for meta in out_metas]
        finally:
            self._bridge.finishRun()
    def close(self) -> None:
        if not self._closed:
            self._closed = True
            self._bridge.closeSession(self._session_id)

    def __del__(self) -> None:
        if getattr(self, "_closed", True):
            return
        bridge = getattr(self, "_bridge", None)
        session_id = getattr(self, "_session_id", None)
        self._closed = True
        if bridge is None or session_id is None:
            return
        try:
            bridge.closeSession(session_id)
        except (AttributeError, RuntimeError):
            pass
