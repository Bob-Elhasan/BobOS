/** Feeds the Android home screen widget (TodayWidget) with open, dated tasks. */
import { registerPlugin } from "@capacitor/core";
import { isNative } from "./native";
import { addDays, ymd, type Task } from "./tasks/parse";

interface WidgetPlugin {
  update(o: { tasks: string }): Promise<void>;
  pin(): Promise<{ requested: boolean; placed: number }>;
}
const W = registerPlugin<WidgetPlugin>("NoteBobWidget");

export interface WidgetTask { t: string; d: string; h: string; p: number }

/** Open tasks due within a week (or overdue). The widget picks today's itself, so it rolls over at midnight. */
export function widgetTasks(tasks: Task[], today = ymd(new Date())): WidgetTask[] {
  const until = addDays(today, 7);
  return tasks
    .filter((t) => !t.done && t.due && t.due <= until)
    .map((t) => ({ t: t.title || "Task", d: t.due!, h: t.time ?? "", p: t.prio }))
    .sort((a, b) => a.d.localeCompare(b.d) || a.h.localeCompare(b.h))
    .slice(0, 80);
}

let last = "";
export async function pushWidget(tasks: Task[]) {
  if (!isNative()) return;
  const json = JSON.stringify(widgetTasks(tasks));
  if (json === last) return;
  last = json;
  await W.update({ tasks: json }).catch(() => { last = ""; });
}

export async function pinWidget(): Promise<{ requested: boolean; placed: number } | null> {
  if (!isNative()) return null;
  return W.pin().catch(() => null);
}
