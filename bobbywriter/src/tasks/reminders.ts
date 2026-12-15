// Task reminders. In the Android app they are real system notifications,
// scheduled ahead with the alarm manager, so they fire with the app closed.
// In a browser they fire only while the tab is open.
//
// Every time tasks change, the whole upcoming set (next 30 days, up to 60
// reminders) is rescheduled; that keeps it right after edits, sync and
// space switches without tracking individual changes.

import { isNative } from "../native";
import { spaceKey } from "../spaces";
import type { Task } from "./parse";

const ON_KEY = "bobbywriter.reminders";
const AT_KEY = "bobbywriter.reminderAt";
/** Per space, so work reminders can be off while personal ones stay on. */
export const remindersOn = (space?: string) => localStorage.getItem(spaceKey(ON_KEY, space)) !== "off";
export const setRemindersOn = (on: boolean) => localStorage.setItem(spaceKey(ON_KEY), on ? "on" : "off");
/** When to remind about tasks that have a date but no time. */
export const allDayAt = () => localStorage.getItem(AT_KEY) ?? "09:00";
export const setAllDayAt = (t: string) => localStorage.setItem(AT_KEY, t);

export interface Due { id: number; at: number; title: string; body: string; noteId: string; space: string }

/** Stable 31-bit id per task, so the same task keeps the same notification. */
function hid(s: string): number {
  let h = 2166136261;
  for (let i = 0; i < s.length; i++) h = Math.imul(h ^ s.charCodeAt(i), 16777619);
  return (h >>> 1) || 1;
}

export function upcoming(tasks: (Task & { noteTitle: string; space: string })[], now = Date.now()): Due[] {
  const out: Due[] = [];
  const horizon = now + 30 * 864e5;
  for (const t of tasks) {
    if (t.done || !t.due || !remindersOn(t.space)) continue;
    const [y, m, d] = t.due.split("-").map(Number);
    const [hh, mm] = (t.time ?? allDayAt()).split(":").map(Number);
    const at = new Date(y, m - 1, d, hh, mm).getTime();
    if (at <= now + 5000 || at > horizon) continue;
    out.push({ id: hid(`${t.space}|${t.noteId}|${t.title}|${t.due}`), at, title: t.title || "Task", body: `${t.time ? "" : "Due today · "}${t.noteTitle}`, noteId: t.noteId, space: t.space });
  }
  return out.sort((a, b) => a.at - b.at).slice(0, 60);
}

/* ---------- native ---------- */
type LN = typeof import("@capacitor/local-notifications").LocalNotifications;
let ln: LN | null = null;
const native = async (): Promise<LN> => (ln ??= (await import("@capacitor/local-notifications")).LocalNotifications);

let lastSig = "";
let webTimers: number[] = [];

/** Ask once, the first time a reminder is needed. Returns whether we may notify. */
async function permitted(): Promise<boolean> {
  if (isNative()) {
    const L = await native();
    let p = await L.checkPermissions();
    if (p.display === "prompt" || p.display === "prompt-with-rationale") p = await L.requestPermissions();
    return p.display === "granted";
  }
  if (!("Notification" in window)) return false;
  if (Notification.permission === "default") await Notification.requestPermission();
  return Notification.permission === "granted";
}

export async function schedule(list: Due[]) {
  const sig = list.map((d) => `${d.id}@${d.at}:${d.title}`).join("|");
  if (sig === lastSig) return;
  lastSig = sig;
  try {
    if (isNative()) {
      const L = await native();
      const pending = await L.getPending();
      if (pending.notifications.length) await L.cancel({ notifications: pending.notifications.map((n) => ({ id: n.id })) });
      if (!list.length || !(await permitted())) return;
      await L.schedule({
        notifications: list.map((d) => ({
          id: d.id, title: d.title, body: d.body,
          schedule: { at: new Date(d.at), allowWhileIdle: true },
          extra: { noteId: d.noteId, space: d.space },
          smallIcon: "ic_stat_bw", iconColor: "#3a70b8",
        })),
      });
    } else {
      webTimers.forEach(clearTimeout);
      webTimers = [];
      if (!list.length) return;
      const soon = list.filter((d) => d.at - Date.now() < 2 ** 31 - 1);
      if (soon.length && !(await permitted())) return;
      webTimers = soon.map((d) => window.setTimeout(() => {
        const n = new Notification(d.title, { body: d.body, tag: String(d.id) });
        n.onclick = () => { focus(); dispatchEvent(new CustomEvent("bw-open-note", { detail: { noteId: d.noteId, space: d.space } })); };
      }, d.at - Date.now()));
    }
  } catch (err) {
    console.warn("reminders:", err);
  }
}

/** Tapping a notification opens its page (switching space if needed). */
export async function onReminderTap(open: (noteId: string, space?: string) => void) {
  addEventListener("bw-open-note", (e) => { const d = (e as CustomEvent<{ noteId: string; space: string }>).detail; open(d.noteId, d.space); });
  if (!isNative()) return;
  try {
    const L = await native();
    await L.addListener("localNotificationActionPerformed", (a) => {
      const x = a.notification.extra as { noteId?: string; space?: string } | undefined;
      if (x?.noteId) open(x.noteId, x.space);
    });
  } catch { /* plugin missing: nothing to listen to */ }
}

/** One-off alert (focus timer end). */
export async function notifyAt(id: number, at: number, title: string, body: string) {
  try {
    if (isNative()) {
      const L = await native();
      await L.cancel({ notifications: [{ id }] });
      if (at > Date.now() && (await permitted())) await L.schedule({ notifications: [{ id, title, body, schedule: { at: new Date(at), allowWhileIdle: true }, smallIcon: "ic_stat_bw", iconColor: "#3a70b8" }] });
    }
  } catch (err) { console.warn("notify:", err); }
}
export async function cancelNotify(id: number) {
  try { if (isNative()) await (await native()).cancel({ notifications: [{ id }] }); } catch { /* ignore */ }
}
