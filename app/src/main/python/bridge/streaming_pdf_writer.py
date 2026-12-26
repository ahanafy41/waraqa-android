"""Streaming O(1)-RAM searchable PDF writer with JPEG XObjects and invisible Arabic text."""

from __future__ import annotations

from collections.abc import Callable, Mapping, Sequence
import contextlib
import io
import os
from pathlib import Path
from typing import Any
import unicodedata

from PIL import Image

from bridge.pdf_arabic_font import PdfFontHandle, embed_arabic_font
from bridge.pdf_stream_core import PdfStreamWriter

MAX_IMAGE_PIXELS, DEFAULT_PDF_SCALE, JPEG_QUALITY = 40_000_000, 150.0 / 72.0, 85

def _visual_line_text(line: Any) -> str:
    is_map = isinstance(line, Mapping)
    visual = str((line.get("visual") if is_map else getattr(line, "visual", "")) or "").strip()
    if visual:
        return visual
    logical = str((line.get("text") if is_map else getattr(line, "text", "")) or "").strip()
    return logical[::-1] if any(unicodedata.bidirectional(ch) in ("R", "AL") for ch in logical) else logical

def _extract_page_meta(page_obj: Any) -> tuple[int, int, float, list[tuple[list[float], str]]]:
    is_map = isinstance(page_obj, Mapping)
    width, height = int(page_obj["width"] if is_map else page_obj.width), int(page_obj["height"] if is_map else page_obj.height)
    source = page_obj.get("source") if is_map else page_obj.source
    raw_scale = source.get("scale") if isinstance(source, Mapping) else getattr(source, "scale", None)
    scale = float(raw_scale) if raw_scale and float(raw_scale) > 0 else DEFAULT_PDF_SCALE
    raw_lines = page_obj.get("lines", []) if is_map else page_obj.lines
    raw_order = page_obj.get("order") if is_map else page_obj.order
    order = list(raw_order) if raw_order else list(range(len(raw_lines)))
    order.extend(idx for idx in range(len(raw_lines)) if idx not in set(order))
    runs: list[tuple[list[float], str]] = []
    for idx in order:
        visual = _visual_line_text(raw_lines[idx])
        if visual:
            raw_box = raw_lines[idx]["box"] if isinstance(raw_lines[idx], Mapping) else raw_lines[idx].box
            runs.append(([float(coord) for coord in raw_box[:4]], visual))
    return width, height, scale, runs

def _resolve_jpeg_path(render_page_cb: Any, page_number: int) -> Path:
    raw_path = render_page_cb.renderPageToJpeg(page_number) if hasattr(render_page_cb, "renderPageToJpeg") else render_page_cb(page_number)
    path_str = str(raw_path or "")
    if not path_str or "\x00" in path_str:
        raise ValueError(f"Invalid rendered JPEG path for page {page_number}.")
    return Path(path_str)

def _read_jpeg_payload(jpeg_path: Path) -> tuple[bytes, int, int, str]:
    Image.MAX_IMAGE_PIXELS = MAX_IMAGE_PIXELS
    with Image.open(jpeg_path) as image:
        img_w, img_h = image.size
        if img_w * img_h > MAX_IMAGE_PIXELS:
            raise ValueError(f"Rendered page image exceeds {MAX_IMAGE_PIXELS} pixel limit.")
        if image.format == "JPEG" and image.mode in ("RGB", "L"):
            return jpeg_path.read_bytes(), img_w, img_h, ("DeviceGray" if image.mode == "L" else "DeviceRGB")
        buf = io.BytesIO()
        image.convert("RGB").save(buf, format="JPEG", quality=JPEG_QUALITY)
        return buf.getvalue(), img_w, img_h, "DeviceRGB"

def _build_content_stream(page_w_pt: float, page_h_pt: float, src_w: int, src_h: int, runs: Sequence[tuple[list[float], str]], font_handle: PdfFontHandle) -> bytes:
    sx, sy = page_w_pt / max(1.0, float(src_w)), page_h_pt / max(1.0, float(src_h))
    commands = [f"q {page_w_pt:.2f} 0 0 {page_h_pt:.2f} 0 0 cm /Im0 Do Q"]
    for box, visual_text in runs:
        bx0, by0, bx1, by1 = box[0] * sx, box[1] * sy, box[2] * sx, box[3] * sy
        box_h = max(1.0, (page_h_pt - by0) - (page_h_pt - by1))
        font_size, y_base = max(1.0, box_h * 0.85), (page_h_pt - by1) + 0.15 * box_h
        horiz_scale = max(10.0, min(500.0, 100.0 * max(1.0, bx1 - bx0) / (max(0.5, font_handle.measure_em(visual_text)) * font_size)))
        commands.append(f"BT 3 Tr /{font_handle.font_key} {font_size:.2f} Tf {horiz_scale:.2f} Tz 1 0 0 1 {bx0:.2f} {y_base:.2f} Tm <{font_handle.encode_text(visual_text)}> Tj ET")
    return ("\n".join(commands) + "\n").encode("ascii")

def _embed_page(writer: PdfStreamWriter, pages_tree_id: int, font_handle: PdfFontHandle, page_meta: tuple[int, int, float, list[tuple[list[float], str]]], page_number: int, render_page_cb: Any) -> int:
    src_w, src_h, scale, runs = page_meta
    jpeg_path = _resolve_jpeg_path(render_page_cb, page_number)
    try:
        jpeg_bytes, img_w, img_h, color_space = _read_jpeg_payload(jpeg_path)
    finally:
        with contextlib.suppress(OSError):
            jpeg_path.unlink()
    eff_w, eff_h = (src_w if src_w > 0 else img_w), (src_h if src_h > 0 else img_h)
    page_w_pt, page_h_pt = max(1.0, float(eff_w) / scale), max(1.0, float(eff_h) / scale)
    img_dict = f"/Type /XObject /Subtype /Image /Width {img_w} /Height {img_h} /ColorSpace /{color_space} /BitsPerComponent 8 /Filter /DCTDecode".encode("ascii")
    img_obj_id = writer.add_stream(img_dict, jpeg_bytes, compress=False)
    content_obj_id = writer.add_stream(b"", _build_content_stream(page_w_pt, page_h_pt, eff_w, eff_h, runs, font_handle), compress=True)
    page_dict = f"<< /Type /Page /Parent {pages_tree_id} 0 R /MediaBox [0 0 {page_w_pt:.2f} {page_h_pt:.2f}] /Resources << /XObject << /Im0 {img_obj_id} 0 R >> /Font << /{font_handle.font_key} {font_handle.type0_obj_id} 0 R >> >> /Contents {content_obj_id} 0 R >>".encode("ascii")
    return writer.add_object(page_dict)

def write_streaming_searchable_pdf(
    pages: Sequence[Any], out_pdf_path: str | Path, arabic_font_path: str, render_page_cb: Any,
    *, font_embedder: Callable[[PdfStreamWriter, str, Sequence[str]], PdfFontHandle] | None = None,
) -> Path:
    """Stream a searchable PDF 1.4 directly to disk in O(1) image RAM."""
    if not pages or render_page_cb is None:
        raise ValueError("Non-empty pages and render_page_cb are required for searchable PDF export.")
    out_path = Path(out_pdf_path)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    metas, embedder, staged_path = [_extract_page_meta(page_obj) for page_obj in pages], (font_embedder or embed_arabic_font), out_path.with_suffix(".pdf.tmp")
    try:
        with PdfStreamWriter(staged_path) as writer:
            pages_tree_id = writer.reserve_object()
            font_handle = embedder(writer, arabic_font_path, [text for _, _, _, runs in metas for _, text in runs])
            page_ids = [_embed_page(writer, pages_tree_id, font_handle, meta, idx, render_page_cb) for idx, meta in enumerate(metas, 1)]
            kids_refs = " ".join(f"{pid} 0 R" for pid in page_ids)
            writer.write_object(pages_tree_id, f"<< /Type /Pages /Count {len(page_ids)} /Kids [{kids_refs}] >>".encode("ascii"))
            writer.finalize(writer.add_object(f"<< /Type /Catalog /Pages {pages_tree_id} 0 R >>".encode("ascii")))
        os.replace(staged_path, out_path)
        return out_path
    except BaseException:
        with contextlib.suppress(OSError):
            staged_path.unlink()
        raise
