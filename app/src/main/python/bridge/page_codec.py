"""Lossless Waraqa Page <-> JSON envelope codec and 20-class Arabic UI role projector."""

from __future__ import annotations

from collections.abc import Mapping
from typing import Any

SCHEMA_VERSION = 1

ROLE_SPECS: dict[str, tuple[str, str | None, bool]] = {
    "heading": ("HEADING", "عنوان", False), "title": ("HEADING", "عنوان", False), "section_header": ("HEADING", "عنوان", False),
    "matn": ("MATN", "متن", False), "sharh": ("SHARH", "شرح", False), "body": ("BODY", None, False),
    "text": ("BODY", None, False), "list_item": ("BODY", None, False), "formula": ("BODY", None, False),
    "footnote": ("FOOTNOTE", "هامش", False), "marginalia": ("MARGINALIA", "حاشية", False),
    "poetry": ("VERSE", "بيت شعر", False), "verse": ("VERSE", "بيت شعر", False), "couplets": ("VERSE", "بيت شعر", False),
    "table": ("TABLE", "جدول", False), "caption": ("CAPTION", "تعليق", False), "code": ("CODE", "كود", False),
    "header": ("HEADER", "ترويسة", True), "page_header": ("HEADER", "ترويسة", True),
    "pagenum": ("PAGE_NUMBER", "رقم صفحة", True), "page_number": ("PAGE_NUMBER", "رقم صفحة", True),
    "page_footer": ("PAGE_NUMBER", "رقم صفحة", True), "figure_text": ("OTHER", None, False), "other": ("OTHER", None, False),
}

def map_role(raw_role: str) -> tuple[str, str | None, bool]:
    """Map an upstream Role string or layout class to (rawRole, roleAr, isRunningHeader)."""
    return ROLE_SPECS.get(str(raw_role or "body").strip().lower(), ("OTHER", None, False))

def _float_box(raw_box: Any) -> list[float]:
    return [float(coord) for coord in raw_box[:4]]

def _ordered_indices(upstream_page: Mapping[str, Any]) -> list[int]:
    total, seen, ordered = len(upstream_page.get("lines", [])), set(), []
    for idx in upstream_page.get("order") or []:
        if isinstance(idx, int) and 0 <= idx < total and idx not in seen:
            ordered.append(idx)
            seen.add(idx)
    ordered.extend(idx for idx in range(total) if idx not in seen)
    return ordered

def _pair_lookup(upstream_page: Mapping[str, Any]) -> dict[int, int]:
    lookup: dict[int, int] = {}
    for pair in upstream_page.get("pairs", []):
        if isinstance(pair, (list, tuple)) and len(pair) == 2:
            left_idx, right_idx = int(pair[0]), int(pair[1])
            lookup[left_idx], lookup[right_idx] = right_idx, left_idx
    return lookup

def _make_block(raw_role: str, role_ar: str | None, is_running: bool, lines: list[str], boxes: list[list[float]]) -> dict[str, Any]:
    return {"rawRole": raw_role, "roleAr": role_ar, "isRunningHeader": is_running, "lines": lines, "boxes": boxes}

def _append_table_assets(upstream_page: Mapping[str, Any], ui_blocks: list[dict[str, Any]]) -> None:
    if any(block["rawRole"] == "TABLE" for block in ui_blocks):
        return
    for asset in upstream_page.get("assets", []):
        if asset.get("label") != "table":
            continue
        rows = [" | ".join(str(cell).strip() for cell in row if str(cell).strip()) for row in asset.get("cells", [])]
        non_empty = [row_txt for row_txt in rows if row_txt]
        if non_empty:
            ui_blocks.append(_make_block("TABLE", "جدول", False, non_empty, [_float_box(asset.get("box", [0, 0, 0, 0]))]))

def _append_couplet_block(lines: list[Mapping[str, Any]], idx: int, partner_idx: int, ui_blocks: list[dict[str, Any]]) -> None:
    first, second = lines[idx], lines[partner_idx]
    verse_lines, verse_boxes = [str(first.get("text", "")).strip()], [_float_box(first["box"])]
    second_text = str(second.get("text", "")).strip()
    if second_text:
        verse_lines.append(second_text)
        verse_boxes.append(_float_box(second["box"]))
    ui_blocks.append(_make_block("VERSE", "بيت شعر", False, verse_lines, verse_boxes))

def project_ui_blocks(upstream_page: Mapping[str, Any]) -> list[dict[str, Any]]:
    """Project an upstream Page dict into screen-reader-ready Arabic uiBlocks."""
    lines, partners, done, ui_blocks = upstream_page.get("lines", []), _pair_lookup(upstream_page), set(), []
    for idx in _ordered_indices(upstream_page):
        if idx in done:
            continue
        line = lines[idx]
        text = str(line.get("text", "")).strip()
        done.add(idx)
        if not text:
            continue
        raw_role, role_ar, is_running = map_role(line.get("role", "body"))
        if raw_role == "VERSE" and idx in partners and partners[idx] not in done:
            done.add(partners[idx])
            _append_couplet_block(lines, idx, partners[idx], ui_blocks)
            continue
        can_merge = bool(ui_blocks) and ui_blocks[-1]["rawRole"] == raw_role and not bool(line.get("start")) and raw_role != "VERSE"
        if can_merge:
            ui_blocks[-1]["lines"].append(text)
            ui_blocks[-1]["boxes"].append(_float_box(line["box"]))
        else:
            ui_blocks.append(_make_block(raw_role, role_ar, is_running, [text], [_float_box(line["box"])]))
    _append_table_assets(upstream_page, ui_blocks)
    return ui_blocks

def build_single_image_page(width: int, height: int, text: str, visual: str) -> dict[str, Any]:
    """Build a schema-v1 upstream Page dict from single-image line recognition output."""
    text_lines = [segment.strip() for segment in text.splitlines() if segment.strip()]
    vis_lines = [segment.strip() for segment in visual.splitlines() if segment.strip()]
    count, step = len(text_lines), max(1, height // max(1, len(text_lines)))
    entries = [
        {
            "box": [0, idx * step, width, height if idx + 1 == count else min(height, (idx + 1) * step)],
            "text": line_text, "visual": vis_lines[idx] if idx < len(vis_lines) else line_text,
            "role": "body", "start": idx == 0, "reader": "waraqa",
        }
        for idx, line_text in enumerate(text_lines)
    ]
    return {
        "schema_version": SCHEMA_VERSION, "name": "p0001", "width": int(width), "height": int(height),
        "lines": entries, "order": list(range(count)), "pairs": [], "assets": [], "entries": [],
        "rotation": 0, "source_name": None, "image_path": None, "source": None,
    }

def encode_page(page_or_dict: Any, page_number: int) -> dict[str, Any]:
    """Encode an upstream Waraqa Page or dict into the pinned canonical success envelope."""
    upstream_dict = page_or_dict.to_dict() if hasattr(page_or_dict, "to_dict") else dict(page_or_dict)
    return {
        "ok": True, "pageNumber": int(page_number), "width": int(upstream_dict["width"]),
        "height": int(upstream_dict["height"]), "upstreamPage": upstream_dict,
        "uiBlocks": project_ui_blocks(upstream_dict),
    }

def decode_page(envelope: Mapping[str, Any]) -> Any:
    """Reconstruct an upstream waraqa.book.page.Page losslessly from a stored envelope."""
    upstream_dict = envelope.get("upstreamPage")
    if not isinstance(upstream_dict, Mapping):
        raise ValueError("Envelope missing valid 'upstreamPage' object.")
    from waraqa.book.page import Page
    return Page.from_dict(upstream_dict)
