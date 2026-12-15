// Background handwriting index: while the app is idle, read the ink on each
// page with the on-device handwriting model and keep the text for search and
// page titles. Runs on Android once the language model is on the device.
// The text is local to each device, so indexing never bumps a page's
// modified time or makes it sync.
import { saveNote } from "../db";
import { normalizeInk } from "../ink/doc";
import { hwLang, modelReady, readGroups } from "../media/ocr";
import { isNative } from "../native";
import type { Note } from "../types";
import { inkKey, strokeGroups } from "./links";

const KEY = "bobbywriter-hwindex";
export const indexOn = () => localStorage.getItem(KEY) !== "0";
export const setIndexOn = (on: boolean) => localStorage.setItem(KEY, on ? "1" : "0");

export class Indexer {
  private queue = new Set<string>();
  private timers = new Map<string, number>();
  private running = false;

  constructor(private pages: () => Note[], private changed: (n: Note) => void) {}

  private needs(n: Note): boolean {
    return n.kind === "ink" && n.deletedAt === null && !!n.ink && n.autoKey !== inkKey(normalizeInk(n.ink));
  }

  /** Index a page a little while after its ink last changed. */
  schedule(id: string, delay = 4000) {
    if (!isNative() || !indexOn()) return;
    clearTimeout(this.timers.get(id));
    this.timers.set(id, window.setTimeout(() => { this.timers.delete(id); this.queue.add(id); void this.run(); }, delay));
  }

  /** Queue every page whose ink changed since it was last read. */
  scanAll() {
    if (!isNative() || !indexOn()) return;
    for (const n of this.pages()) if (this.needs(n)) this.queue.add(n.id);
    void this.run();
  }

  private async run() {
    if (this.running || !this.queue.size) return;
    this.running = true;
    try {
      const lang = hwLang();
      if (!(await modelReady(lang))) { this.queue.clear(); return; }
      while (this.queue.size && indexOn()) {
        const id = this.queue.values().next().value as string;
        this.queue.delete(id);
        const n = this.pages().find((p) => p.id === id);
        if (!n || !this.needs(n)) continue;
        const doc = normalizeInk(n.ink);
        const key = inkKey(doc);
        let text = "";
        try { text = await readGroups(strokeGroups(doc), lang); } catch { continue; }
        // The page may have changed while we read it; keep the text only if not.
        // Switched spaces meanwhile: this page is not in the open library any more.
        if (!this.pages().includes(n)) continue;
        if (inkKey(normalizeInk(n.ink)) !== key) { this.queue.add(id); continue; }
        n.autoText = text;
        n.autoKey = key;
        await saveNote(n);
        this.changed(n);
        await new Promise((r) => setTimeout(r, 120));
      }
    } finally {
      this.running = false;
    }
  }
}
