"""Pure-Python pyclipper offset shim for Waraqa text-line unclipping on Android."""

from __future__ import annotations

import math

JT_SQUARE, JT_ROUND, JT_MITER, ET_CLOSEDPOLYGON = 0, 1, 2, 0
MIN_PERIMETER, MIN_AREA_TWICE, MIN_EDGE_LEN, MIN_MITER_DENOM = 1e-6, 1e-6, 1e-9, 1e-6
ARC_STEPS, TWO_PI = 8, 2.0 * math.pi


def _signed_area_twice(points: list[list[float]]) -> float:
    count = len(points)
    return sum(points[i][0] * points[(i + 1) % count][1] - points[(i + 1) % count][0] * points[i][1] for i in range(count))


def _outward_normals(points: list[list[float]]) -> list[tuple[float, float]] | None:
    count = len(points)
    perimeter = 0.0
    normals: list[tuple[float, float]] = []
    for idx in range(count):
        x0, y0 = points[idx]
        x1, y1 = points[(idx + 1) % count]
        dx, dy = x1 - x0, y1 - y0
        edge_len = math.hypot(dx, dy)
        if edge_len <= MIN_EDGE_LEN:
            return None
        perimeter += edge_len
        normals.append((dy / edge_len, -dx / edge_len))
    return None if perimeter <= MIN_PERIMETER else normals


def _miter_vertex(vertex: list[float], prev_n: tuple[float, float], curr_n: tuple[float, float], delta: float) -> list[float]:
    denom = 1.0 + prev_n[0] * curr_n[0] + prev_n[1] * curr_n[1]
    if denom <= MIN_MITER_DENOM:
        return [vertex[0] + delta * curr_n[0], vertex[1] + delta * curr_n[1]]
    scale = delta / denom
    return [vertex[0] + (prev_n[0] + curr_n[0]) * scale, vertex[1] + (prev_n[1] + curr_n[1]) * scale]


def _dedupe_vertices(points: list[list[float]]) -> list[list[float]]:
    unique: list[list[float]] = []
    for pt in points:
        if not unique or math.hypot(pt[0] - unique[-1][0], pt[1] - unique[-1][1]) > MIN_EDGE_LEN:
            unique.append(pt)
    if len(unique) > 1 and math.hypot(unique[0][0] - unique[-1][0], unique[0][1] - unique[-1][1]) <= MIN_EDGE_LEN:
        unique.pop()
    return unique


def _round_corner(vertex: list[float], prev_n: tuple[float, float], curr_n: tuple[float, float], delta: float) -> list[list[float]]:
    start_ang = math.atan2(prev_n[1], prev_n[0])
    sweep = (math.atan2(curr_n[1], curr_n[0]) - start_ang) % TWO_PI
    if sweep <= MIN_PERIMETER or sweep >= math.pi:
        return [_miter_vertex(vertex, prev_n, curr_n, delta)]
    return [[vertex[0] + delta * math.cos(start_ang + sweep * (s / ARC_STEPS)), vertex[1] + delta * math.sin(start_ang + sweep * (s / ARC_STEPS))] for s in range(ARC_STEPS + 1)]


def _offset_polygon(raw_path, delta: float, join_type: int) -> list[list[float]]:
    points = [[float(pt[0]), float(pt[1])] for pt in raw_path]
    clean = _dedupe_vertices(points)
    if len(clean) < 3 or delta == 0.0:
        return points
    area_twice = _signed_area_twice(clean)
    if abs(area_twice) <= MIN_AREA_TWICE:
        return points
    ccw_points = list(reversed(clean)) if area_twice < 0.0 else clean
    normals = _outward_normals(ccw_points)
    if normals is None:
        return points
    expanded: list[list[float]] = []
    for idx, vertex in enumerate(ccw_points):
        prev_n, curr_n = normals[idx - 1], normals[idx]
        if join_type == JT_ROUND and delta > 0.0:
            expanded.extend(_round_corner(vertex, prev_n, curr_n, delta))
        else:
            expanded.append(_miter_vertex(vertex, prev_n, curr_n, delta))
    return expanded


class PyclipperOffset:
    def __init__(self, miter_limit: float = 2.0, arc_tolerance: float = 0.25) -> None:
        self.miter_limit, self.arc_tolerance = float(miter_limit), float(arc_tolerance)
        self._entries: list[tuple[list[list[float]], int]] = []
    def AddPath(self, path, join_type: int = JT_ROUND, end_type: int = ET_CLOSEDPOLYGON) -> None:
        self._entries.append(([[float(pt[0]), float(pt[1])] for pt in path], join_type))
    def AddPaths(self, paths, join_type: int = JT_ROUND, end_type: int = ET_CLOSEDPOLYGON) -> None:
        for path in paths:
            self.AddPath(path, join_type, end_type)
    def Clear(self) -> None:
        self._entries.clear()
    def Execute(self, delta: float) -> list[list[list[float]]]:
        return [_offset_polygon(path, float(delta), join_type) for path, join_type in self._entries]
