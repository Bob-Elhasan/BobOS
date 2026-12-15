export type BrushId =
  | "ballpoint" | "fineliner" | "fountain" | "brush" | "calligraphy" | "pencil" | "marker"
  | "highlighter" | "neon" | "rainbow" | "gradient" | "chalk" | "spray" | "watercolor";

export interface BrushDef {
  id: BrushId;
  name: string;
  hint: string;
  size: number;
  min: number;
  max: number;
  /** Reacts to pen pressure. */
  pressure: boolean;
  /** Uses a second color. */
  two?: boolean;
  /** Fixed color, ignores the swatch (rainbow). */
  fixedColor?: boolean;
}

export const BRUSHES: BrushDef[] = [
  { id: "ballpoint", name: "Ballpoint", hint: "Steady line, light pressure feel", size: 3, min: 1, max: 12, pressure: true },
  { id: "fineliner", name: "Fineliner", hint: "Constant thin line", size: 2, min: 0.5, max: 8, pressure: false },
  { id: "fountain", name: "Fountain pen", hint: "Pressure and speed change the width", size: 5, min: 1, max: 20, pressure: true },
  { id: "brush", name: "Brush pen", hint: "Heavy pressure range with tapered ends", size: 10, min: 2, max: 40, pressure: true },
  { id: "calligraphy", name: "Calligraphy", hint: "Flat nib at 40 degrees", size: 8, min: 2, max: 30, pressure: false },
  { id: "pencil", name: "Pencil", hint: "Grainy, darker when you press", size: 3, min: 1, max: 14, pressure: true },
  { id: "marker", name: "Marker", hint: "Bold, slightly see-through", size: 8, min: 3, max: 30, pressure: false },
  { id: "highlighter", name: "Highlighter", hint: "Wide, translucent, sits over text", size: 22, min: 8, max: 60, pressure: false },
  { id: "neon", name: "Neon", hint: "Glowing tube", size: 6, min: 2, max: 24, pressure: false },
  { id: "rainbow", name: "Rainbow", hint: "Color cycles along the line", size: 6, min: 2, max: 24, pressure: true, fixedColor: true },
  { id: "gradient", name: "Gradient", hint: "Fades from color 1 to color 2", size: 7, min: 2, max: 28, pressure: true, two: true },
  { id: "chalk", name: "Chalk", hint: "Dusty speckled texture", size: 10, min: 3, max: 36, pressure: true },
  { id: "spray", name: "Spray paint", hint: "Soft airbrush cloud", size: 22, min: 8, max: 70, pressure: true },
  { id: "watercolor", name: "Watercolor", hint: "Soft washes that layer up", size: 18, min: 6, max: 60, pressure: true },
];

export const brushDef = (id: BrushId) => BRUSHES.find((b) => b.id === id)!;

export interface Stroke {
  id: string;
  brush: BrushId;
  color: string;
  color2?: string;
  size: number;
  /** Flat [x, y, pressure, ...] in page coordinates. */
  pts: number[];
  seed: number;
  /** Layer id (missing means the first layer). */
  layer?: string;
  /** When it was drawn (ms), for audio replay. */
  t?: number;
  /** Fill color for closed shapes. */
  fill?: string;
}

export interface DrawOpts {
  /** Current zoom, for effects measured in screen pixels (glow). */
  scale: number;
  /** Dark paper: highlighter lightens instead of multiplying. */
  dark: boolean;
}

function rng(seed: number) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

const rgb = (hex: string): [number, number, number] => {
  const h = hex.replace("#", "");
  const n = parseInt(h.length === 3 ? h.replace(/./g, "$&$&") : h, 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
};
const mix = (a: string, b: string, t: number) => {
  const [r1, g1, b1] = rgb(a), [r2, g2, b2] = rgb(b);
  return `rgb(${Math.round(r1 + (r2 - r1) * t)},${Math.round(g1 + (g2 - g1) * t)},${Math.round(b1 + (b2 - b1) * t)})`;
};
const rgba = (hex: string, a: number) => {
  const [r, g, b] = rgb(hex);
  return `rgba(${r},${g},${b},${a})`;
};

const P = (pts: number[], i: number) => pts[i * 3 + 2];

/** One smoothed path through all points (constant-width brushes). */
function smoothPath(ctx: CanvasRenderingContext2D, pts: number[]) {
  const n = pts.length / 3;
  ctx.beginPath();
  ctx.moveTo(pts[0], pts[1]);
  if (n === 1) {
    ctx.lineTo(pts[0] + 0.01, pts[1]);
    return;
  }
  for (let i = 1; i < n - 1; i++) {
    ctx.quadraticCurveTo(pts[i * 3], pts[i * 3 + 1], (pts[i * 3] + pts[i * 3 + 3]) / 2, (pts[i * 3 + 1] + pts[i * 3 + 4]) / 2);
  }
  ctx.lineTo(pts[(n - 1) * 3], pts[(n - 1) * 3 + 1]);
}

/**
 * Variable-width stroke drawn as many short round-capped quadratic segments.
 * widthAt/styleAt are called once per input point.
 */
function varStroke(
  ctx: CanvasRenderingContext2D,
  pts: number[],
  widthAt: (i: number) => number,
  before?: (i: number) => void,
) {
  const n = pts.length / 3;
  ctx.lineCap = "round";
  ctx.lineJoin = "round";
  if (n === 1) {
    before?.(0);
    ctx.beginPath();
    ctx.arc(pts[0], pts[1], Math.max(widthAt(0), 0.1) / 2, 0, Math.PI * 2);
    ctx.fillStyle = ctx.strokeStyle;
    ctx.fill();
    return;
  }
  let sx = pts[0], sy = pts[1];
  for (let i = 1; i < n; i++) {
    const cx = pts[i * 3], cy = pts[i * 3 + 1];
    const ex = i === n - 1 ? cx : (cx + pts[i * 3 + 3]) / 2;
    const ey = i === n - 1 ? cy : (cy + pts[i * 3 + 4]) / 2;
    before?.(i);
    ctx.lineWidth = Math.max(widthAt(i), 0.05);
    ctx.beginPath();
    ctx.moveTo(sx, sy);
    ctx.quadraticCurveTo(cx, cy, ex, ey);
    ctx.stroke();
    sx = ex;
    sy = ey;
  }
}

const taper = (i: number, n: number, head: number, tail: number) =>
  Math.min(1, 0.2 + (i * 0.8) / head, 0.2 + ((n - 1 - i) * 0.8) / tail);

function dots(
  ctx: CanvasRenderingContext2D,
  s: Stroke,
  perStep: number,
  spread: number,
  dotSize: number,
  alpha: number,
) {
  const rand = rng(s.seed);
  const pts = s.pts;
  const n = pts.length / 3;
  ctx.fillStyle = s.color;
  const step = Math.max(s.size * 0.25, 0.6);
  let carry = 0;
  for (let i = 0; i < n; i++) {
    const x0 = pts[i * 3], y0 = pts[i * 3 + 1];
    const x1 = i < n - 1 ? pts[i * 3 + 3] : x0, y1 = i < n - 1 ? pts[i * 3 + 4] : y0;
    const len = Math.hypot(x1 - x0, y1 - y0);
    const p = P(pts, i);
    const r = (s.size / 2) * spread * (0.55 + 0.9 * p);
    for (let d = carry; d <= len || (len === 0 && d === 0); d += step) {
      const t = len ? d / len : 0;
      const cx = x0 + (x1 - x0) * t, cy = y0 + (y1 - y0) * t;
      for (let k = 0; k < perStep; k++) {
        const a = rand() * Math.PI * 2, rr = Math.sqrt(rand()) * r;
        ctx.globalAlpha = alpha * (0.4 + rand() * 0.6);
        const ds = dotSize * (0.5 + rand());
        ctx.fillRect(cx + Math.cos(a) * rr, cy + Math.sin(a) * rr, ds, ds);
      }
      if (len === 0) break;
      carry = d + step - len;
    }
  }
  ctx.globalAlpha = 1;
}

/** On dark paper, near-black ink shows as near-white so it stays readable (the stored color is unchanged). */
export function paperColor(c: string, dark: boolean): string {
  if (!dark) return c;
  const m = /^#([0-9a-f]{6})$/i.exec(c);
  if (!m) return c;
  const v = parseInt(m[1], 16);
  const lum = (0.2126 * (v >> 16) + 0.7152 * ((v >> 8) & 255) + 0.0722 * (v & 255)) / 255;
  return lum < 0.16 ? "#e9ecf2" : c;
}

export function drawStroke(ctx: CanvasRenderingContext2D, s: Stroke, o: DrawOpts) {
  if (o.dark) { const c = paperColor(s.color, true); if (c !== s.color) s = { ...s, color: c }; }
  const { pts, size } = s;
  const n = pts.length / 3;
  if (n === 0) return;
  ctx.save();
  if (s.fill && n > 2) {
    ctx.beginPath();
    ctx.moveTo(pts[0], pts[1]);
    for (let i = 3; i < pts.length; i += 3) ctx.lineTo(pts[i], pts[i + 1]);
    ctx.closePath();
    ctx.fillStyle = s.fill;
    ctx.fill();
  }
  ctx.strokeStyle = s.color;
  ctx.fillStyle = s.color;
  switch (s.brush) {
    case "fineliner":
      ctx.lineWidth = size; ctx.lineCap = "round"; ctx.lineJoin = "round";
      smoothPath(ctx, pts); ctx.stroke();
      break;
    case "ballpoint":
      varStroke(ctx, pts, (i) => size * (0.75 + 0.5 * P(pts, i)) * taper(i, n, 2, 2));
      break;
    case "fountain": {
      let w = size;
      varStroke(ctx, pts, (i) => {
        const j = Math.max(i - 1, 0);
        const speed = Math.hypot(pts[i * 3] - pts[j * 3], pts[i * 3 + 1] - pts[j * 3 + 1]);
        const target = size * (0.3 + 1.4 * Math.pow(P(pts, i), 1.1)) * Math.max(0.55, 1 - speed * 0.012);
        w += (target - w) * 0.35;
        return w * taper(i, n, 4, 6);
      });
      break;
    }
    case "brush": {
      let w = size;
      varStroke(ctx, pts, (i) => {
        const target = size * (0.1 + 2.4 * Math.pow(P(pts, i), 1.3));
        w += (target - w) * 0.3;
        return w * taper(i, n, 6, 10);
      });
      break;
    }
    case "calligraphy": {
      const ang = (-40 * Math.PI) / 180;
      varStroke(ctx, pts, (i) => {
        const a = Math.max(i - 1, 0), b = Math.min(i + 1, n - 1);
        const dir = Math.atan2(pts[b * 3 + 1] - pts[a * 3 + 1], pts[b * 3] - pts[a * 3]);
        return size * (0.2 + 1.1 * Math.abs(Math.sin(dir - ang)));
      });
      break;
    }
    case "pencil": {
      const rand = rng(s.seed);
      varStroke(
        ctx, pts, (i) => size * (0.6 + 0.6 * P(pts, i)),
        (i) => { ctx.globalAlpha = 0.3 + 0.55 * P(pts, i); },
      );
      ctx.strokeStyle = s.color;
      varStroke(
        ctx, pts.map((v, k) => (k % 3 === 2 ? v : v + (rand() - 0.5) * size * 0.5)),
        () => size * 0.35,
        (i) => { ctx.globalAlpha = (0.15 + 0.3 * P(pts, i)) * 0.7; },
      );
      break;
    }
    case "marker":
      ctx.lineWidth = size; ctx.lineCap = "round"; ctx.lineJoin = "round"; ctx.globalAlpha = 0.88;
      smoothPath(ctx, pts); ctx.stroke();
      break;
    case "highlighter":
      ctx.lineWidth = size; ctx.lineCap = "butt"; ctx.lineJoin = "round"; ctx.globalAlpha = o.dark ? 0.5 : 0.4;
      ctx.globalCompositeOperation = o.dark ? "screen" : "multiply";
      smoothPath(ctx, pts); ctx.stroke();
      break;
    case "neon": {
      ctx.lineCap = "round"; ctx.lineJoin = "round";
      ctx.shadowColor = s.color; ctx.shadowBlur = size * 2.2 * o.scale;
      ctx.lineWidth = size; smoothPath(ctx, pts); ctx.stroke();
      ctx.shadowBlur = size * 0.8 * o.scale; ctx.stroke();
      ctx.shadowBlur = 0; ctx.strokeStyle = mix(s.color, "#ffffff", 0.82); ctx.lineWidth = size * 0.38;
      smoothPath(ctx, pts); ctx.stroke();
      break;
    }
    case "rainbow": {
      let len = 0;
      varStroke(
        ctx, pts, (i) => size * (0.7 + 0.6 * P(pts, i)) * taper(i, n, 3, 3),
        (i) => {
          if (i > 0) len += Math.hypot(pts[i * 3] - pts[i * 3 - 3], pts[i * 3 + 1] - pts[i * 3 - 2]);
          ctx.strokeStyle = ctx.fillStyle = `hsl(${(len * 0.9) % 360} 90% 55%)`;
        },
      );
      break;
    }
    case "gradient": {
      const c2 = s.color2 ?? "#ff4d8d";
      varStroke(
        ctx, pts, (i) => size * (0.7 + 0.6 * P(pts, i)) * taper(i, n, 3, 3),
        (i) => { ctx.strokeStyle = ctx.fillStyle = mix(s.color, c2, n > 1 ? i / (n - 1) : 0); },
      );
      break;
    }
    case "chalk":
      dots(ctx, s, 7, 1, Math.max(size * 0.09, 0.7), 0.9);
      break;
    case "spray":
      dots(ctx, s, 16, 1.1, Math.max(size * 0.05, 0.6), 0.55);
      break;
    case "watercolor":
      ctx.lineCap = "round"; ctx.lineJoin = "round";
      for (const [wf, a, dx] of [[1.25, 0.09, -0.12], [1, 0.12, 0.1], [0.7, 0.16, 0]] as const) {
        ctx.globalAlpha = a; ctx.lineWidth = size * wf;
        ctx.save(); ctx.translate(dx * size, dx * size * 0.6); smoothPath(ctx, pts); ctx.stroke(); ctx.restore();
      }
      ctx.strokeStyle = rgba(s.color, 0.28); ctx.globalAlpha = 1; ctx.lineWidth = Math.max(size * 0.12, 0.6);
      smoothPath(ctx, pts); ctx.stroke();
      break;
  }
  ctx.restore();
}

/** An S-curve with a pressure ramp, for brush previews. */
export const withAlpha = rgba;

export function sampleStroke(brush: BrushId, color: string, color2: string, size: number, w: number, h: number): Stroke {
  const pts: number[] = [];
  const N = 40;
  for (let i = 0; i <= N; i++) {
    const t = i / N;
    pts.push(8 + t * (w - 16), h / 2 + Math.sin(t * Math.PI * 2) * h * 0.26, 0.2 + 0.7 * Math.sin(t * Math.PI));
  }
  return { id: "preview", brush, color, color2, size, pts, seed: 7 };
}
