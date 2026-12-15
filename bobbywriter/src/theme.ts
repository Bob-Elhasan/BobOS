// Appearance: System (follows the tablet), Light, Dark, or Black (true black for
// OLED screens). The choice is per device, not per space. index.html applies it
// before the first paint so the app never flashes the wrong colors.

export type ThemePref = "system" | "light" | "dark" | "black";
export type Theme = "light" | "dark" | "black";

const KEY = "bobbywriter.theme";
const PAPER_KEY = "bobbywriter.darkPaper";
const mq = () => (typeof matchMedia === "function" ? matchMedia("(prefers-color-scheme: dark)") : null);

export const themePref = (): ThemePref => {
  const v = localStorage.getItem(KEY);
  return v === "light" || v === "dark" || v === "black" ? v : "system";
};

export const resolveTheme = (p: ThemePref = themePref(), systemDark = !!mq()?.matches): Theme =>
  p === "system" ? (systemDark ? "dark" : "light") : p;

export const isDark = () => resolveTheme() !== "light";

/** New ink pages start on black paper while the app is dark (on by default). */
export const darkPaper = () => localStorage.getItem(PAPER_KEY) !== "off";
export const setDarkPaper = (on: boolean) => localStorage.setItem(PAPER_KEY, on ? "on" : "off");

const BAR: Record<Theme, string> = { light: "#eceef2", dark: "#16181d", black: "#000000" };

export function applyTheme(smooth = false) {
  const t = resolveTheme();
  const root = document.documentElement;
  if (root.dataset.theme === t) return;
  // Ease the switch so a whole screen never jumps from white to black in one frame.
  if (smooth && !matchMedia("(prefers-reduced-motion: reduce)").matches) {
    root.classList.add("theme-fade");
    setTimeout(() => root.classList.remove("theme-fade"), 420);
  }
  root.dataset.theme = t;
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", BAR[t]);
  dispatchEvent(new CustomEvent("bw-theme", { detail: t }));
}

export function setThemePref(p: ThemePref) {
  localStorage.setItem(KEY, p);
  applyTheme(true);
}

/** Follow the system setting live while the preference is System. */
export function watchSystemTheme() {
  mq()?.addEventListener("change", () => { if (themePref() === "system") applyTheme(true); });
}
