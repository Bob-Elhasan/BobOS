import type { BrushId, Stroke } from "./brushes";
import type { Pt } from "./geometry";

export type ShapeKind = "line" | "arrow" | "rect" | "ellipse" | "triangle" | "diamond" | "star";

export const SHAPES: { id: ShapeKind; name: string; icon: string }[] = [
  { id: "line", name: "Line", icon: "╱" },
  { id: "arrow", name: "Arrow", icon: "➔" },
  { id: "rect", name: "Rectangle", icon: "▭" },
  { id: "ellipse", name: "Ellipse", icon: "◯" },
  { id: "triangle", name: "Triangle", icon: "△" },
  { id: "diamond", name: "Diamond", icon: "◇" },
  { id: "star", name: "Star", icon: "☆" },
];

interface Template { brush: BrushId; color: string; color2?: string; size: number }

/** Resample a polyline so corners survive the brush smoothing. */
function densify(poly: Pt[], step: number): number[] {
  const out: number[] = [];
  for (let i = 1; i < poly.length; i++) {
    const a = poly[i - 1], b = poly[i];
    const n = Math.max(1, Math.ceil(Math.hypot(b.x - a.x, b.y - a.y) / step));
    for (let k = 0; k < n; k++) out.push(a.x + ((b.x - a.x) * k) / n, a.y + ((b.y - a.y) * k) / n, 0.5);
  }
  const l = poly[poly.length - 1];
  out.push(l.x, l.y, 0.5);
  return out;
}

export function shapeStroke(kind: ShapeKind, a: Pt, b: Pt, t: Template): Stroke {
  const x0 = Math.min(a.x, b.x), x1 = Math.max(a.x, b.x), y0 = Math.min(a.y, b.y), y1 = Math.max(a.y, b.y);
  const cx = (x0 + x1) / 2, cy = (y0 + y1) / 2, rx = (x1 - x0) / 2, ry = (y1 - y0) / 2;
  let poly: Pt[];
  switch (kind) {
    case "line": poly = [a, b]; break;
    case "arrow": {
      const ang = Math.atan2(b.y - a.y, b.x - a.x), h = Math.min(Math.hypot(b.x - a.x, b.y - a.y) * 0.3, 40);
      const w = (d: number) => ({ x: b.x - Math.cos(ang + d) * h, y: b.y - Math.sin(ang + d) * h });
      poly = [a, b, w(0.5), b, w(-0.5)];
      break;
    }
    case "rect": poly = [{ x: x0, y: y0 }, { x: x1, y: y0 }, { x: x1, y: y1 }, { x: x0, y: y1 }, { x: x0, y: y0 }]; break;
    case "triangle": poly = [{ x: cx, y: y0 }, { x: x1, y: y1 }, { x: x0, y: y1 }, { x: cx, y: y0 }]; break;
    case "diamond": poly = [{ x: cx, y: y0 }, { x: x1, y: cy }, { x: cx, y: y1 }, { x: x0, y: cy }, { x: cx, y: y0 }]; break;
    case "star": {
      poly = [];
      for (let i = 0; i <= 10; i++) {
        const r = i % 2 ? 0.45 : 1, ang = -Math.PI / 2 + (i * Math.PI) / 5;
        poly.push({ x: cx + Math.cos(ang) * rx * r, y: cy + Math.sin(ang) * ry * r });
      }
      break;
    }
    case "ellipse": {
      poly = [];
      const n = Math.max(24, Math.ceil((rx + ry) / 2));
      for (let i = 0; i <= n; i++) poly.push({ x: cx + Math.cos((i / n) * Math.PI * 2) * rx, y: cy + Math.sin((i / n) * Math.PI * 2) * ry });
      break;
    }
  }
  return { id: Math.random().toString(36).slice(2, 10), ...t, pts: densify(poly, kind === "ellipse" ? 1e9 : 5), seed: 1 };
}
