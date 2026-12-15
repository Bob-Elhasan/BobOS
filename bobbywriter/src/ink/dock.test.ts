import { describe, expect, it } from "vitest";
import { dockedAt, nearestDock } from "./dock";

describe("toolbar dock", () => {
  it("centres on the bottom edge by default", () => {
    expect(dockedAt({ edge: "bottom", along: 0.5 }, 1000, 800, 400, 50)).toEqual({ x: 300, y: 736 });
  });
  it("keeps the bar inside the area", () => {
    expect(dockedAt({ edge: "top", along: 0 }, 1000, 800, 400, 50)).toEqual({ x: 14, y: 14 });
    expect(dockedAt({ edge: "right", along: 1 }, 1000, 800, 50, 400)).toEqual({ x: 936, y: 386 });
  });
  it("picks the nearest edge, sides only when allowed", () => {
    expect(nearestDock(30, 400, 1000, 800, true).edge).toBe("left");
    expect(nearestDock(30, 400, 1000, 800, false).edge).toBe("top");
    expect(nearestDock(500, 790, 1000, 800, true)).toEqual({ edge: "bottom", along: 0.5 });
  });
});
