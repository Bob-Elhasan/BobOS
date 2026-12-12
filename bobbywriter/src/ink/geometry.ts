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
