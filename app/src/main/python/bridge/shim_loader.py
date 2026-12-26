"""Bootstrap loader registering Android shims before lazy upstream waraqa imports."""

from __future__ import annotations

import os
import sys

from bridge import clipper_shim, ort_shim, pdf_stubs

VENDOR_DIR_NAME = "vendor"
SHIM_MODULES = {
    "onnxruntime": ort_shim,
    "pyclipper": clipper_shim,
    "pypdfium2": pdf_stubs,
    "pypdfium2.raw": pdf_stubs,
    "pikepdf": pdf_stubs,
}

_initialized = False


def _resolve_vendor_dir() -> str:
    bridge_dir = os.path.dirname(os.path.abspath(__file__))
    return os.path.realpath(os.path.join(bridge_dir, "..", VENDOR_DIR_NAME))


def _prepend_vendor_path(vendor_dir: str) -> None:
    if vendor_dir in sys.path:
        sys.path.remove(vendor_dir)
    sys.path.insert(0, vendor_dir)


def init(ort_bridge, layout_model_path: str | None = None) -> bool:
    """Execute strict 4-step Android shim bootstrap and return True on success."""
    global _initialized
    if ort_bridge is None:
        raise ValueError("ort_bridge must not be None.")
    _prepend_vendor_path(_resolve_vendor_dir())
    for module_name, shim_module in SHIM_MODULES.items():
        sys.modules[module_name] = shim_module
    ort_shim.bind_bridge(ort_bridge, layout_model_path=layout_model_path)
    _initialized = True
    return True


def is_initialized() -> bool:
    """Return whether shim_loader.init() has completed."""
    return _initialized
