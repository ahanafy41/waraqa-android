"""Book export orchestrator rebuilding upstream Page objects and dispatching all 7 formats."""

from __future__ import annotations

from collections.abc import Mapping, Sequence
from html import escape
import json
from pathlib import Path
import re
from typing import Any

from bridge import page_codec, shim_loader, streaming_pdf_writer

SUPPORTED_FORMATS = frozenset({"txt", "md", "html", "docx", "epub", "jsonl", "searchable_pdf"})
RICH_FORMATS = frozenset({"md", "html", "docx", "epub"})
DEFAULT_PAGE_SEPARATOR = "--- ص {page} ---"
PAGE_FILE_RE = re.compile(r"^page_(\d+)\.json$")


def _validate_directory_path(raw_path: str, label: str) -> Path:
    if not isinstance(raw_path, str) or not raw_path or "\x00" in raw_path or ".." in Path(raw_path).parts:
        raise ValueError(f"Invalid or unsafe {label} path.")
    return Path(raw_path)


def _page_sort_key(file_path: Path) -> tuple[int, str]:
    match = PAGE_FILE_RE.match(file_path.name)
    return (int(match.group(1)) if match else 0, file_path.name)


def load_book_pages(book_dir: Path) -> list[Any]:
    """Load and losslessly decode all pages/page_*.json files sorted by page number."""
    pages_dir = book_dir / "pages"
    if not pages_dir.is_dir():
        raise FileNotFoundError(f"Missing pages directory: {pages_dir}")
    page_files = sorted(pages_dir.glob("page_*.json"), key=_page_sort_key)
    if not page_files:
        raise FileNotFoundError(f"No page JSON files found in: {pages_dir}")
    return [page_codec.decode_page(json.loads(page_file.read_text(encoding="utf-8"))) for page_file in page_files]


def _load_book_assets(book_dir: Path, pages: Sequence[Any]) -> dict[str, bytes]:
    assets_dir = book_dir / "assets"
    if not assets_dir.is_dir():
        return {}
    loaded: dict[str, bytes] = {}
    for asset_name in sorted({asset.file for page_obj in pages for asset in page_obj.assets}):
        if "/" in asset_name or "\\" in asset_name or ".." in asset_name:
            continue
        asset_path = assets_dir / asset_name
        if asset_path.is_file() and not asset_path.is_symlink():
            loaded[asset_name] = asset_path.read_bytes()
    return loaded


def _write_html_document(out_path: Path, title: str, chunks: Sequence[str], page_numbers: Sequence[int], page_breaks: bool, css_text: str) -> None:
    header = f'<html lang="ar" dir="rtl"><head><meta charset="utf-8"><title>{escape(title)}</title><style>{css_text}</style></head><body>'
    if page_breaks:
        body = "".join(f'<div class="page-marker" data-page="{pnum}">صفحة {pnum}</div>\n{chunk}' for pnum, chunk in zip(page_numbers, chunks))
    else:
        body = "<hr/>".join(chunks)
    out_path.write_text(header + body + "</body></html>", encoding="utf-8")


def _export_rich_formats(out_dir: Path, book_dir: Path, title: str, requested: set[str], pages: Sequence[Any], page_breaks: bool) -> list[dict[str, str]]:
    from waraqa.book.epub import write_epub
    from waraqa.book.export import write_docx, write_markdown
    from waraqa.book.render import CSS, BookRenderer
    from waraqa.book.toc import table_of_contents

    page_numbers = [p.page_number if p.page_number is not None else idx for idx, p in enumerate(pages, 1)]
    renderer = BookRenderer(page_breaks=page_breaks)
    chunks = renderer.render(pages)
    toc = table_of_contents(renderer.headings, len(chunks))
    exported: list[dict[str, str]] = []
    if "html" in requested:
        _write_html_document(out_dir / "book.html", title, chunks, page_numbers, page_breaks, CSS)
        exported.append({"format": "html", "path": str(out_dir / "book.html")})
    if "md" in requested:
        write_markdown(out_dir / "book.md", chunks, toc, title, page_breaks=page_breaks, page_numbers=page_numbers)
        exported.append({"format": "md", "path": str(out_dir / "book.md")})
    if "docx" in requested:
        write_docx(out_dir / "book.docx", chunks, toc, title, book_dir, page_breaks=page_breaks, page_numbers=page_numbers)
        exported.append({"format": "docx", "path": str(out_dir / "book.docx")})
    if "epub" in requested:
        write_epub(out_dir / "book.epub", title, chunks, toc, _load_book_assets(book_dir, pages))
        exported.append({"format": "epub", "path": str(out_dir / "book.epub")})
    return exported


def _export_plain_formats(out_dir: Path, requested: set[str], pages: Sequence[Any], config: Mapping[str, Any]) -> list[dict[str, str]]:
    from waraqa.book.export import write_jsonl, write_text

    exported: list[dict[str, str]] = []
    if "txt" in requested:
        write_text(out_dir / "book.txt", pages, page_separator=str(config.get("pageSeparator", DEFAULT_PAGE_SEPARATOR)))
        exported.append({"format": "txt", "path": str(out_dir / "book.txt")})
    if "jsonl" in requested:
        write_jsonl(out_dir / "book.jsonl", pages)
        exported.append({"format": "jsonl", "path": str(out_dir / "book.jsonl")})
    return exported


def export_book_files(book_dir: str, out_dir: str, title: str, formats: Sequence[str], config: Mapping[str, Any], render_page_cb: Any = None) -> list[dict[str, str]]:
    """Reconstruct pages, run fix_book(), and emit every requested book export format."""
    if not shim_loader.is_initialized():
        raise RuntimeError("Shim loader must be initialized before exporting books.")
    book_path, out_path = _validate_directory_path(book_dir, "book_dir"), _validate_directory_path(out_dir, "out_dir")
    requested = {str(fmt).strip().lower() for fmt in formats}
    unknown = requested - SUPPORTED_FORMATS
    if not requested or unknown:
        raise ValueError(f"Unsupported export formats: {sorted(unknown)}")
    out_path.mkdir(parents=True, exist_ok=True)
    pages = load_book_pages(book_path)
    from waraqa.book.book_rules import fix_book
    fix_book(pages)
    exported = _export_plain_formats(out_path, requested, pages, config)
    if requested & RICH_FORMATS:
        exported.extend(_export_rich_formats(out_path, book_path, title, requested, pages, bool(config.get("pageBreaks", False))))
    if "searchable_pdf" in requested:
        pdf_path = streaming_pdf_writer.write_streaming_searchable_pdf(pages, out_path / "searchable.pdf", str(config.get("arabicFontPath", "")), render_page_cb)
        exported.append({"format": "searchable_pdf", "path": str(pdf_path)})
    return exported
