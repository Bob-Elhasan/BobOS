import { describe, expect, it } from "vitest";
import { bucketOf, completeTask, dueLabel, formatFields, nextDue, parseFields, parseQuick, tasksIn, timeLabel, updateTask } from "./parse";

const TODAY = "2026-12-15"; // a Tuesday

describe("task tokens", () => {
  it("reads and writes fields", () => {
    const f = parseFields("Call Sam @2026-12-20T15:00 !2 *weekly #lynkrs");
    expect(f).toEqual({ title: "Call Sam #lynkrs", due: "2026-12-20", time: "15:00", prio: 2, repeat: "weekly" });
    expect(formatFields(f)).toBe("Call Sam #lynkrs @2026-12-20T15:00 !2 *weekly");
    expect(parseFields("plain task")).toEqual({ title: "plain task", due: undefined, time: undefined, prio: 0, repeat: undefined });
  });
  it("does not treat emails or words as tokens", () => {
    expect(parseFields("mail bob@x.com about it!").title).toBe("mail bob@x.com about it!");
  });
  it("finds tasks, skipping code blocks", () => {
    const body = "# Inbox\n- [ ] one @2026-12-15\n```\n- [ ] not a task\n```\n  - [x] two";
    const ts = tasksIn("n1", body);
    expect(ts.map((t) => [t.line, t.title, t.done])).toEqual([[1, "one", false], [5, "two", true]]);
  });
  it("updates a line in place and keeps indentation", () => {
    const body = "x\n  - [ ] two !1";
    expect(updateTask(body, 1, { prio: 3, due: "2026-12-16" })).toBe("x\n  - [ ] two @2026-12-16 !3");
    expect(updateTask(body, 1, { done: true })).toBe("x\n  - [x] two !1");
    expect(updateTask(body, 0, { done: true })).toBe(body);
  });
});

describe("repeats", () => {
  it("moves to the next date instead of closing", () => {
    expect(nextDue("2026-12-15", "daily")).toBe("2026-12-16");
    expect(nextDue("2026-12-18", "weekdays")).toBe("2026-12-21"); // Fri -> Mon
    expect(nextDue("2026-01-31", "monthly")).toBe("2026-02-28");
    expect(completeTask("- [ ] gym @2026-12-15 *daily", 0, TODAY)).toBe("- [ ] gym @2026-12-16 *daily");
    expect(completeTask("- [ ] pay rent @2026-10-01 *monthly", 0, TODAY)).toBe("- [ ] pay rent @2027-01-01 *monthly");
    expect(completeTask("- [ ] once", 0, TODAY)).toBe("- [x] once");
    expect(completeTask("- [x] once", 0, TODAY)).toBe("- [ ] once");
  });
});

describe("quick add", () => {
  const q = (s: string) => { const r = parseQuick(s, TODAY); return { title: r.title, due: r.due, time: r.time, prio: r.prio, repeat: r.repeat }; };
  it("understands dates, times and priority", () => {
    expect(q("Call Sam tomorrow at 3pm !!")).toEqual({ title: "Call Sam", due: "2026-12-16", time: "15:00", prio: 2, repeat: undefined });
    expect(q("Brief review fri 10:30")).toMatchObject({ title: "Brief review", due: "2026-12-18", time: "10:30" });
    expect(q("Pitch next monday !high")).toMatchObject({ title: "Pitch", due: "2026-12-21", prio: 3 });
    expect(q("Invoice 20 jan")).toMatchObject({ title: "Invoice", due: "2027-01-20" });
    expect(q("Dentist dec 18 9am")).toMatchObject({ title: "Dentist", due: "2026-12-18", time: "09:00" });
    expect(q("Report in 3 days")).toMatchObject({ title: "Report", due: "2026-12-18" });
    expect(q("Standup at 9")).toMatchObject({ title: "Standup", due: TODAY, time: "09:00" });
  });
  it("understands repeats", () => {
    expect(q("Gym every day 7am")).toMatchObject({ title: "Gym", repeat: "daily", due: TODAY, time: "07:00" });
    expect(q("Team sync every monday")).toMatchObject({ title: "Team sync", repeat: "weekly", due: "2026-12-21" });
    expect(q("Rent monthly")).toMatchObject({ title: "Rent", repeat: "monthly" });
  });
  it("understands Arabic day words", () => {
    expect(q("اتصل بسامي بكرة")).toMatchObject({ title: "اتصل بسامي", due: "2026-12-16" });
    expect(q("اجتماع النهارده 5pm")).toMatchObject({ title: "اجتماع", due: TODAY, time: "17:00" });
  });
  it("leaves words alone that only contain a keyword", () => {
    expect(q("Monday.com setup")).toMatchObject({ title: "Monday.com setup" });
    expect(q("Today show notes").title).toBe("show notes");
    expect(q("Buy todays paper").title).toBe("Buy todays paper");
  });
});

describe("labels and buckets", () => {
  it("labels dates relative to today", () => {
    expect(dueLabel(TODAY, TODAY)).toBe("Today");
    expect(dueLabel("2026-12-16", TODAY)).toBe("Tomorrow");
    expect(dueLabel("2026-12-18", TODAY)).toBe("Fri");
    expect(dueLabel("2026-12-30", TODAY)).toBe("Wed 30 Dec");
    expect(dueLabel("2027-01-04", TODAY)).toBe("Mon 4 Jan 2027");
    expect(timeLabel("15:00")).toBe("3 PM");
    expect(timeLabel("00:30")).toBe("12:30 AM");
  });
  it("buckets tasks", () => {
    expect(bucketOf({ done: false, due: "2026-12-14" }, TODAY)).toBe("overdue");
    expect(bucketOf({ done: false, due: TODAY }, TODAY)).toBe("today");
    expect(bucketOf({ done: false, due: "2026-12-20" }, TODAY)).toBe("week");
    expect(bucketOf({ done: false, due: "2027-02-01" }, TODAY)).toBe("later");
    expect(bucketOf({ done: false }, TODAY)).toBe("nodate");
    expect(bucketOf({ done: true, due: TODAY }, TODAY)).toBe("done");
  });
});
