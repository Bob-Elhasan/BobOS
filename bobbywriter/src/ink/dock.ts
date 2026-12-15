import { project, reducedMotion, rubberband, spring, Tracker } from "../motion";

/** Where the floating ink toolbar sits: an edge, and how far along it (0..1, centre = 0.5). */
export type Edge = "bottom" | "top" | "left" | "right";
export interface Dock { edge: Edge; along: number }
const KEY = "bobbywriter.inkbarDock";
const M = 14;

export function loadDock(): Dock {
  try {
    const d = JSON.parse(localStorage.getItem(KEY) ?? "null");
    if (d && ["bottom", "top", "left", "right"].includes(d.edge) && typeof d.along === "number") return { edge: d.edge, along: Math.min(1, Math.max(0, d.along)) };
  } catch { /* default */ }
  return { edge: "bottom", along: 0.5 };
}
const saveDock = (d: Dock) => localStorage.setItem(KEY, JSON.stringify(d));

/** Sides only where there is room for a vertical bar. */
export const sidesAllowed = (w: number, h: number) => w >= 700 && h >= 480;

/** Top-left of the bar for a dock, inside a w x h area. Pure, for tests. */
export function dockedAt(d: Dock, w: number, h: number, bw: number, bh: number): { x: number; y: number } {
  const clampX = (x: number) => Math.min(Math.max(M, x), Math.max(M, w - bw - M));
  const clampY = (y: number) => Math.min(Math.max(M, y), Math.max(M, h - bh - M));
  switch (d.edge) {
    case "top": return { x: clampX(d.along * w - bw / 2), y: M };
    case "left": return { x: M, y: clampY(d.along * h - bh / 2) };
    case "right": return { x: Math.max(M, w - bw - M), y: clampY(d.along * h - bh / 2) };
    default: return { x: clampX(d.along * w - bw / 2), y: Math.max(M, h - bh - M) };
  }
}

/** The edge nearest to where the bar's centre would come to rest. */
export function nearestDock(cx: number, cy: number, w: number, h: number, sides: boolean): Dock {
  const dist: [Edge, number][] = [["top", cy], ["bottom", h - cy]];
  if (sides) dist.push(["left", cx], ["right", w - cx]);
  dist.sort((a, b) => a[1] - b[1]);
  const edge = dist[0][0];
  const along = edge === "left" || edge === "right" ? cy / h : cx / w;
  return { edge, along: Math.min(1, Math.max(0, along)) };
}

/**
 * Make the bar draggable by its grip. It follows the finger 1:1 (rubber-banding past the edges),
 * and on release a flick is projected forward and the bar springs to the nearest edge,
 * keeping the release velocity. Double-tap the grip to send it home.
 */
export function makeDockable(area: HTMLElement, bar: HTMLElement, grip: HTMLElement, onMoved: () => void): { place(): void; dock(): Dock } {
  let dock = loadDock();
  let pos = { x: 0, y: 0 };
  let stop: (() => void)[] = [];
  let lastTap = 0;
  const apply = () => { bar.style.transform = `translate3d(${pos.x}px, ${pos.y}px, 0)`; };
  const vertical = (e: Edge) => e === "left" || e === "right";
  const setEdgeClass = (e: Edge) => {
    bar.classList.toggle("vert", vertical(e));
    bar.dataset.edge = e;
  };
  const place = () => {
    const w = area.clientWidth, h = area.clientHeight;
    if (!w || !h) return;
    if (vertical(dock.edge) && !sidesAllowed(w, h)) dock = { edge: "bottom", along: 0.5 };
    setEdgeClass(dock.edge);
    stop.forEach((f) => f()); stop = [];
    pos = dockedAt(dock, w, h, bar.offsetWidth, bar.offsetHeight);
    apply();
    onMoved();
  };
  new ResizeObserver(place).observe(area);

  let drag: { id: number; gx: number; gy: number; tx: Tracker; ty: Tracker; moved: boolean } | null = null;
  grip.addEventListener("pointerdown", (e) => {
    e.preventDefault(); e.stopPropagation();
    stop.forEach((f) => f()); stop = [];
    grip.setPointerCapture(e.pointerId);
    // Respect where it was grabbed; start from where it is on screen now.
    const r = area.getBoundingClientRect();
    drag = { id: e.pointerId, gx: e.clientX - r.left - pos.x, gy: e.clientY - r.top - pos.y, tx: new Tracker(), ty: new Tracker(), moved: false };
    drag.tx.add(e.clientX); drag.ty.add(e.clientY);
    bar.classList.add("lifted");
  });
  grip.addEventListener("pointermove", (e) => {
    if (!drag || e.pointerId !== drag.id) return;
    const r = area.getBoundingClientRect();
    const w = area.clientWidth, h = area.clientHeight, bw = bar.offsetWidth, bh = bar.offsetHeight;
    let x = e.clientX - r.left - drag.gx, y = e.clientY - r.top - drag.gy;
    if (Math.abs(x - pos.x) + Math.abs(y - pos.y) > 3) drag.moved = true;
    // Soft walls: past an edge the bar follows less and less.
    const soft = (v: number, lo: number, hi: number, dim: number) => (v < lo ? lo + rubberband(v - lo, dim) : v > hi ? hi + rubberband(v - hi, dim) : v);
    x = soft(x, 0, Math.max(0, w - bw), w); y = soft(y, 0, Math.max(0, h - bh), h);
    pos = { x, y };
    drag.tx.add(e.clientX); drag.ty.add(e.clientY);
    apply();
    onMoved();
  });
  const release = (e: PointerEvent) => {
    if (!drag || e.pointerId !== drag.id) return;
    const d = drag;
    drag = null;
    bar.classList.remove("lifted");
    if (!d.moved) {
      if (performance.now() - lastTap < 320) { dock = { edge: "bottom", along: 0.5 }; saveDock(dock); settle(0, 0); }
      lastTap = performance.now();
      return;
    }
    d.tx.add(e.clientX); d.ty.add(e.clientY);
    const vx = d.tx.velocity(), vy = d.ty.velocity();
    const w = area.clientWidth, h = area.clientHeight;
    // The edge follows the finger (projected along its flick), not the bar's centre: a wide bar can't reach a side by its centre.
    const r = area.getBoundingClientRect();
    const cx = e.clientX - r.left + project(vx), cy = e.clientY - r.top + project(vy);
    dock = nearestDock(Math.min(w, Math.max(0, cx)), Math.min(h, Math.max(0, cy)), w, h, sidesAllowed(w, h));
    saveDock(dock);
    settle(vx, vy);
  };
  grip.addEventListener("pointerup", release);
  grip.addEventListener("pointercancel", release);

  function settle(vx: number, vy: number) {
    const w = area.clientWidth, h = area.clientHeight;
    // Turning between a row and a column changes the bar's size: keep its centre where it is.
    const c = { x: pos.x + bar.offsetWidth / 2, y: pos.y + bar.offsetHeight / 2 };
    setEdgeClass(dock.edge);
    pos = { x: c.x - bar.offsetWidth / 2, y: c.y - bar.offsetHeight / 2 };
    const to = dockedAt(dock, w, h, bar.offsetWidth, bar.offsetHeight);
    if (reducedMotion()) { pos = to; apply(); onMoved(); return; }
    // A thrown bar lands with a little give; a placed one settles without bounce.
    const opts = { response: 0.42, damping: Math.hypot(vx, vy) > 300 ? 0.82 : 1 };
    stop = [
      spring(pos.x, to.x, vx, opts, (x) => { pos.x = x; apply(); onMoved(); }),
      spring(pos.y, to.y, vy, opts, (y) => { pos.y = y; apply(); onMoved(); }),
    ];
  }
  requestAnimationFrame(place);
  return { place, dock: () => dock };
}
