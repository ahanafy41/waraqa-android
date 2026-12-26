"""Incremental O(1)-RAM PDF 1.4 binary object and xref stream writer."""

from __future__ import annotations

from pathlib import Path
from typing import BinaryIO
import zlib

PDF_HEADER = b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n"
XREF_FREE_ENTRY = b"0000000000 65535 f \n"


class PdfStreamWriter:
    """Streams PDF 1.4 objects directly to disk while tracking only integer byte offsets."""

    def __init__(self, out_path: str | Path) -> None:
        self._path = Path(out_path)
        self._stream: BinaryIO = self._path.open("wb")
        self._stream.write(PDF_HEADER)
        self._offsets: dict[int, int] = {}
        self._next_id = 1
        self._finalized = False
        self._closed = False

    def __enter__(self) -> PdfStreamWriter:
        return self

    def __exit__(self, exc_type, exc_val, exc_tb) -> None:
        self.close()

    def reserve_object(self) -> int:
        """Reserve and return the next 1-based indirect object number."""
        self._ensure_open()
        obj_id = self._next_id
        self._next_id += 1
        return obj_id

    def write_object(self, obj_id: int, body: bytes) -> None:
        """Write an indirect PDF object at the current file offset."""
        self._ensure_open()
        if obj_id <= 0 or obj_id >= self._next_id:
            raise ValueError(f"Object id {obj_id} was not reserved.")
        if obj_id in self._offsets:
            raise ValueError(f"Object id {obj_id} has already been written.")
        self._offsets[obj_id] = self._stream.tell()
        self._stream.write(f"{obj_id} 0 obj\n".encode("ascii"))
        self._stream.write(body)
        self._stream.write(b"\nendobj\n")

    def add_object(self, body: bytes) -> int:
        """Reserve an object ID, immediately write its body, and return the ID."""
        obj_id = self.reserve_object()
        self.write_object(obj_id, body)
        return obj_id

    def write_stream(
        self,
        obj_id: int,
        dict_entries: bytes,
        payload: bytes,
        *,
        compress: bool = False,
    ) -> None:
        """Write an indirect stream object with optional FlateDecode compression."""
        encoded = zlib.compress(payload) if compress else payload
        filter_clause = b" /Filter /FlateDecode" if compress else b""
        header_parts = dict_entries.strip()
        prefix = (header_parts + b" ") if header_parts else b""
        stream_dict = (
            b"<< "
            + prefix
            + filter_clause.lstrip()
            + (b" " if filter_clause else b"")
            + f"/Length {len(encoded)} >>\nstream\n".encode("ascii")
        )
        self.write_object(obj_id, stream_dict + encoded + b"\nendstream")

    def add_stream(
        self,
        dict_entries: bytes,
        payload: bytes,
        *,
        compress: bool = False,
    ) -> int:
        """Reserve an object ID, write a stream object, and return its ID."""
        obj_id = self.reserve_object()
        self.write_stream(obj_id, dict_entries, payload, compress=compress)
        return obj_id

    def finalize(self, catalog_id: int) -> None:
        """Write the PDF 1.4 xref table, trailer, startxref, and EOF marker."""
        self._ensure_open()
        if self._finalized:
            raise RuntimeError("PDF stream has already been finalized.")
        total_objects = self._next_id
        missing = [oid for oid in range(1, total_objects) if oid not in self._offsets]
        if missing:
            raise RuntimeError(f"Cannot finalize PDF with unwritten objects: {missing[:5]}")
        if catalog_id not in self._offsets:
            raise ValueError(f"Catalog object {catalog_id} does not exist.")
        xref_offset = self._stream.tell()
        self._stream.write(f"xref\n0 {total_objects}\n".encode("ascii"))
        self._stream.write(XREF_FREE_ENTRY)
        for obj_id in range(1, total_objects):
            self._stream.write(f"{self._offsets[obj_id]:010d} 00000 n \n".encode("ascii"))
        trailer = (
            f"trailer\n<< /Size {total_objects} /Root {catalog_id} 0 R >>\n"
            f"startxref\n{xref_offset}\n%%EOF\n"
        ).encode("ascii")
        self._stream.write(trailer)
        self._stream.flush()
        self._finalized = True

    def close(self) -> None:
        """Close the underlying binary file handle."""
        if not self._closed:
            self._closed = True
            self._stream.close()

    def _ensure_open(self) -> None:
        if self._closed:
            raise RuntimeError("PdfStreamWriter is already closed.")
