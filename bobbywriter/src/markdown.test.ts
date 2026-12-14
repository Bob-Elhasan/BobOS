import { describe, expect, it } from "vitest";
import { extractTags, renderMarkdown, titleOf, toggleTask } from "./markdown";

describe("markdown", () => {
  it("escapes HTML", () => {
    expect(renderMarkdown("<script>alert(1)</script>")).not.toContain("<script>");
  });
  it("only links http(s)", () => {
    expect(renderMarkdown("[x](javascript:alert(1))")).not.toContain("href");
    expect(renderMarkdown("[x](https://a.b)")).toContain('href="https://a.b"');
  });
  it("renders checklists with source line numbers", () => {
    const html = renderMarkdown("intro\n- [ ] one\n- [x] two");
    expect(html).toContain('data-line="1"');
    expect(html).toContain('data-line="2"');
    expect(html).toContain("checked");
  });
  it("toggles a task both ways", () => {
    expect(toggleTask("- [ ] a", 0)).toBe("- [x] a");
    expect(toggleTask("- [x] a", 0)).toBe("- [ ] a");
  });
  it("extracts Arabic and English tags but not headings", () => {
    expect(extractTags("# Title\nhello #work and #عمل")).toEqual(["work", "عمل"]);
  });
  it("derives a title", () => {
    expect(titleOf("\n## Plan\nbody")).toBe("Plan");
    expect(titleOf("- [ ] buy milk")).toBe("buy milk");
  });
});

describe("wiki links in markdown", () => {
  it("renders [[links]] safely", () => {
    const h = renderMarkdown('See [[My #1 <idea>]] and **[[Plan]]**');
    expect(h).toContain('<a class="wl" href="#" data-link="My #1 &lt;idea&gt;">My #1 &lt;idea&gt;</a>');
    expect(h).toContain('<strong><a class="wl" href="#" data-link="Plan">Plan</a></strong>');
    expect(h).not.toContain("<idea>");
  });
});
