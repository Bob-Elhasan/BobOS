// Spaces: separate libraries on one device, each with its own Google Drive
// account. Every space has its own IndexedDB database and its own sync
// settings and sign-in; only the OAuth client ID is shared. "personal" uses
// the original database and setting keys, so existing notes are its notes.

export interface Space { id: string; name: string; color: string }

const LIST_KEY = "bobbywriter.spaces";
const ACTIVE_KEY = "bobbywriter.space";
export const SPACE_COLORS = ["#3a70b8", "#6e56cf", "#0f9d8a", "#e5484d", "#f5a524", "#e93d82", "#2fa84f", "#8b5e3c"];
const SEED: Space[] = [
  { id: "personal", name: "Personal", color: "#3a70b8" },
  { id: "lynkrs", name: "Lynkrs", color: "#6e56cf" },
];

export function listSpaces(): Space[] {
  try {
    const v = JSON.parse(localStorage.getItem(LIST_KEY) ?? "null") as Space[] | null;
    if (Array.isArray(v) && v.some((s) => s.id === "personal")) return v;
  } catch { /* fall through to the seed */ }
  localStorage.setItem(LIST_KEY, JSON.stringify(SEED));
  return SEED.slice();
}
const saveList = (l: Space[]) => localStorage.setItem(LIST_KEY, JSON.stringify(l));

export function activeSpace(): Space {
  const l = listSpaces();
  return l.find((s) => s.id === localStorage.getItem(ACTIVE_KEY)) ?? l.find((s) => s.id === "personal")!;
}
export const setActiveSpace = (id: string) => localStorage.setItem(ACTIVE_KEY, id);

/** IndexedDB name for a space. */
export const dbNameOf = (id: string) => (id === "personal" ? "bobbywriter" : `bobbywriter-${id}`);

/** A setting key scoped to a space. Personal keeps the original key. */
export const spaceKey = (key: string, id = activeSpace().id) => (id === "personal" ? key : `${key}@${id}`);

export function addSpace(name: string): Space {
  const l = listSpaces();
  const base = name.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "").slice(0, 24) || "space";
  let id = base;
  for (let i = 2; l.some((s) => s.id === id); i++) id = `${base}-${i}`;
  const s: Space = { id, name, color: SPACE_COLORS[l.length % SPACE_COLORS.length] };
  saveList([...l, s]);
  return s;
}
export function updateSpace(id: string, patch: Partial<Omit<Space, "id">>) {
  saveList(listSpaces().map((s) => (s.id === id ? { ...s, ...patch } : s)));
}
/** Forget a space's settings (its database is deleted by the caller). Personal cannot be removed. */
export function removeSpace(id: string) {
  if (id === "personal") return;
  saveList(listSpaces().filter((s) => s.id !== id));
  for (const k of Object.keys(localStorage)) if (k.endsWith(`@${id}`)) localStorage.removeItem(k);
  if (localStorage.getItem(ACTIVE_KEY) === id) setActiveSpace("personal");
}
