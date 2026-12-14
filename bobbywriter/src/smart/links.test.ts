import { describe, expect, it } from "vitest";
import { completeLink, firstLine, inkKey, openLinkAt, snippet, strokeGroups, suggestTitles, wikiLinks } from "./links";
import { newInkDoc } from "../ink/doc";
import type { Stroke } from "../ink/brushes";

const st = (id: string, x: number, y: number, brush = "ballpoint"): Stroke => ({ id, brush: brush as Stroke["brush"], color: "#000", size: 3, seed: 1, pts: [x, y, 0.5, x + 10, y + 2, 0.5, x + 20, y, 0.5] });

describe("wiki links", () => {
  it("finds unique links", () => {
    expect(wikiLinks("see [[Plan]] and [[ plan ]] and [[Ideas]]; not [[]] or [[a\nb]]")).toEqual(["Plan", "Ideas"]);
  });
  it("detects an open link at the caret", () => {
    const t = "hello [[Pro";
    expect(openLinkAt(t, t.length)).toEqual({ start: 6, query: "Pro" });
    expect(openLinkAt("done [[x]] ", 11)).toBeNull();
  });
  it("completes the link and moves the caret", () => {
    const t = "a [[Pr more";
    const r = completeLink(t, 2, 6, "Project");
    expect(r.text).toBe("a [[Project]] more");
    expect(r.caret).toBe(13);
    expect(completeLink("a [[Pr]] b", 2, 6, "Project").text).toBe("a [[Project]] b");
  });
  it("ranks prefix matches first", () => {
    expect(suggestTitles(["Meeting", "Team meeting", "Ideas", "meeting"], "mee")).toEqual(["Meeting", "Team meeting"]);
  });
});

describe("search helpers", () => {
  it("makes a snippet around the match", () => {
    const s = snippet("one two three   four five", "THREE", 4)!;
    expect(s.match).toBe("three");
    expect(s.before).toBe("…two ");
    expect(s.after).toBe(" fou…");
    expect(snippet("abc", "z")).toBeNull();
  });
  it("takes the first useful line", () => {
    expect(firstLine("\n a \n Shopping list \n eggs")).toBe("Shopping list");
    expect(firstLine("x".repeat(80), 10)).toBe("xxxxxxxxx…");
  });
});

describe("ink index", () => {
  it("changes key when strokes change", () => {
    expect(inkKey({ strokes: [st("a", 0, 0)] })).not.toBe(inkKey({ strokes: [st("b", 0, 0)] }));
  });
  it("groups writing by sheet and skips highlighter", () => {
    const doc = newInkDoc("paged");
    doc.sheets = [doc.sheets[0], { ...doc.sheets[0], id: "s2" }];
    doc.strokes = [st("a", 100, 100), st("b", 100, 1123 + 40 + 100), st("h", 100, 120, "highlighter")];
    const g = strokeGroups(doc);
    expect(g.map((x) => x.map((s) => s.id))).toEqual([["a"], ["b"]]);
    expect(strokeGroups({ ...newInkDoc("infinite"), strokes: [st("a", 0, 0)] })).toHaveLength(1);
  });
});
