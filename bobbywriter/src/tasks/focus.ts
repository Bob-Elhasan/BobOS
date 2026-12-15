// Focus timer (pomodoro): 25 minutes on a task, then a 5 minute break.
// Kept in localStorage as an end time, so it survives the app being closed;
// the Android app also gets a notification when a phase ends.

import { cancelNotify, notifyAt } from "./reminders";

export interface Focus { label: string; noteId?: string; phase: "focus" | "break"; end: number; paused?: number; len: number }
const KEY = "bobbywriter.focus";
const NID = 7_770_001;
export const FOCUS_MIN = 25, BREAK_MIN = 5;

export function focusState(): Focus | null {
  try { return JSON.parse(localStorage.getItem(KEY) ?? "null"); } catch { return null; }
}
const save = (f: Focus | null) => {
  if (f) localStorage.setItem(KEY, JSON.stringify(f)); else localStorage.removeItem(KEY);
  if (f && !f.paused) void notifyAt(NID, f.end, f.phase === "focus" ? "Focus done, take 5" : "Break over", f.phase === "focus" ? f.label : "Ready for the next one?");
  else void cancelNotify(NID);
  dispatchEvent(new Event("bw-focus"));
};

export const leftMs = (f: Focus, now = Date.now()) => Math.max(0, f.paused ?? f.end - now);
export const clock = (ms: number) => { const s = Math.ceil(ms / 1000); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`; };

export function startFocus(label: string, noteId?: string, mins = FOCUS_MIN) {
  save({ label, noteId, phase: "focus", end: Date.now() + mins * 60e3, len: mins * 60e3 });
}
export function togglePause() {
  const f = focusState();
  if (!f) return;
  save(f.paused !== undefined ? { ...f, end: Date.now() + f.paused, paused: undefined } : { ...f, paused: leftMs(f) });
}
export function addMinutes(n: number) {
  const f = focusState();
  if (!f) return;
  save(f.paused !== undefined ? { ...f, paused: f.paused + n * 60e3, len: f.len + n * 60e3 } : { ...f, end: f.end + n * 60e3, len: f.len + n * 60e3 });
}
export const stopFocus = () => save(null);

/** Call about once a second: moves focus to break, and ends the break. Returns true when a phase just ended. */
export function tickFocus(now = Date.now()): "focus-done" | "break-done" | null {
  const f = focusState();
  if (!f || f.paused !== undefined || f.end > now) return null;
  if (f.phase === "focus") { save({ ...f, phase: "break", end: now + BREAK_MIN * 60e3, len: BREAK_MIN * 60e3 }); return "focus-done"; }
  save(null);
  return "break-done";
}
