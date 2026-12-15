import { beforeEach, describe, expect, it } from "vitest";

const mem = new Map<string, string>();
(globalThis as any).localStorage = {
  getItem: (k: string) => mem.get(k) ?? null,
  setItem: (k: string, v: string) => void mem.set(k, String(v)),
  removeItem: (k: string) => void mem.delete(k),
  clear: () => mem.clear(),
  key: (i: number) => [...mem.keys()][i] ?? null,
  get length() { return mem.size; },
};
// Object.keys(localStorage) is used to find a space's keys.
Object.defineProperty(globalThis, "localStorage", { value: new Proxy((globalThis as any).localStorage, { ownKeys: () => [...mem.keys()], getOwnPropertyDescriptor: () => ({ enumerable: true, configurable: true }) }) });

const S = await import("./spaces");

describe("spaces", () => {
  beforeEach(() => mem.clear());

  it("seeds Personal and Lynkrs, Personal active", () => {
    expect(S.listSpaces().map((s) => s.id)).toEqual(["personal", "lynkrs"]);
    expect(S.activeSpace().id).toBe("personal");
  });

  it("keeps Personal on the original database and keys", () => {
    expect(S.dbNameOf("personal")).toBe("bobbywriter");
    expect(S.dbNameOf("lynkrs")).toBe("bobbywriter-lynkrs");
    expect(S.spaceKey("bobbywriter.sync.pass", "personal")).toBe("bobbywriter.sync.pass");
    expect(S.spaceKey("bobbywriter.sync.pass", "lynkrs")).toBe("bobbywriter.sync.pass@lynkrs");
    S.setActiveSpace("lynkrs");
    expect(S.spaceKey("x")).toBe("x@lynkrs");
  });

  it("gives new spaces unique ids, even for non-Latin names", () => {
    expect(S.addSpace("Lynkrs").id).toBe("lynkrs-2");
    expect(S.addSpace("عمل").id).toBe("space");
    expect(S.addSpace("شغل").id).toBe("space-2");
  });

  it("removing a space drops only its own keys and falls back to Personal", () => {
    S.addSpace("Lynkrs");
    S.setActiveSpace("lynkrs");
    localStorage.setItem("k@lynkrs", "1");
    localStorage.setItem("k@lynkrs-2", "2");
    localStorage.setItem("k", "3");
    S.removeSpace("lynkrs");
    expect(localStorage.getItem("k@lynkrs")).toBeNull();
    expect(localStorage.getItem("k@lynkrs-2")).toBe("2");
    expect(localStorage.getItem("k")).toBe("3");
    expect(S.activeSpace().id).toBe("personal");
    S.removeSpace("personal");
    expect(S.listSpaces().some((s) => s.id === "personal")).toBe(true);
  });
});
