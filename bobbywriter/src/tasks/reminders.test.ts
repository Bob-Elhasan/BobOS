import { beforeEach, describe, expect, it } from "vitest";

const mem = new Map<string, string>();
(globalThis as any).localStorage = { getItem: (k: string) => mem.get(k) ?? null, setItem: (k: string, v: string) => void mem.set(k, v), removeItem: (k: string) => void mem.delete(k) };
const { upcoming } = await import("./reminders");
const { tasksIn } = await import("./parse");

const now = new Date(2026, 11, 15, 10, 0).getTime(); // 15 Dec 2026, 10:00
const list = (body: string, space = "personal") => tasksIn("n1", body).map((t) => ({ ...t, noteTitle: "Inbox", space }));

describe("reminders", () => {
  beforeEach(() => mem.clear());
  it("schedules timed and all-day tasks in the future only", () => {
    const due = upcoming(list("- [ ] past @2026-12-15T09:00\n- [ ] later @2026-12-15T15:00\n- [ ] tomorrow @2026-12-16\n- [x] done @2026-12-16T10:00\n- [ ] undated"), now);
    expect(due.map((d) => [d.title, new Date(d.at).getHours()])).toEqual([["later", 15], ["tomorrow", 9]]);
  });
  it("uses the morning time setting and per-space switch", () => {
    mem.set("bobbywriter.reminderAt", "07:30");
    expect(new Date(upcoming(list("- [ ] x @2026-12-16"), now)[0].at).getMinutes()).toBe(30);
    mem.set("bobbywriter.reminders@lynkrs", "off");
    expect(upcoming(list("- [ ] x @2026-12-16", "lynkrs"), now)).toEqual([]);
  });
  it("gives the same task the same id, different spaces different ids", () => {
    const a = upcoming(list("- [ ] x @2026-12-16"), now)[0].id;
    expect(upcoming(list("- [ ] x @2026-12-16"), now)[0].id).toBe(a);
    expect(upcoming(list("- [ ] x @2026-12-16", "lynkrs"), now)[0].id).not.toBe(a);
  });
});
