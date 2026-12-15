import { describe, expect, it } from "vitest";
import { parseQuickLink } from "./quick";

describe("quick links", () => {
  it("reads launcher shortcut links", () => {
    expect(parseQuickLink("notebob://quick")).toEqual({ kind: "note", as: undefined });
    expect(parseQuickLink("notebob://quick/text")).toEqual({ kind: "note", as: "text" });
    expect(parseQuickLink("NOTEBOB://task")).toEqual({ kind: "task" });
    expect(parseQuickLink("notebob://tasks")).toEqual({ kind: "tasks" });
  });
  it("reads PWA shortcut query strings", () => {
    expect(parseQuickLink("https://example.test/app/?quick=ink")).toEqual({ kind: "note", as: "ink" });
    expect(parseQuickLink("./?task=1")).toEqual({ kind: "task" });
  });
  it("ignores other links", () => {
    expect(parseQuickLink("com.bobbywriter.app:/oauth2redirect?code=x")).toBeNull();
    expect(parseQuickLink("https://example.test/")).toBeNull();
  });
});

import { widgetTasks } from "./widget";
describe("widget tasks", () => {
  it("keeps open tasks due within a week, sorted", () => {
    const base = { noteId: "n", line: 0, indent: "", prio: 0 as const };
    const out = widgetTasks([
      { ...base, title: "Later", due: "2026-12-30", done: false },
      { ...base, title: "Done", due: "2026-12-15", done: true },
      { ...base, title: "Late", due: "2026-12-10", done: false },
      { ...base, title: "Call", due: "2026-12-15", time: "09:00", done: false },
      { ...base, title: "No date", done: false },
    ], "2026-12-15");
    expect(out.map((t) => t.t)).toEqual(["Late", "Call"]);
    expect(out[1]).toEqual({ t: "Call", d: "2026-12-15", h: "09:00", p: 0 });
  });
});
