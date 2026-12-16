/** Full screen: hides Android's status and navigation bars (swipe from an edge to peek)
 *  and keeps --sat/--sab/--sal/--sar in step with the space the bars really take. */
import { registerPlugin } from "@capacitor/core";
import { isNative } from "./native";

interface ScreenPlugin {
  setImmersive(o: { on: boolean }): Promise<void>;
  insets(): Promise<{ top?: number; bottom?: number; left?: number; right?: number }>;
}
const S = registerPlugin<ScreenPlugin>("NoteBobScreen");

export type FullPref = "always" | "writing" | "off";
const KEY = "bobbywriter.fullscreen";
export function fullPref(): FullPref {
  const v = localStorage.getItem(KEY);
  return v === "writing" || v === "off" ? v : "always";
}
export function setFullPref(p: FullPref) { localStorage.setItem(KEY, p); apply(); }

let writing = false, forced: boolean | null = null, last: boolean | null = null;
/** Tell the screen whether a page is open, so "While writing" knows when to hide the bars. */
export function setWriting(on: boolean) { if (writing !== on) { writing = on; apply(); } }
/** The pen command and the editor button force full screen on or off until the page closes. */
export function toggleFull(): boolean { forced = !isFull(); apply(); return forced; }
export function clearForced() { if (forced !== null) { forced = null; apply(); } }
export function isFull(): boolean {
  if (forced !== null) return forced;
  const p = fullPref();
  return p === "always" || (p === "writing" && writing);
}

function apply() {
  const on = isFull();
  document.documentElement.classList.toggle("immersive", on);
  if (on === last) return;
  last = on;
  if (isNative()) void S.setImmersive({ on }).catch(() => {}).then(() => setTimeout(syncInsets, 350));
  else if (forced !== null) {
    // In a browser, the user's own toggle may use the Fullscreen API.
    if (on && !document.fullscreenElement) void document.documentElement.requestFullscreen?.().catch(() => {});
    if (!on && document.fullscreenElement) void document.exitFullscreen?.().catch(() => {});
  }
}

let t = 0;
async function syncInsets() {
  if (!isNative()) return;
  const r = await S.insets().catch(() => null);
  if (!r) return;
  const s = document.documentElement.style;
  for (const [k, v] of [["--sat", r.top], ["--sab", r.bottom], ["--sal", r.left], ["--sar", r.right]] as const) {
    if (typeof v === "number") s.setProperty(k, `${Math.round(v)}px`);
  }
}

export function initScreen() {
  apply();
  void syncInsets();
  addEventListener("resize", () => { clearTimeout(t); t = window.setTimeout(syncInsets, 200); });
  // Android shows the bars again after the app comes back; hide them again.
  document.addEventListener("visibilitychange", () => { if (!document.hidden) { last = null; apply(); } });
}
