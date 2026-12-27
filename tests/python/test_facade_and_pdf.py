"""Unit tests for page_codec, streaming PDF writer, book_exporter, and waraqa_facade."""

from __future__ import annotations

import importlib.util
import json
from pathlib import Path
import struct
import sys
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch
import zlib
from PIL import Image
from pypdf import PdfReader
REPO_ROOT = Path(__file__).resolve().parents[2]
PYTHON_SRC = REPO_ROOT / "app" / "src" / "main" / "python"
FONT_ASSET = REPO_ROOT / "app" / "src" / "main" / "assets" / "fonts" / "NotoNaskhArabic-Regular.ttf"
if str(PYTHON_SRC) not in sys.path:
    sys.path.insert(0, str(PYTHON_SRC))
HAS_FONTTOOLS = importlib.util.find_spec("fontTools") is not None
HAS_CV2 = importlib.util.find_spec("cv2") is not None
SAMPLE_ARABIC_P1, SAMPLE_ARABIC_P2 = "بسم الله الرحمن الرحيم", "الحمد لله رب العالمين"
def _make_sample_page_dict() -> dict:
    roles = [
        ("heading", "عنوان الكتاب"), ("matn", "نص المتن"), ("sharh", "نص الشرح"), ("body", "فقرة عادية"),
        ("footnote", "نص الهامش"), ("marginalia", "نص الحاشية"), ("poetry", "الشطر الأول"), ("poetry", "الشطر الثاني"),
        ("table", "خلية جدول"), ("caption", "وصف شكل"), ("code", "x = 1"), ("header", "ترويسة الصفحة"), ("pagenum", "12"),
    ]
    lines = [{"box": [10, idx * 40, 500, idx * 40 + 30], "text": txt, "visual": txt[::-1], "role": role, "start": True, "reader": "waraqa"} for idx, (role, txt) in enumerate(roles)]
    return {"schema_version": 1, "name": "p0003", "width": 1000, "height": 1400, "lines": lines, "order": list(range(len(lines))), "pairs": [[6, 7]], "assets": [], "entries": [], "rotation": 0, "source_name": "sample.pdf", "image_path": None, "source": None}
def _write_bomb_png(target_path: Path, width: int, height: int) -> None:
    def _chunk(tag: bytes, payload: bytes) -> bytes:
        return struct.pack(">I", len(payload)) + tag + payload + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    target_path.write_bytes(b"\x89PNG\r\n\x1a\n" + _chunk(b"IHDR", ihdr) + _chunk(b"IDAT", zlib.compress(b"\x00")) + _chunk(b"IEND", b""))
def _make_config(models_dir: Path, **overrides) -> str:
    payload = {
        "modelsDir": str(models_dir), "recognizerFile": "v1.onnx", "useLayout": True, "useTables": False,
        "useCouplets": True, "noEnglish": True, "pageBreaks": False, "pageSeparator": "--- ص {page} ---",
        "fullPage": False, "noCrop": False, "noSplit": False, "customModelPath": None, "customLayoutPath": None, "arabicFontPath": str(FONT_ASSET),
    }
    payload.update(overrides)
    return json.dumps(payload, ensure_ascii=False)
class _CallbackHost:
    def __init__(self, paths_by_page: dict[int, Path]) -> None:
        self._paths = paths_by_page
    def renderPageToJpeg(self, page_number: int) -> str:
        return str(self._paths[page_number])
class FacadeAndPdfTests(unittest.TestCase):
    def test_page_codec_lossless_roundtrip_and_role_mapping(self) -> None:
        from bridge import page_codec
        sample_page = _make_sample_page_dict()
        encoded = page_codec.encode_page(sample_page, page_number=3)
        self.assertEqual((encoded["ok"], encoded["pageNumber"], encoded["width"], encoded["height"]), (True, 3, 1000, 1400))
        self.assertEqual(json.loads(json.dumps(encoded["upstreamPage"])), sample_page)
        by_role = {blk["rawRole"]: blk for blk in encoded["uiBlocks"]}
        expected = {"HEADING": ("عنوان", False), "MATN": ("متن", False), "SHARH": ("شرح", False), "BODY": (None, False), "FOOTNOTE": ("هامش", False), "MARGINALIA": ("حاشية", False), "VERSE": ("بيت شعر", False), "TABLE": ("جدول", False), "CAPTION": ("تعليق", False), "CODE": ("كود", False), "HEADER": ("ترويسة", True), "PAGE_NUMBER": ("رقم صفحة", True)}
        for raw_role, (role_ar, is_running) in expected.items():
            self.assertEqual((by_role[raw_role]["roleAr"], by_role[raw_role]["isRunningHeader"]), (role_ar, is_running))
        self.assertEqual(by_role["VERSE"]["lines"], ["الشطر الأول", "الشطر الثاني"])
    def test_streaming_pdf_extracts_arabic_and_deletes_temp_jpegs(self) -> None:
        from bridge import pdf_arabic_font, streaming_pdf_writer
        with tempfile.TemporaryDirectory() as work_str:
            work_dir = Path(work_str)
            jpegs = {idx: work_dir / f"p{idx}.jpg" for idx in (1, 2)}
            for jpeg_path in jpegs.values():
                Image.new("RGB", (400, 600), color=(245, 245, 245)).save(jpeg_path, format="JPEG")
            pages = [{"width": 400, "height": 600, "order": [0], "lines": [{"box": [20, 40, 380, 90], "text": SAMPLE_ARABIC_P1, "visual": SAMPLE_ARABIC_P1[::-1]}]}, {"width": 400, "height": 600, "order": [0], "lines": [{"box": [20, 40, 380, 90], "text": SAMPLE_ARABIC_P2, "visual": SAMPLE_ARABIC_P2[::-1]}]}]
            out_pdf = work_dir / "searchable.pdf"
            streaming_pdf_writer.write_streaming_searchable_pdf(pages, out_pdf, str(FONT_ASSET), _CallbackHost(jpegs), font_embedder=pdf_arabic_font.embed_fallback_font)
            self.assertTrue(out_pdf.is_file() and all(not path.exists() for path in jpegs.values()))
            reader = PdfReader(str(out_pdf))
            self.assertEqual(len(reader.pages), 2)
            self.assertIn(SAMPLE_ARABIC_P1, reader.pages[0].extract_text())
            self.assertIn(SAMPLE_ARABIC_P2, reader.pages[1].extract_text())
            self.assertIn(b"3 Tr", reader.pages[0].get_contents().get_data())
    @unittest.skipUnless(HAS_FONTTOOLS, "fontTools not installed locally")
    def test_fonttools_noto_naskh_arabic_pdf_extraction(self) -> None:
        from bridge import streaming_pdf_writer
        with tempfile.TemporaryDirectory() as work_str:
            work_dir = Path(work_str)
            jpeg_path = work_dir / "p1.jpg"
            Image.new("RGB", (400, 600), color=(250, 250, 250)).save(jpeg_path, format="JPEG")
            pages = [{"width": 400, "height": 600, "order": [0], "lines": [{"box": [20, 40, 380, 90], "text": SAMPLE_ARABIC_P1, "visual": SAMPLE_ARABIC_P1[::-1]}]}]
            out_pdf = work_dir / "noto.pdf"
            streaming_pdf_writer.write_streaming_searchable_pdf(pages, out_pdf, str(FONT_ASSET), _CallbackHost({1: jpeg_path}))
            self.assertFalse(jpeg_path.exists())
            self.assertIn(SAMPLE_ARABIC_P1, PdfReader(str(out_pdf)).pages[0].extract_text())
    def test_facade_error_envelopes_and_unified_single_image(self) -> None:
        from bridge import waraqa_facade
        with tempfile.TemporaryDirectory() as work_str:
            work_dir = Path(work_str)
            models_dir = work_dir / "models"
            models_dir.mkdir()
            bomb_png, ok_img = work_dir / "bomb.png", work_dir / "ok.png"
            _write_bomb_png(bomb_png, width=10000, height=5000)
            Image.new("RGB", (200, 80), color=(255, 255, 255)).save(ok_img)
            self.assertEqual(json.loads(waraqa_facade.analyze_page_file(str(bomb_png), 1, "{bad"))["errorCode"], "INVALID_CONFIG")
            self.assertEqual(json.loads(waraqa_facade.analyze_page_file(str(bomb_png), 1, _make_config(models_dir)))["errorCode"], "CORRUPT_IMAGE")
            self.assertEqual(json.loads(waraqa_facade.read_single_image(str(ok_img), _make_config(models_dir)))["errorCode"], "MODEL_MISSING")
            with patch.object(waraqa_facade, "_run_line_reader", return_value=(SAMPLE_ARABIC_P1, SAMPLE_ARABIC_P1[::-1])):
                with patch.object(waraqa_facade, "_assert_models_ready"):
                    single = json.loads(waraqa_facade.read_single_image(str(ok_img), _make_config(models_dir, fullPage=False)))
            self.assertEqual((single["ok"], single["pageNumber"], single["uiBlocks"][0]["lines"]), (True, 1, [SAMPLE_ARABIC_P1]))
    def test_load_safe_image_returns_grayscale(self) -> None:
        from bridge import waraqa_facade
        with tempfile.TemporaryDirectory() as work_str:
            rgb_path, rgba_path = Path(work_str) / "rgb.png", Path(work_str) / "rgba.png"
            Image.new("RGB", (40, 20), color=(200, 100, 50)).save(rgb_path)
            Image.new("RGBA", (40, 20), color=(200, 100, 50, 128)).save(rgba_path)
            self.assertEqual(waraqa_facade._load_safe_image(str(rgb_path)).mode, "L")
            self.assertEqual(waraqa_facade._load_safe_image(str(rgba_path)).mode, "L")
    def test_lazy_models_defer_load_and_close_sessions(self) -> None:
        from bridge import lazy_models, waraqa_facade
        events = []
        class _FakeModel:
            def __init__(self, path: str) -> None:
                self.session = SimpleNamespace(close=lambda: events.append("closed"))
                events.append(("init", path))
            def read(self, crop) -> str:
                return f"eng:{crop}"
            def cells(self, gray, box) -> list:
                return [gray, box]
        lazy_eng, lazy_tbl = lazy_models.LazyEnglishReader("/m/english.onnx"), lazy_models.LazyTableModel("/m/tables.onnx")
        lazy_eng.close()
        self.assertEqual(events, [])
        fake_mods = {"waraqa.book.english": SimpleNamespace(EnglishReader=_FakeModel), "waraqa.book.tables": SimpleNamespace(TableModel=_FakeModel)}
        with patch.dict(sys.modules, fake_mods):
            self.assertEqual((lazy_eng.read("c1"), lazy_eng.read("c2")), ("eng:c1", "eng:c2"))
            self.assertEqual(lazy_tbl.cells("g1", [1, 2]), ["g1", [1, 2]])
        waraqa_facade._close_cached_obj(lazy_eng)
        lazy_tbl.close()
        self.assertEqual((events, lazy_eng._delegate, lazy_tbl._delegate), ([("init", "/m/english.onnx"), ("init", "/m/tables.onnx"), "closed", "closed"], None, None))
    @unittest.skipUnless(HAS_CV2, "cv2 not installed locally")
    def test_shim_loader_imports_vendor_waraqa_cleanly(self) -> None:
        from bridge import page_codec, shim_loader
        shim_loader.init(object())
        from waraqa.book import analyze, book_rules, convert, export, page
        restored = page_codec.decode_page(page_codec.encode_page(_make_sample_page_dict(), 1))
        self.assertIsInstance(restored, page.Page)
        self.assertTrue(all(mod is not None for mod in (analyze, book_rules, convert, export)))
