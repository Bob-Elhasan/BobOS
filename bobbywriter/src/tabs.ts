import { reducedMotion, spring } from "./motion";

/** Notebook tabs: a sliding indicator and long-press-to-reorder. */
let lastInd: { key: string; x: number; w: number } | null = null;
let stopInd: (() => void)[] = [];

/** Slide the indicator from where it was (same strip) to the active tab, interruptibly. */
export function syncIndicator(strip: HTMLElement | null) {
  stopInd.forEach((f) => f()); stopInd = [];
  if (!strip) { lastInd = null; return; }
  const ind = strip.querySelector<HTMLElement>(".ind");
  const on = strip.querySelector<HTMLElement>(".nbtab.on");
  if (!ind || !on) return;
  const key = strip.dataset.key ?? "";
  const to = { x: on.offsetLeft, w: on.offsetWidth };
  const set = (x: number, w: number) => { ind.style.transform = `translateX(${x}px)`; ind.style.width = `${w}px`; };
  ind.style.background = getComputedStyle(on).getPropertyValue("--nb") || "";
  if (lastInd && lastInd.key === key && !reducedMotion() && (lastInd.x !== to.x || lastInd.w !== to.w)) {
    let x = lastInd.x, w = lastInd.w;
    set(x, w);
    stopInd = [
      spring(x, to.x, 0, { response: 0.36, damping: 0.86 }, (v) => { x = v; set(x, w); }),
      spring(w, to.w, 0, { response: 0.36, damping: 1 }, (v) => { w = v; set(x, w); }),
    ];
  } else set(to.x, to.w);
  lastInd = { key, ...to };
  // Keep the active tab in view without a jump.
  const sl = strip.scrollLeft, vw = strip.clientWidth;
  if (to.x < sl + 8 || to.x + to.w > sl + vw - 8) strip.scrollTo({ left: to.x - vw / 2 + to.w / 2, behavior: reducedMotion() ? "auto" : "smooth" });
}

/**
 * Long-press a tab (or press and pull it sideways with a mouse) to drag it; the others make room.
 * A long-press released without moving opens the tab's menu instead.
 */
export function enableTabDrag(host: HTMLElement, onReorder: (ids: string[]) => void, onMenu: (id: string, x: number, y: number) => void) {
  let st: { id: string; el: HTMLElement; pid: number; x0: number; y0: number; timer: number; live: boolean; tabs: HTMLElement[]; from: number; to: number; mouse: boolean } | null = null;
  let swallowClick = false;
  const begin = () => {
    if (!st) return;
    st.live = true;
    st.el.classList.add("dragging");
    st.el.setPointerCapture(st.pid);
    navigator.vibrate?.(8);
  };
  host.addEventListener("pointerdown", (e) => {
    const el = (e.target as HTMLElement).closest<HTMLElement>(".nbtab[data-tab]");
    if (!el || e.button > 0) return;
    const strip = el.parentElement!;
    const tabs = [...strip.querySelectorAll<HTMLElement>(".nbtab[data-tab]")];
    st = { id: el.dataset.tab!, el, pid: e.pointerId, x0: e.clientX, y0: e.clientY, timer: 0, live: false, tabs, from: tabs.indexOf(el), to: tabs.indexOf(el), mouse: e.pointerType === "mouse" };
    st.timer = window.setTimeout(begin, 380);
  });
  host.addEventListener("pointermove", (e) => {
    if (!st || e.pointerId !== st.pid) return;
    const dx = e.clientX - st.x0, dy = e.clientY - st.y0;
    if (!st.live) {
      // A mouse drags at once; a finger that moves first is scrolling the strip.
      if (st.mouse && Math.abs(dx) > 6) { clearTimeout(st.timer); begin(); }
      else if (Math.hypot(dx, dy) > 8) { clearTimeout(st.timer); st = null; }
      return;
    }
    e.preventDefault();
    st.el.style.transform = `translateX(${dx}px) scale(1.04)`;
    const mid = st.el.offsetLeft + st.el.offsetWidth / 2 + dx;
    let to = 0;
    st.tabs.forEach((t, i) => { if (t !== st!.el && mid > t.offsetLeft + t.offsetWidth / 2) to = i < st!.from ? i + 1 : i; });
    if (st.tabs.length && mid < st.tabs[0].offsetLeft + st.tabs[0].offsetWidth / 2) to = 0;
    to = Math.max(0, Math.min(st.tabs.length - 1, to));
    st.to = to;
    const shift = st.el.offsetWidth + 4;
    st.tabs.forEach((t, i) => {
      if (t === st!.el) return;
      const off = st!.from < to && i > st!.from && i <= to ? -shift : st!.from > to && i >= to && i < st!.from ? shift : 0;
      t.style.transform = off ? `translateX(${off}px)` : "";
    });
  });
  const end = (e: PointerEvent) => {
    if (!st || e.pointerId !== st.pid) return;
    clearTimeout(st.timer);
    const s = st;
    st = null;
    if (!s.live) return;
    swallowClick = true;
    s.el.classList.remove("dragging");
    s.tabs.forEach((t) => { t.style.transform = ""; });
    const moved = Math.abs(e.clientX - s.x0) > 8;
    if (!moved) { onMenu(s.id, e.clientX, e.clientY); return; }
    if (s.to === s.from) return;
    const ids = s.tabs.map((t) => t.dataset.tab!);
    ids.splice(s.from, 1);
    ids.splice(s.to, 0, s.id);
    onReorder(ids);
  };
  host.addEventListener("pointerup", end);
  host.addEventListener("pointercancel", end);
  host.addEventListener("click", (e) => { if (swallowClick) { swallowClick = false; e.stopPropagation(); e.preventDefault(); } }, true);
  host.addEventListener("contextmenu", (e) => {
    const el = (e.target as HTMLElement).closest<HTMLElement>(".nbtab[data-tab]");
    if (!el) return;
    e.preventDefault();
    onMenu(el.dataset.tab!, e.clientX, e.clientY);
  });
}
