import { describe, expect, it } from "vitest";
import { circleHitsStroke, isClosedLoop, pointInPoly, shareInside, straightness } from "./geometry";

const circle = (n: number, r: number, gapDeg = 0) =>
  Array.from({ length: n }, (_, i) => {
    const a = (i / (n - 1)) * (Math.PI * 2 - (gapDeg * Math.PI) / 180);
    return { x: 200 + r * Math.cos(a), y: 200 + r * Math.sin(a) };
  });

describe("geometry", () => {
  it("detects a drawn circle as a loop", () => {
    expect(isClosedLoop(circle(60, 80))).toBe(true);
    expect(isClosedLoop(circle(60, 80, 20))).toBe(true); // sloppy close
  });
  it("does not treat an arc, a line or a tiny scribble as a loop", () => {
    expect(isClosedLoop(circle(60, 80, 200))).toBe(false);
    expect(isClosedLoop(Array.from({ length: 40 }, (_, i) => ({ x: i * 10, y: 0 })))).toBe(false);
    expect(isClosedLoop(circle(30, 6))).toBe(false);
  });
  it("scores straightness", () => {
    expect(straightness(Array.from({ length: 20 }, (_, i) => ({ x: i, y: i * 0.01 })))).toBeGreaterThan(0.99);
    expect(straightness(circle(40, 50))).toBeLessThan(0.1);
  });
  it("point in polygon and selection share", () => {
    const poly = circle(40, 100);
    expect(pointInPoly(200, 200, poly)).toBe(true);
    expect(pointInPoly(400, 400, poly)).toBe(false);
    expect(shareInside([200, 200, 0.5, 210, 205, 0.5], poly)).toBe(1);
    expect(shareInside([400, 400, 0.5, 410, 405, 0.5], poly)).toBe(0);
  });
  it("eraser circle hit test", () => {
    const s = [0, 0, 0.5, 100, 0, 0.5];
    expect(circleHitsStroke(s, 50, 8, 10)).toBe(true);
    expect(circleHitsStroke(s, 50, 30, 10)).toBe(false);
  });
});

import { recognizeShape } from "./geometry";
describe("shape recognition", () => {
  const wobble = (pts: { x: number; y: number }[]) => pts.map((p, i) => ({ x: p.x + Math.sin(i) * 1.5, y: p.y + Math.cos(i * 1.3) * 1.5 }));
  const edge = (a: { x: number; y: number }, b: { x: number; y: number }, n = 15) =>
    Array.from({ length: n }, (_, i) => ({ x: a.x + ((b.x - a.x) * i) / n, y: a.y + ((b.y - a.y) * i) / n }));
  it("line", () => expect(recognizeShape(wobble(edge({ x: 0, y: 0 }, { x: 200, y: 40 })))?.kind).toBe("line"));
  it("rectangle", () => {
    const c = [{ x: 0, y: 0 }, { x: 200, y: 0 }, { x: 200, y: 120 }, { x: 0, y: 120 }, { x: 0, y: 2 }];
    const pts = wobble(c.slice(0, -1).flatMap((p, i) => edge(p, c[i + 1])));
    expect(recognizeShape(pts)?.kind).toBe("rect");
  });
  it("triangle", () => {
    const c = [{ x: 100, y: 0 }, { x: 200, y: 160 }, { x: 0, y: 160 }, { x: 98, y: 3 }];
    const r = recognizeShape(wobble(c.slice(0, -1).flatMap((p, i) => edge(p, c[i + 1]))));
    expect(r?.kind).toBe("poly");
    expect(r && r.kind === "poly" ? r.pts.length : 0).toBe(4);
  });
  it("ellipse", () => {
    const pts = Array.from({ length: 60 }, (_, i) => ({ x: 100 + Math.cos((i / 59) * Math.PI * 2) * 90, y: 100 + Math.sin((i / 59) * Math.PI * 2) * 50 }));
    expect(recognizeShape(wobble(pts))?.kind).toBe("ellipse");
  });
  it("open scribble is not a shape", () => {
    const pts = Array.from({ length: 40 }, (_, i) => ({ x: i * 6, y: Math.sin(i / 2) * 40 }));
    expect(recognizeShape(pts)).toBe(null);
  });
});

import { eraseSplit } from "./geometry";
describe("pixel eraser", () => {
  it("cuts a line in two", () => {
    const runs = eraseSplit([0, 0, 0.5, 100, 0, 0.5], 50, 0, 5);
    expect(runs?.length).toBe(2);
    expect(runs![0][runs![0].length - 3]).toBeLessThan(46);
    expect(runs![1][0]).toBeGreaterThan(54);
  });
  it("misses", () => expect(eraseSplit([0, 0, 0.5, 100, 0, 0.5], 50, 30, 5)).toBe(null));
});
