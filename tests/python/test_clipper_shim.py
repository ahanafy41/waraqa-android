"""Unit tests for bridge.clipper_shim polygon offset implementation."""

from __future__ import annotations

import math
import sys
import unittest
from pathlib import Path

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


def _signed_area(pts: list[list[float]]) -> float:
    n = len(pts)
    return 0.5 * sum(pts[i][0] * pts[(i + 1) % n][1] - pts[(i + 1) % n][0] * pts[i][1] for i in range(n))


def _clip_edge(subject: list[list[float]], a: list[float], b: list[float]) -> list[list[float]]:
    if not subject:
        return []
    ex, ey = b[0] - a[0], b[1] - a[1]
    clipped: list[list[float]] = []
    prev = subject[-1]
    prev_in = (ex * (prev[1] - a[1]) - ey * (prev[0] - a[0])) >= -1e-9
    for curr in subject:
        curr_in = (ex * (curr[1] - a[1]) - ey * (curr[0] - a[0])) >= -1e-9
        if curr_in != prev_in:
            dx, dy = curr[0] - prev[0], curr[1] - prev[1]
            denom = dx * ey - dy * ex
            t = 1.0 if abs(denom) < 1e-12 else ((a[0] - prev[0]) * ey - (a[1] - prev[1]) * ex) / denom
            clipped.append([prev[0] + t * dx, prev[1] + t * dy])
        if curr_in:
            clipped.append(curr)
        prev, prev_in = curr, curr_in
    return clipped


def _convex_iou(poly_a: list[list[float]], poly_b: list[list[float]]) -> float:
    ccw_a = poly_a if _signed_area(poly_a) >= 0 else list(reversed(poly_a))
    ccw_b = poly_b if _signed_area(poly_b) >= 0 else list(reversed(poly_b))
    inter = list(ccw_a)
    for idx in range(len(ccw_b)):
        inter = _clip_edge(inter, ccw_b[idx], ccw_b[(idx + 1) % len(ccw_b)])
    inter_area = abs(_signed_area(inter)) if len(inter) >= 3 else 0.0
    union_area = abs(_signed_area(ccw_a)) + abs(_signed_area(ccw_b)) - inter_area
    return inter_area / union_area if union_area > 0 else 0.0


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
                self.assertGreaterEqual(_convex_iou(offset.Execute(dist)[0], ref), MIN_IOU)

    def test_cw_and_ccw_winding_consistency(self) -> None:
        for angle in (0, 33, 127, 245):
            off_ccw = clipper_shim.PyclipperOffset()
            off_ccw.AddPath(_rotated_rect(120.0, 90.0, 160.0, 22.0, angle, cw=False), clipper_shim.JT_ROUND, clipper_shim.ET_CLOSEDPOLYGON)
            off_cw = clipper_shim.PyclipperOffset()
            off_cw.AddPath(_rotated_rect(120.0, 90.0, 160.0, 22.0, angle, cw=True), clipper_shim.JT_ROUND, clipper_shim.ET_CLOSEDPOLYGON)
            self.assertGreaterEqual(_convex_iou(off_ccw.Execute(12.0)[0], off_cw.Execute(12.0)[0]), 0.999)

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
            self.assertGreaterEqual(_convex_iou(dup_off.Execute(12.0)[0], base_poly), 0.9999)

    @unittest.skipUnless(HAS_REAL_PYCLIPPER, "pyclipper not installed locally")
    def test_live_pyclipper_parity(self) -> None:
        dist = (180.0 * 26.0) * 1.5 / (2.0 * (180.0 + 26.0))
        for angle in (0, 25, 45, 90, 150, 270):
            rect = _rotated_rect(400.0, 300.0, 180.0, 26.0, angle)
            shim_off = clipper_shim.PyclipperOffset()
            shim_off.AddPath(rect, clipper_shim.JT_ROUND, clipper_shim.ET_CLOSEDPOLYGON)
            real_off = real_pyclipper.PyclipperOffset()
            real_off.AddPath(rect, real_pyclipper.JT_ROUND, real_pyclipper.ET_CLOSEDPOLYGON)
            self.assertGreaterEqual(_convex_iou(shim_off.Execute(dist)[0], real_off.Execute(dist)[0]), MIN_IOU)
