"""Lightweight sentinel stubs for desktop PDF libraries (pikepdf / pypdfium2)."""

from __future__ import annotations

import sys

__path__: list[str] = []

DISABLED_PDF_MESSAGE = (
    "Desktop PDF backend (pikepdf/pypdfium2) is disabled on Android; "
    "use Kotlin PdfRenderBridge or bridge.streaming_pdf_writer."
)


class PdfError(RuntimeError):
    """Sentinel exception matching pikepdf.PdfError."""


class _DisabledPdfSymbol:
    """Placeholder class allowing upstream module imports without desktop PDF binaries."""

    def __init__(self, *args, **kwargs) -> None:
        raise PdfError(DISABLED_PDF_MESSAGE)

    def __call__(self, *args, **kwargs):
        raise PdfError(DISABLED_PDF_MESSAGE)


class _PdfNameMeta(type):
    """Allows top-level pikepdf Name.<Key> attribute access (e.g. Name.Length)."""

    def __getattr__(cls, attr: str) -> str:
        if attr.startswith("__"):
            raise AttributeError(attr)
        return f"/{attr}"


class Name(_DisabledPdfSymbol, metaclass=_PdfNameMeta):
    """Sentinel matching pikepdf.Name."""


Array = type("Array", (_DisabledPdfSymbol,), {})
ContentStreamInstruction = type("ContentStreamInstruction", (_DisabledPdfSymbol,), {})
Dictionary = type("Dictionary", (_DisabledPdfSymbol,), {})
Operator = type("Operator", (_DisabledPdfSymbol,), {})
Stream = type("Stream", (_DisabledPdfSymbol,), {})
Pdf = type("Pdf", (_DisabledPdfSymbol,), {})
Page = type("Page", (_DisabledPdfSymbol,), {})
PdfDocument = type("PdfDocument", (_DisabledPdfSymbol,), {})
PdfPage = type("PdfPage", (_DisabledPdfSymbol,), {})


def parse_content_stream(*args, **kwargs):
    raise PdfError(DISABLED_PDF_MESSAGE)


def unparse_content_stream(*args, **kwargs):
    raise PdfError(DISABLED_PDF_MESSAGE)


def __getattr__(name: str):
    if name == "raw":
        return sys.modules[__name__]
    if name.startswith("__"):
        raise AttributeError(name)
    return _DisabledPdfSymbol
