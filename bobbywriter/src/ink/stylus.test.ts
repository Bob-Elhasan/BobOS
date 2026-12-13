import { describe, expect, it } from "vitest";
import type { Stroke } from "./brushes";
import { isScratch, normalizeStylus, scratchedIds, splitLines } from "./stylus";

const stroke = (id: string, pts: [number, number][]): Stroke =>
  ({ id, brush: "ballpoint", color: "#000", color2: "#000", size: 3, pts: pts.flatMap(([x, y]) => [x, y, 0.5]), seed: 1, t: 0 }) as Stroke;

const zigzag = (n: number, w = 80, h = 20) => {
  const out: { x: number; y: number }[] = [];
  for (let i = 0; i <= n * 16; i++) {
    const k = (i % 16) / 8; // 0..2
    out.push({ x: (k <= 1 ? k : 2 - k) * w, y: (i / (n * 16)) * h });
  }
  return out;
};

describe("isScratch", () => {
  it("accepts a back-and-forth scribble", () => {
    expect(isScratch(zigzag(3))).toBe(true);
  });
  it("rejects a straight line, a circle and a single wave", () => {
    expect(isScratch(Array.from({ length: 30 }, (_, i) => ({ x: i * 5, y: 0 })))).toBe(false);
    expect(isScratch(Array.from({ length: 40 }, (_, i) => ({ x: 50 + 40 * Math.cos(i / 6), y: 50 + 40 * Math.sin(i / 6) })))).toBe(false);
    expect(isScratch(zigzag(1))).toBe(false);
  });
  it("rejects a tiny scribble (a dot)", () => {
    expect(isScratch(zigzag(3, 6, 3))).toBe(false);
  });
});

describe("scratchedIds", () => {
  it("picks strokes mostly inside the scribble's box", () => {
    const a = stroke("a", [[10, 5], [60, 10]]);
    const b = stroke("b", [[300, 5], [360, 10]]);
    const c = stroke("c", [[70, 5], [200, 10], [260, 10]]); // only partly covered
    expect(scratchedIds(zigzag(3), [a, b, c])).toEqual(["a"]);
  });
});

describe("splitLines", () => {
  it("groups words by line, top to bottom, keeping drawing order", () => {
    const l2a = stroke("l2a", [[0, 100], [20, 120]]);
    const l1a = stroke("l1a", [[0, 0], [20, 20]]);
    const l1b = stroke("l1b", [[40, 2], [60, 22]]);
    const l2b = stroke("l2b", [[40, 98], [60, 118]]);
    const lines = splitLines([l2a, l1b, l1a, l2b]);
    expect(lines.map((l) => l.map((s) => s.id))).toEqual([["l1b", "l1a"], ["l2a", "l2b"]]);
  });
  it("does not merge lines through a tall stroke", () => {
    const words = [stroke("a", [[0, 0], [20, 20]]), stroke("b", [[0, 60], [20, 80]]), stroke("tall", [[40, 0], [42, 80]])];
    expect(splitLines(words).length).toBeGreaterThanOrEqual(2);
  });
});

describe("normalizeStylus", () => {
  it("fills defaults", () => {
    expect(normalizeStylus({ holdRing: false })).toMatchObject({ holdRing: false, scratchOut: true, bindings: [] });
  });
});
