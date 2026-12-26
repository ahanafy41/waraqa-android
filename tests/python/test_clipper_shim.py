"""Unit tests for bridge.clipper_shim polygon offset implementation."""

from __future__ import annotations

import math
import sys
import unittest
from pathlib import Path
from PIL import Image, ImageDraw

PYTHON_SRC = Path(__file__).resolve().parents[2] / "app" / "src" / "main" / "python"
if str(PYTHON_SRC) not in sys.path:
    sys.path.insert(0, str(PYTHON_SRC))
try:
    import pyclipper as real_pyclipper
    HAS_REAL_PYCLIPPER = hasattr(real_pyclipper, "PyclipperOffset")
except ImportError:
    real_pyclipper = None
    HAS_REAL_PYCLIPPER = False
from bridge import clipper_shim  # noqa: E402

MIN_IOU = 0.98
ARC_REF_STEPS = 24
TEST_ANGLES = (0, 15, 30, 45, 90, 135, 180, 225, 270, 315, 360)


def _rotated_rect(cx: float, cy: float, w: float, h: float, deg: float, cw: bool = False):
    rad = math.radians(deg)
    ca, sa = math.cos(rad), math.sin(rad)
    corners = [(-w * 0.5, -h * 0.5), (w * 0.5, -h * 0.5), (w * 0.5, h * 0.5), (-w * 0.5, h * 0.5)]
    pts = [[cx + x * ca - y * sa, cy + x * sa + y * ca] for x, y in corners]
    return list(reversed(pts)) if cw else pts


def _polygon_iou(poly_a: list[list[float]], poly_b: list[list[float]]) -> float:
    all_pts = poly_a + poly_b
    if len(poly_a) < 3 or len(poly_b) < 3:
        return 0.0
    min_x = math.floor(min(pt[0] for pt in all_pts)) - 2
    min_y = math.floor(min(pt[1] for pt in all_pts)) - 2
    width = math.ceil(max(pt[0] for pt in all_pts)) - min_x + 3
    height = math.ceil(max(pt[1] for pt in all_pts)) - min_y + 3
    mask_a, mask_b = Image.new("1", (width, height), 0), Image.new("1", (width, height), 0)
    ImageDraw.Draw(mask_a).polygon([(pt[0] - min_x, pt[1] - min_y) for pt in poly_a], fill=1)
    ImageDraw.Draw(mask_b).polygon([(pt[0] - min_x, pt[1] - min_y) for pt in poly_b], fill=1)
    bytes_a, bytes_b = mask_a.tobytes(), mask_b.tobytes()
    inter = sum((a & b).bit_count() for a, b in zip(bytes_a, bytes_b))
    union = sum((a | b).bit_count() for a, b in zip(bytes_a, bytes_b))
    return inter / union if union > 0 else 0.0


def _ref_round_rect(cx: float, cy: float, w: float, h: float, deg: float, delta: float):
    rad = math.radians(deg)
    ca, sa = math.cos(rad), math.sin(rad)
    hw, hh = w * 0.5, h * 0.5
    centers = [(-hw, -hh, math.pi), (hw, -hh, -0.5 * math.pi), (hw, hh, 0.0), (-hw, hh, 0.5 * math.pi)]
    pts: list[list[float]] = []
    for ox, oy, start in centers:
        for step in range(ARC_REF_STEPS + 1):
            ang = start + (0.5 * math.pi * step / ARC_REF_STEPS)
            lx, ly = ox + delta * math.cos(ang), oy + delta * math.sin(ang)
            pts.append([cx + lx * ca - ly * sa, cy + lx * sa + ly * ca])
    return pts


class ClipperShimTests(unittest.TestCase):
    def test_rotated_rectangles_iou_all_angles(self) -> None:
        for width, height, ratio in ((180.0, 24.0, 1.5), (240.0, 8.0, 1.5), (80.0, 40.0, 1.5)):
            dist = (width * height) * ratio / (2.0 * (width + height))
            for angle in TEST_ANGLES:
                offset = clipper_shim.PyclipperOffset()
                offset.AddPath(_rotated_rect(300.0, 200.0, width, height, angle), clipper_shim.JT_ROUND, clipper_shim.ET_CLOSEDPOLYGON)
                ref = _ref_round_rect(300.0, 200.0, width, height, angle, dist)
                self.assertGreaterEqual(_polygon_iou(offset.Execute(dist)[0], ref), MIN_IOU)

    def test_cw_and_ccw_winding_consistency(self) -> None:
        for angle in (0, 33, 127, 245):
            off_ccw = clipper_shim.PyclipperOffset()
            off_ccw.AddPath(_rotated_rect(120.0, 90.0, 160.0, 22.0, angle, cw=False), clipper_shim.JT_ROUND, clipper_shim.ET_CLOSEDPOLYGON)
            off_cw = clipper_shim.PyclipperOffset()
            off_cw.AddPath(_rotated_rect(120.0, 90.0, 160.0, 22.0, angle, cw=True), clipper_shim.JT_ROUND, clipper_shim.ET_CLOSEDPOLYGON)
            self.assertGreaterEqual(_polygon_iou(off_ccw.Execute(12.0)[0], off_cw.Execute(12.0)[0]), 0.99)

    def test_degenerate_and_zero_perimeter_guards(self) -> None:
        for bad in ([[5.0, 5.0]] * 4, [[0.0, 0.0], [40.0, 0.0], [40.0, 0.0], [0.0, 0.0]]):
            offset = clipper_shim.PyclipperOffset()
            offset.AddPath(bad, clipper_shim.JT_ROUND, clipper_shim.ET_CLOSEDPOLYGON)
            result = offset.Execute(10.0)
            self.assertEqual((len(result), len(result[0])), (1, 4))
        self.assertEqual(clipper_shim.PyclipperOffset().Execute(5.0), [])

    def test_duplicate_vertex_and_ctor_kwargs(self) -> None:
        clean = _rotated_rect(200.0, 150.0, 140.0, 24.0, 35.0)
        dup_mid = [clean[0], clean[1], clean[1], clean[2], clean[3]]
        dup_wrap = clean + [clean[0]]
        base_off = clipper_shim.PyclipperOffset(miter_limit=2.0, arc_tolerance=0.25)
        base_off.AddPath(clean, clipper_shim.JT_ROUND, clipper_shim.ET_CLOSEDPOLYGON)
        base_poly = base_off.Execute(12.0)[0]
        for poly in (dup_mid, dup_wrap):
            dup_off = clipper_shim.PyclipperOffset(2.0, 0.25)
            dup_off.AddPath(poly, clipper_shim.JT_ROUND, clipper_shim.ET_CLOSEDPOLYGON)
            self.assertGreaterEqual(_polygon_iou(dup_off.Execute(12.0)[0], base_poly), 0.999)

    @unittest.skipUnless(HAS_REAL_PYCLIPPER, "pyclipper not installed locally")
    def test_live_pyclipper_parity(self) -> None:
        dist = (180.0 * 26.0) * 1.5 / (2.0 * (180.0 + 26.0))
        for angle in (0, 25, 45, 90, 150, 270):
            rect = [[int(round(x)), int(round(y))] for x, y in _rotated_rect(400.0, 300.0, 180.0, 26.0, angle)]
            shim_off = clipper_shim.PyclipperOffset()
            shim_off.AddPath(rect, clipper_shim.JT_ROUND, clipper_shim.ET_CLOSEDPOLYGON)
            real_off = real_pyclipper.PyclipperOffset()
            real_off.AddPath(rect, real_pyclipper.JT_ROUND, real_pyclipper.ET_CLOSEDPOLYGON)
            shim_poly, real_poly = shim_off.Execute(dist)[0], real_off.Execute(dist)[0]
            self.assertGreaterEqual(_polygon_iou(shim_poly, real_poly), 0.97)
            s_xs, s_ys = [p[0] for p in shim_poly], [p[1] for p in shim_poly]
            r_xs, r_ys = [p[0] for p in real_poly], [p[1] for p in real_poly]
            sx0, sy0, sx1, sy1 = min(s_xs), min(s_ys), max(s_xs), max(s_ys)
            rx0, ry0, rx1, ry1 = min(r_xs), min(r_ys), max(r_xs), max(r_ys)
            iw, ih = max(0.0, min(sx1, rx1) - max(sx0, rx0)), max(0.0, min(sy1, ry1) - max(sy0, ry0))
            inter = iw * ih
            union = (sx1 - sx0) * (sy1 - sy0) + (rx1 - rx0) * (ry1 - ry0) - inter
            self.assertGreaterEqual(inter / union, 0.975)
