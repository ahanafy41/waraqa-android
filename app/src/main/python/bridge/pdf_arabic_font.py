"""Arabic TrueType CIDFontType2 subsetting and PDF /ToUnicode CMap builder."""

from __future__ import annotations

from collections.abc import Iterable, Sequence
from dataclasses import dataclass
import io
from pathlib import Path
import struct

from bridge.pdf_stream_core import PdfStreamWriter

PDF_FONT_KEY, DEFAULT_ADVANCE_WIDTH = "F1", 500
MAX_CIDS, MAX_BFCHAR_BLOCK, FONT_BASE_NAME = 65534, 100, "WaraqaArabic"

@dataclass(frozen=True)
class PdfFontHandle:
    type0_obj_id: int
    font_key: str
    cid_map: dict[str, int]
    widths_1000: dict[str, int]
    def encode_text(self, text: str) -> str:
        space_cid = self.cid_map.get(" ", 1)
        return "".join(f"{self.cid_map.get(ch, space_cid):04X}" for ch in text)
    def measure_em(self, text: str) -> float:
        return sum(self.widths_1000.get(ch, DEFAULT_ADVANCE_WIDTH) for ch in text) / 1000.0

@dataclass(frozen=True)
class ArabicFontSpec:
    ttf_bytes: bytes
    ordered_chars: list[str]
    cid_to_gid: list[int]
    widths: list[int]
    bbox: tuple[int, int, int, int]
    ascent: int
    descent: int
    font_name: str = FONT_BASE_NAME

def collect_unique_chars(texts: Iterable[str]) -> list[str]:
    seen, ordered = {" "}, [" "]
    for text in texts:
        for ch in text:
            if ch not in seen and ord(ch) >= 32 and len(ordered) < MAX_CIDS:
                seen.add(ch)
                ordered.append(ch)
    return ordered

def build_tounicode_cmap(ordered_chars: Sequence[str]) -> bytes:
    entries = [f"<{cid:04X}> <{ch.encode('utf-16-be').hex().upper()}>" for cid, ch in enumerate(ordered_chars, 1)]
    blocks = [f"{len(chunk)} beginbfchar\n" + "\n".join(chunk) + "\nendbfchar" for start in range(0, len(entries), MAX_BFCHAR_BLOCK) for chunk in (entries[start : start + MAX_BFCHAR_BLOCK],)]
    return (
        "/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n"
        "/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n"
        "/CMapName /WaraqaArabic-UCS def\n/CMapType 2 def\n"
        "1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n"
        + "\n".join(blocks) + "\nendcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n"
    ).encode("ascii")

def write_cid_font_to_pdf(writer: PdfStreamWriter, spec: ArabicFontSpec) -> PdfFontHandle:
    """Write Type0 + CIDFontType2 + FontDescriptor + /ToUnicode objects to PDF."""
    font_file_id = writer.add_stream(f"/Length1 {len(spec.ttf_bytes)}".encode("ascii"), spec.ttf_bytes, compress=True)
    cid_gid_id = writer.add_stream(b"", struct.pack(f">{len(spec.cid_to_gid) + 1}H", 0, *spec.cid_to_gid), compress=True)
    tounicode_id = writer.add_stream(b"", build_tounicode_cmap(spec.ordered_chars), compress=True)
    x0, y0, x1, y1 = spec.bbox
    descriptor_id = writer.add_object(
        f"<< /Type /FontDescriptor /FontName /{spec.font_name} /Flags 4 /FontBBox [{x0} {y0} {x1} {y1}] "
        f"/ItalicAngle 0 /Ascent {spec.ascent} /Descent {spec.descent} /CapHeight {spec.ascent} "
        f"/StemV 80 /FontFile2 {font_file_id} 0 R >>".encode("ascii")
    )
    widths_str = " ".join(str(width) for width in spec.widths)
    descendant_id = writer.add_object(
        f"<< /Type /Font /Subtype /CIDFontType2 /BaseFont /{spec.font_name} "
        f"/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> "
        f"/FontDescriptor {descriptor_id} 0 R /CIDToGIDMap {cid_gid_id} 0 R /DW {DEFAULT_ADVANCE_WIDTH} /W [1 [{widths_str}]] >>".encode("ascii")
    )
    type0_id = writer.add_object(
        f"<< /Type /Font /Subtype /Type0 /BaseFont /{spec.font_name} /Encoding /Identity-H "
        f"/DescendantFonts [{descendant_id} 0 R] /ToUnicode {tounicode_id} 0 R >>".encode("ascii")
    )
    return PdfFontHandle(type0_id, PDF_FONT_KEY, {ch: cid for cid, ch in enumerate(spec.ordered_chars, 1)}, dict(zip(spec.ordered_chars, spec.widths)))

def _ttf_checksum(raw_bytes: bytes) -> int:
    padded = raw_bytes + b"\x00" * ((4 - len(raw_bytes) % 4) % 4)
    return sum(struct.unpack(f">{len(padded) // 4}I", padded)) & 0xFFFFFFFF

def _build_minimal_ttf() -> bytes:
    glyf = struct.pack(">hhhhhHH", 1, 0, 0, 500, 800, 3, 0) + bytes([0x31, 0x21, 0x11, 0x21]) + struct.pack(">hhh", 500, -500, 800)
    tables = sorted([
        (b"cmap", struct.pack(">HHHHI", 0, 1, 3, 1, 12) + struct.pack(">HHHHHHHHHHHHHHHH", 4, 32, 0, 4, 4, 1, 0, 0x0020, 0xFFFF, 0, 0x0020, 0xFFFF, (-0x001F) & 0xFFFF, 1, 0, 0)),
        (b"glyf", glyf), (b"loca", struct.pack(">HHH", 0, 0, len(glyf) // 2)),
        (b"head", struct.pack(">IIIIHHqqhhhhHHhhh", 0x00010000, 0x00010000, 0, 0x5F0F3CF5, 0x000B, 1000, 0, 0, 0, 0, 500, 800, 0, 8, 2, 0, 0)),
        (b"hhea", struct.pack(">IhhhHhhhhhhhhhhhH", 0x00010000, 800, -200, 0, 500, 0, 0, 500, 1, 0, 0, 0, 0, 0, 0, 0, 2)),
        (b"hmtx", struct.pack(">HhHh", 500, 0, 500, 0)), (b"maxp", struct.pack(">IH13H", 0x00010000, 2, 4, 1, 0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0)),
        (b"post", struct.pack(">IihhIIIII", 0x00030000, 0, -100, 50, 0, 0, 0, 0, 0)),
    ])
    offset, records, chunks, head_off = 12 + len(tables) * 16, [], [], 0
    for tag, body in tables:
        if tag == b"head":
            head_off = offset
        padded = body + b"\x00" * ((4 - len(body) % 4) % 4)
        records.append(struct.pack(">4sIII", tag, _ttf_checksum(body), offset, len(body)))
        chunks.append(padded)
        offset += len(padded)
    buf = bytearray(struct.pack(">IHHHH", 0x00010000, len(tables), 128, 3, 0) + b"".join(records) + b"".join(chunks))
    struct.pack_into(">I", buf, head_off + 8, (0xB1B0AFBA - _ttf_checksum(bytes(buf))) & 0xFFFFFFFF)
    return bytes(buf)

def embed_fallback_font(writer: PdfStreamWriter, _ttf_path: str, texts: Iterable[str]) -> PdfFontHandle:
    ordered = collect_unique_chars(texts)
    spec = ArabicFontSpec(_build_minimal_ttf(), ordered, [1] * len(ordered), [DEFAULT_ADVANCE_WIDTH] * len(ordered), (0, -200, 500, 800), 800, -200)
    return write_cid_font_to_pdf(writer, spec)

def _subset_with_fonttools(ttf_path: str, ordered_chars: Sequence[str]) -> ArabicFontSpec:
    from fontTools.subset import Options, Subsetter
    from fontTools.ttLib import TTFont
    font_path = Path(ttf_path)
    if not font_path.is_file():
        raise FileNotFoundError(f"Arabic TTF font not found: {ttf_path}")
    tt_font = TTFont(str(font_path))
    try:
        subsetter = Subsetter(options=Options(hinting=False, notdef_outline=True))
        subsetter.populate(unicodes=[ord(ch) for ch in ordered_chars])
        subsetter.subset(tt_font)
        buffer = io.BytesIO()
        tt_font.save(buffer)
        upem, cmap, hmtx = max(1, int(tt_font["head"].unitsPerEm)), tt_font.getBestCmap() or {}, tt_font["hmtx"].metrics
        cid_to_gid = [tt_font.getGlyphID(cmap[ord(ch)]) if ord(ch) in cmap else 0 for ch in ordered_chars]
        widths = [max(1, round((hmtx[cmap[ord(ch)]][0] if ord(ch) in cmap and cmap[ord(ch)] in hmtx else DEFAULT_ADVANCE_WIDTH) * 1000.0 / upem)) for ch in ordered_chars]
        head, hhea, scale = tt_font["head"], tt_font["hhea"], 1000.0 / upem
        bbox = (round(head.xMin * scale), round(head.yMin * scale), round(head.xMax * scale), round(head.yMax * scale))
        return ArabicFontSpec(buffer.getvalue(), list(ordered_chars), cid_to_gid, widths, bbox, round(hhea.ascent * scale), round(hhea.descent * scale))
    finally:
        tt_font.close()

def embed_arabic_font(writer: PdfStreamWriter, ttf_path: str, texts: Iterable[str]) -> PdfFontHandle:
    return write_cid_font_to_pdf(writer, _subset_with_fonttools(ttf_path, collect_unique_chars(texts)))
