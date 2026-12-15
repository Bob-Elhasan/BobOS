import { describe, expect, it } from "vitest";
import { parseQuickLink } from "./quick";

describe("quick links", () => {
  it("reads launcher shortcut links", () => {
    expect(parseQuickLink("notebob://quick")).toEqual({ kind: "note", as: undefined });
    expect(parseQuickLink("notebob://quick/text")).toEqual({ kind: "note", as: "text" });
    expect(parseQuickLink("NOTEBOB://task")).toEqual({ kind: "task" });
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
