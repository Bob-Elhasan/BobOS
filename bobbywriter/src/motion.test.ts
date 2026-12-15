import { describe, expect, it } from "vitest";
import { project, rubberband, springAt } from "./motion";

describe("motion", () => {
  it("critically damped spring settles without overshoot", () => {
    let min = Infinity;
    for (let t = 0; t < 1; t += 0.01) min = Math.min(min, springAt(t, 100, 0, 0.35, 1).x);
    expect(min).toBeGreaterThan(-0.01);
    expect(Math.abs(springAt(1, 100, 0).x)).toBeLessThan(0.5);
  });
  it("bouncy spring overshoots and keeps the initial velocity", () => {
    let min = Infinity;
    for (let t = 0; t < 1; t += 0.005) min = Math.min(min, springAt(t, 100, 0, 0.35, 0.6).x);
    expect(min).toBeLessThan(0);
    expect(springAt(0, 0, 500, 0.35, 0.8).v).toBeCloseTo(500, 5);
    expect(springAt(0, 0, 500, 0.35, 1).v).toBeCloseTo(500, 5);
  });
  it("projects a flick forward and rubberbands with diminishing pull", () => {
    expect(project(1000)).toBeCloseTo(499, 0);
    expect(project(0)).toBe(0);
    const a = rubberband(100, 500), b = rubberband(200, 500);
    expect(a).toBeLessThan(100);
    expect(b - a).toBeLessThan(a);
  });
});
