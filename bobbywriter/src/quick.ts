/** Quick capture: one tap to a fresh page, and the launcher / PWA shortcuts that lead there. */
const KIND_KEY = "bobbywriter.quickKind";
export type QuickKind = "ink" | "text";
export const QUICK_FOLDER = "Quick Notes";

export const quickKind = (): QuickKind => (localStorage.getItem(KIND_KEY) === "text" ? "text" : "ink");
export const setQuickKind = (k: QuickKind) => localStorage.setItem(KIND_KEY, k);

export type QuickAction = { kind: "note"; as?: QuickKind } | { kind: "task" } | { kind: "tasks" };

/**
 * Read a shortcut link: notebob://quick, notebob://quick/text, notebob://task
 * (Android launcher shortcuts) or ?quick=ink / ?task=1 (PWA shortcuts).
 */
export function parseQuickLink(url: string): QuickAction | null {
  const m = /^notebob:\/\/(quick|tasks|task)(?:\/(ink|text))?/i.exec(url.trim());
  if (m) {
    const k = m[1].toLowerCase();
    return k === "task" ? { kind: "task" } : k === "tasks" ? { kind: "tasks" } : { kind: "note", as: m[2]?.toLowerCase() as QuickKind | undefined };
  }
  try {
    const q = new URL(url, "http://x/").searchParams;
    if (q.has("task")) return { kind: "task" };
    if (q.has("quick")) {
      const v = q.get("quick");
      return { kind: "note", as: v === "text" || v === "ink" ? v : undefined };
    }
  } catch { /* not a URL */ }
  return null;
}

/** A readable default title for a quick note. */
export function quickTitle(d = new Date()): string {
  const date = d.toLocaleDateString(undefined, { day: "numeric", month: "short" });
  const time = d.toLocaleTimeString(undefined, { hour: "2-digit", minute: "2-digit" });
  return `Quick note, ${date} ${time}`;
}
