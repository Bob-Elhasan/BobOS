import { describe, expect, it } from "vitest";
import { paperColor } from "./brushes";

describe("paperColor", () => {
  it("flips near-black ink on dark paper only", () => {
    expect(paperColor("#14213d", true)).toBe("#e9ecf2");
    expect(paperColor("#000000", true)).toBe("#e9ecf2");
    expect(paperColor("#14213d", false)).toBe("#14213d");
  });
  it("keeps real colors", () => {
    expect(paperColor("#e5484d", true)).toBe("#e5484d");
    expect(paperColor("#3a70b8", true)).toBe("#3a70b8");
  });
});
