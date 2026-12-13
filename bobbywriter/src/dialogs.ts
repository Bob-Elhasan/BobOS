// In-app replacements for prompt(), confirm() and alert(). The browser ones
// are drawn by the system (a dark Android dialog on the tablet) and block the
// page; these match the app and return promises.

const esc = (s: string) => s.replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]!);

interface Opts { ok?: string; cancel?: string; danger?: boolean; message?: string }

function open<T>(
  html: string,
  onOk: (wrap: HTMLElement) => T,
  onCancel: T,
  focus?: string,
): Promise<T> {
  return new Promise((resolve) => {
    // A dialog replaces any open menu.
    document.querySelectorAll(".ctx").forEach((m) => m.remove());
    const wrap = document.createElement("div");
    wrap.className = "modal dialog";
    wrap.innerHTML = `<form class="sheet small" novalidate>${html}</form>`;
    document.body.appendChild(wrap);
    const form = wrap.querySelector("form")!;
    const prevFocus = document.activeElement as HTMLElement | null;
    const done = (v: T) => {
      removeEventListener("keydown", key, true);
      wrap.remove();
      prevFocus?.focus?.({ preventScroll: true });
      resolve(v);
    };
    const key = (e: KeyboardEvent) => { if (e.key === "Escape") { e.preventDefault(); e.stopPropagation(); done(onCancel); } };
    addEventListener("keydown", key, true);
    form.addEventListener("submit", (e) => { e.preventDefault(); done(onOk(wrap)); });
    wrap.addEventListener("pointerdown", (e) => { if (e.target === wrap) done(onCancel); });
    wrap.querySelector("[data-cancel]")?.addEventListener("click", () => done(onCancel));
    requestAnimationFrame(() => {
      const el = wrap.querySelector<HTMLElement>(focus ?? "[data-ok]");
      el?.focus();
      if (el instanceof HTMLInputElement) el.select();
    });
  });
}

const buttons = (o: Opts, fallbackOk: string) =>
  `<div class="actions">${o.cancel === "" ? "" : `<button type="button" data-cancel>${esc(o.cancel ?? "Cancel")}</button>`}<button type="submit" data-ok class="${o.danger ? "danger-solid" : "primary"}">${esc(o.ok ?? fallbackOk)}</button></div>`;

/** Ask for a line of text. Resolves the trimmed text, or null when cancelled or left empty. */
export function askText(title: string, value = "", o: Opts & { placeholder?: string } = {}): Promise<string | null> {
  return open(
    `<h3>${esc(title)}</h3>${o.message ? `<p class="hint">${esc(o.message)}</p>` : ""}
     <input type="text" dir="auto" value="${esc(value)}" placeholder="${esc(o.placeholder ?? "")}" autocomplete="off" enterkeyhint="done">
     ${buttons(o, value ? "Save" : "Create")}`,
    (w) => w.querySelector("input")!.value.trim() || null,
    null,
    "input",
  );
}

/** Ask yes or no. */
export function ask(title: string, o: Opts = {}): Promise<boolean> {
  return open(`<h3>${esc(title)}</h3>${o.message ? `<p class="hint">${esc(o.message)}</p>` : ""}${buttons(o, "OK")}`, () => true, false);
}

/** Tell the user something. */
export function tell(title: string, message = ""): Promise<void> {
  return open(`<h3>${esc(title)}</h3>${message ? `<p class="hint">${esc(message)}</p>` : ""}${buttons({ cancel: "" }, "OK")}`, () => undefined, undefined);
}
