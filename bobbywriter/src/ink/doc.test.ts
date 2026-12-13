import { describe, expect, it } from "vitest";
import { SHEET_GAP, fitEndless, newInkDoc, normalizeInk, sheetIndexAt, sheetRects, sizeFor, type Sheet } from "./doc";

const sheet = (w: number, h: number, extra: Partial<Sheet> = {}): Sheet => ({ id: Math.random().toString(36), w, h, template: "blank", ...extra });
const stroke = (y: number) => ({ id: "s" + y, brush: "ballpoint" as const, color: "#000", size: 2, seed: 1, pts: [0, y, 0.5, 10, y + 1, 0.5] });

describe("page formats", () => {
  it("sizes A4 at 96 dpi and swaps for landscape", () => {
    expect(sizeFor("a4", false)).toEqual({ w: 794, h: 1123 });
    expect(sizeFor("a4", true)).toEqual({ w: 1123, h: 794 });
    expect(sizeFor("custom", false, [100, 50])).toEqual({ w: 378, h: 189 });
  });
});

describe("sheet layout", () => {
  const sheets = [sheet(100, 200), sheet(300, 100)];
  it("stacks vertically, centered on x = 0", () => {
    const r = sheetRects({ layout: "paged", flow: "vertical", sheets });
    expect(r.map((x) => [x.x, x.y])).toEqual([[-50, 0], [-150, 200 + SHEET_GAP]]);
  });
  it("lays out side by side when horizontal", () => {
    const r = sheetRects({ layout: "paged", flow: "horizontal", sheets });
    expect(r.map((x) => [x.x, x.y])).toEqual([[0, 0], [100 + SHEET_GAP, 0]]);
    expect(sheetIndexAt({ layout: "paged", flow: "horizontal" }, r, { x0: 150, y0: 10, x1: 160, y1: 20 })).toBe(1);
    expect(sheetIndexAt({ layout: "paged", flow: "horizontal" }, r, { x0: 900, y0: 10, x1: 910, y1: 20 })).toBe(-1);
  });
});

describe("endless page", () => {
  it("starts one page tall and grows in page steps with room to spare", () => {
    const col = [sheet(794, 1123, { unit: 1123 })];
    expect(fitEndless({ strokes: [], objects: [] }, col)[0].h).toBe(1123);
    expect(fitEndless({ strokes: [stroke(1000)], objects: [] }, col)[0].h).toBe(2246);
    expect(fitEndless({ strokes: [stroke(3000)], objects: [] }, col)[0].h).toBe(4492);
  });
  it("normalizes an endless doc into a single fitted column", () => {
    const d = normalizeInk({ ...newInkDoc("endless"), strokes: [stroke(1500)] });
    expect(d.sheets).toHaveLength(1);
    expect(d.sheets[0].unit).toBe(1123);
    expect(d.sheets[0].h).toBe(2246);
  });
});
