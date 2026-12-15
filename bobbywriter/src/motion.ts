// Springs and gesture helpers, after Apple's "Designing Fluid Interfaces".
// A spring has no duration: it starts from the current value and velocity, so
// any motion can be grabbed and redirected mid-flight without a jump.

export interface SpringOpts {
  /** Seconds to (roughly) reach the target. Lower is snappier. */
  response?: number;
  /** 1 = no overshoot; below 1 bounces. */
  damping?: number;
}

/** Position of a damped spring at time t (s), starting x0 away from rest with velocity v0. */
export function springAt(t: number, x0: number, v0: number, response = 0.35, damping = 1): { x: number; v: number } {
  const w = (2 * Math.PI) / response;
  if (damping >= 1) {
    const e = Math.exp(-w * t);
    const b = v0 + w * x0;
    return { x: (x0 + b * t) * e, v: (b - w * (x0 + b * t)) * e };
  }
  const wd = w * Math.sqrt(1 - damping * damping);
  const e = Math.exp(-damping * w * t);
  const a = x0, b = (v0 + damping * w * x0) / wd;
  const c = Math.cos(wd * t), s = Math.sin(wd * t);
  const x = e * (a * c + b * s);
  const v = e * ((b * wd - damping * w * a) * c - (a * wd + damping * w * b) * s);
  return { x, v };
}

/** Animate a number from `from` to `to`, handing off `velocity` (units/s). Returns a cancel function. */
export function spring(from: number, to: number, velocity: number, opts: SpringOpts, onFrame: (x: number) => void, onDone?: () => void): () => void {
  const start = performance.now();
  const x0 = from - to;
  let raf = 0;
  const tick = (now: number) => {
    const t = (now - start) / 1000;
    const { x, v } = springAt(t, x0, velocity, opts.response, opts.damping);
    if (Math.abs(x) < 0.4 && Math.abs(v) < 4) { onFrame(to); onDone?.(); return; }
    onFrame(to + x);
    raf = requestAnimationFrame(tick);
  };
  raf = requestAnimationFrame(tick);
  return () => cancelAnimationFrame(raf);
}

/** Where a flick would come to rest (Apple's projection, scroll-like deceleration). */
export const project = (velocity: number, rate = 0.998) => ((velocity / 1000) * rate) / (1 - rate);

/** Soft resistance past an edge: the further you pull, the less it follows. */
export const rubberband = (over: number, dim: number, c = 0.55) => (over * dim * c) / (dim + c * Math.abs(over));

/** Velocity (px/s) from the last ~100 ms of samples. */
export class Tracker {
  private pts: [number, number][] = [];
  reset() { this.pts = []; }
  add(y: number, t = performance.now()) {
    this.pts.push([y, t]);
    while (this.pts.length > 2 && t - this.pts[0][1] > 100) this.pts.shift();
  }
  velocity(): number {
    if (this.pts.length < 2) return 0;
    const [y0, t0] = this.pts[0], [y1, t1] = this.pts[this.pts.length - 1];
    return t1 > t0 ? ((y1 - y0) / (t1 - t0)) * 1000 : 0;
  }
}

export const reducedMotion = () => typeof matchMedia === "function" && matchMedia("(prefers-reduced-motion: reduce)").matches;
