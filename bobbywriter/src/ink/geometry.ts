export interface Pt { x: number; y: number }
export interface Box { x0: number; y0: number; x1: number; y1: number }

/** Bounding box of a flat [x,y,p, x,y,p, ...] point list. */
export function bboxOf(pts: number[]): Box {
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
  for (let i = 0; i < pts.length; i += 3) {
    const x = pts[i], y = pts[i + 1];
    if (x < x0) x0 = x;
    if (x > x1) x1 = x;
    if (y < y0) y0 = y;
    if (y > y1) y1 = y;
  }
  return { x0, y0, x1, y1 };
}

export const unionBox = (a: Box, b: Box): Box => ({
  x0: Math.min(a.x0, b.x0), y0: Math.min(a.y0, b.y0), x1: Math.max(a.x1, b.x1), y1: Math.max(a.y1, b.y1),
});

export const boxesOverlap = (a: Box, b: Box) => a.x0 <= b.x1 && a.x1 >= b.x0 && a.y0 <= b.y1 && a.y1 >= b.y0;

export function pointInPoly(x: number, y: number, poly: Pt[]): boolean {
  let inside = false;
  for (let i = 0, j = poly.length - 1; i < poly.length; j = i++) {
    const a = poly[i], b = poly[j];
    if (a.y > y !== b.y > y && x < ((b.x - a.x) * (y - a.y)) / (b.y - a.y) + a.x) inside = !inside;
  }
  return inside;
}

export function pathLength(poly: Pt[]): number {
  let l = 0;
  for (let i = 1; i < poly.length; i++) l += Math.hypot(poly[i].x - poly[i - 1].x, poly[i].y - poly[i - 1].y);
  return l;
}

/**
 * Did the user draw a loop? The end must come back near the start and the loop
 * must be big enough (in screen pixels) to be deliberate, not a dot or a tick.
 */
export function isClosedLoop(screenPts: Pt[]): boolean {
  if (screenPts.length < 12) return false;
  const len = pathLength(screenPts);
  if (len < 120) return false;
  const a = screenPts[0], b = screenPts[screenPts.length - 1];
  const gap = Math.hypot(a.x - b.x, a.y - b.y);
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
  for (const p of screenPts) {
    x0 = Math.min(x0, p.x); x1 = Math.max(x1, p.x); y0 = Math.min(y0, p.y); y1 = Math.max(y1, p.y);
  }
  const w = x1 - x0, h = y1 - y0;
  if (Math.min(w, h) < 30) return false;
  return gap < Math.max(len * 0.2, 24) && gap < Math.max(w, h) * 0.5;
}

/** chord / path length: 1 means a perfectly straight line. */
export function straightness(pts: Pt[]): number {
  const len = pathLength(pts);
  if (len === 0) return 0;
  const a = pts[0], b = pts[pts.length - 1];
  return Math.hypot(b.x - a.x, b.y - a.y) / len;
}

export function distToSegment(px: number, py: number, ax: number, ay: number, bx: number, by: number): number {
  const dx = bx - ax, dy = by - ay;
  const l2 = dx * dx + dy * dy;
  let t = l2 ? ((px - ax) * dx + (py - ay) * dy) / l2 : 0;
  t = Math.max(0, Math.min(1, t));
  return Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
}

/** Does a circle at (cx,cy) with radius r touch the stroke polyline? */
export function circleHitsStroke(pts: number[], cx: number, cy: number, r: number): boolean {
  if (pts.length === 3) return Math.hypot(pts[0] - cx, pts[1] - cy) <= r;
  for (let i = 3; i < pts.length; i += 3) {
    if (distToSegment(cx, cy, pts[i - 3], pts[i - 2], pts[i], pts[i + 1]) <= r) return true;
  }
  return false;
}

/** Share of a stroke's points that fall inside the polygon. */
export function shareInside(pts: number[], poly: Pt[]): number {
  let n = 0, inside = 0;
  for (let i = 0; i < pts.length; i += 3, n++) if (pointInPoly(pts[i], pts[i + 1], poly)) inside++;
  return n ? inside / n : 0;
}

/** Ramer-Douglas-Peucker polyline simplification. */
export function simplify(pts: Pt[], eps: number): Pt[] {
  if (pts.length < 3) return pts.slice();
  let max = 0, idx = 0;
  const a = pts[0], b = pts[pts.length - 1];
  for (let i = 1; i < pts.length - 1; i++) {
    const d = distToSegment(pts[i].x, pts[i].y, a.x, a.y, b.x, b.y);
    if (d > max) { max = d; idx = i; }
  }
  if (max <= eps) return [a, b];
  const l = simplify(pts.slice(0, idx + 1), eps);
  const r = simplify(pts.slice(idx), eps);
  return [...l.slice(0, -1), ...r];
}

export type Recognized =
  | { kind: "line"; a: Pt; b: Pt }
  | { kind: "rect" | "ellipse"; box: Box }
  | { kind: "poly"; pts: Pt[] }
  | { kind: "polyline"; pts: Pt[] }
  | null;

/** Mean distance from each point to a polyline. */
function meanDev(pts: Pt[], line: Pt[]): number {
  let sum = 0;
  for (const p of pts) {
    let best = Infinity;
    for (let i = 1; i < line.length; i++) best = Math.min(best, distToSegment(p.x, p.y, line[i - 1].x, line[i - 1].y, line[i].x, line[i].y));
    sum += best;
  }
  return sum / (pts.length || 1);
}

/**
 * Hold at the end of an open stroke: a nearly straight stroke becomes a line,
 * a stroke made of a few straight runs (an L, a zigzag, a hand-drawn arrow)
 * becomes those runs cleaned up. Curvy strokes stay as drawn (null).
 */
export function recognizeOpen(pts: Pt[]): Recognized {
  if (pts.length < 4 || pathLength(pts) < 20) return null;
  if (straightness(pts) > 0.86) return { kind: "line", a: pts[0], b: pts[pts.length - 1] };
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
  for (const p of pts) { x0 = Math.min(x0, p.x); x1 = Math.max(x1, p.x); y0 = Math.min(y0, p.y); y1 = Math.max(y1, p.y); }
  const diag = Math.hypot(x1 - x0, y1 - y0);
  const s = simplify(pts, diag * 0.06);
  if (s.length < 3 || s.length > 6) return null;
  if (meanDev(pts, s) > diag * 0.035) return null;
  return { kind: "polyline", pts: s };
}

/** Guess which clean shape a freehand stroke meant. */
export function recognizeShape(pts: Pt[]): Recognized {
  if (pts.length < 4) return null;
  const len = pathLength(pts);
  if (len < 20) return null;
  if (straightness(pts) > 0.92) return { kind: "line", a: pts[0], b: pts[pts.length - 1] };
  let x0 = Infinity, y0 = Infinity, x1 = -Infinity, y1 = -Infinity;
  for (const p of pts) { x0 = Math.min(x0, p.x); x1 = Math.max(x1, p.x); y0 = Math.min(y0, p.y); y1 = Math.max(y1, p.y); }
  const diag = Math.hypot(x1 - x0, y1 - y0);
  const gap = Math.hypot(pts[0].x - pts[pts.length - 1].x, pts[0].y - pts[pts.length - 1].y);
  if (gap > Math.max(len * 0.22, diag * 0.3)) return null;
  const box = { x0, y0, x1, y1 };
  let s = simplify(pts, diag * 0.07);
  if (s.length > 2 && Math.hypot(s[0].x - s[s.length - 1].x, s[0].y - s[s.length - 1].y) < diag * 0.2) s = s.slice(0, -1);
  if (s.length === 3) return { kind: "poly", pts: [...s, s[0]] };
  if (s.length === 4) {
    const right = s.every((p, i) => {
      const a = s[(i + 3) % 4], c = s[(i + 1) % 4];
      const v1 = { x: a.x - p.x, y: a.y - p.y }, v2 = { x: c.x - p.x, y: c.y - p.y };
      const cos = (v1.x * v2.x + v1.y * v2.y) / (Math.hypot(v1.x, v1.y) * Math.hypot(v2.x, v2.y) || 1);
      return Math.abs(cos) < 0.34;
    });
    const axis = s.every((p, i) => {
      const q = s[(i + 1) % 4];
      const ang = Math.abs(Math.atan2(q.y - p.y, q.x - p.x)) % (Math.PI / 2);
      return ang < 0.25 || ang > Math.PI / 2 - 0.25;
    });
    if (right && axis) return { kind: "rect", box };
    return { kind: "poly", pts: [...s, s[0]] };
  }
  // Nearly round: make it a true circle.
  const w = x1 - x0, h = y1 - y0;
  if (w / (h || 1) > 0.8 && w / (h || 1) < 1.25) {
    const r = (w + h) / 4, cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
    return { kind: "ellipse", box: { x0: cx - r, y0: cy - r, x1: cx + r, y1: cy + r } };
  }
  return { kind: "ellipse", box };
}

/**
 * Pixel eraser: cut the parts of a stroke inside a circle. Returns null when
 * the circle misses, otherwise the remaining runs (each a flat x,y,p list).
 */
export function eraseSplit(pts: number[], cx: number, cy: number, r: number): number[][] | null {
  // Resample so sparse strokes still get a clean cut.
  const dense: number[] = [];
  const step = Math.max(r / 3, 0.5);
  for (let i = 0; i < pts.length; i += 3) {
    if (i > 0) {
      const ax = pts[i - 3], ay = pts[i - 2], ap = pts[i - 1], bx = pts[i], by = pts[i + 1], bp = pts[i + 2];
      const n = Math.floor(Math.hypot(bx - ax, by - ay) / step);
      for (let k = 1; k < n; k++) dense.push(ax + ((bx - ax) * k) / n, ay + ((by - ay) * k) / n, ap + ((bp - ap) * k) / n);
    }
    dense.push(pts[i], pts[i + 1], pts[i + 2]);
  }
  const runs: number[][] = [];
  let cur: number[] = [];
  let hit = false;
  for (let i = 0; i < dense.length; i += 3) {
    if (Math.hypot(dense[i] - cx, dense[i + 1] - cy) <= r) {
      hit = true;
      if (cur.length) runs.push(cur);
      cur = [];
    } else cur.push(dense[i], dense[i + 1], dense[i + 2]);
  }
  if (cur.length) runs.push(cur);
  return hit ? runs.filter((r2) => r2.length >= 6) : null;
}
