import { BRUSHES, brushDef, drawStroke, sampleStroke } from "./brushes";
import { PAPERS, type Bg, type Paper } from "./doc";
import type { InkEditor, Tool } from "./editor";
import { SHAPES } from "./shapes";

export interface Toolbar { sync(): void; closePop(): void }

export const PALETTE = [
  "#14213d", "#000000", "#ffffff", "#6b7280", "#c4c7cf", "#b3263a", "#e5484d", "#f76b15", "#f5a524", "#ffd60a",
  "#9bcd3f", "#2fa84f", "#0f9d8a", "#17b8d8", "#3a70b8", "#1e3a66", "#6e56cf", "#a855f7", "#e93d82", "#ff8fb1", "#8b5e3c", "#f6d9b4",
];

const TOOLS: [Tool, string, string][] = [
  ["pen", "✒️", "Pen"], ["eraser", "🧽", "Eraser"], ["lasso", "⭕", "Lasso"],
  ["shape", "△", "Shapes"], ["hand", "✋", "Pan"], ["laser", "🔴", "Laser"],
];
const BGS: [Bg, string][] = [["blank", "Blank"], ["ruled", "Ruled"], ["grid", "Grid"], ["dots", "Dots"]];

export function buildToolbar(root: HTMLElement, ed: InkEditor): Toolbar {
  const wrap = document.createElement("div");
  wrap.className = "ink-ui";
  wrap.innerHTML = `
    <div class="ink-pop" hidden></div>
    <div class="ink-bar">
      <div class="ink-group tools">${TOOLS.map(([t, ic, l]) => `<button data-tool="${t}" title="${l}"><span class="ic">${ic}</span><span class="lbl">${l}</span></button>`).join("")}</div>
      <div class="ink-group">
        <button data-pop="color" class="swatch-btn" title="Color"><span class="sw"></span></button>
        <input type="range" class="size" title="Size" />
        <span class="size-val"></span>
      </div>
      <div class="ink-group">
        <button data-act="undo" title="Undo (Ctrl+Z, or tap with two fingers)">↶</button>
        <button data-act="redo" title="Redo (Ctrl+Shift+Z, or tap with three fingers)">↷</button>
        <button data-pop="menu" title="Page and gestures">⋯</button>
      </div>
    </div>`;
  root.appendChild(wrap);
  const pop = wrap.querySelector<HTMLElement>(".ink-pop")!;
  const bar = wrap.querySelector<HTMLElement>(".ink-bar")!;
  const size = wrap.querySelector<HTMLInputElement>(".size")!;
  let open: string | null = null;
  let slot: 1 | 2 = 1;

  const closePop = () => { open = null; pop.hidden = true; pop.innerHTML = ""; };

  function sync() {
    const p = ed.prefs;
    wrap.querySelectorAll<HTMLElement>("[data-tool]").forEach((b) => b.classList.toggle("on", b.dataset.tool === p.tool));
    const penLbl = wrap.querySelector<HTMLElement>('[data-tool="pen"] .lbl')!;
    penLbl.textContent = brushDef(p.brush).name;
    const shapeIc = wrap.querySelector<HTMLElement>('[data-tool="shape"] .ic')!;
    shapeIc.textContent = SHAPES.find((s) => s.id === p.shape)!.icon;
    const sw = wrap.querySelector<HTMLElement>(".sw")!;
    const b = brushDef(p.brush);
    sw.style.background = b.fixedColor ? "conic-gradient(red, yellow, lime, cyan, blue, magenta, red)"
      : b.two ? `linear-gradient(135deg, ${p.color} 50%, ${p.color2} 50%)` : p.color;
    const showSize = p.tool !== "hand" && p.tool !== "lasso";
    size.hidden = !showSize;
    wrap.querySelector<HTMLElement>(".size-val")!.hidden = !showSize;
    if (p.tool === "eraser") { size.min = "8"; size.max = "90"; size.step = "1"; size.value = String(p.eraser); }
    else { size.min = String(b.min); size.max = String(b.max); size.step = "0.5"; size.value = String(ed.size); }
    wrap.querySelector<HTMLElement>(".size-val")!.textContent = (+size.value).toFixed(size.step === "1" ? 0 : 1).replace(/\.0$/, "");
    wrap.querySelector<HTMLButtonElement>('[data-act="undo"]')!.disabled = !ed.canUndo;
    wrap.querySelector<HTMLButtonElement>('[data-act="redo"]')!.disabled = !ed.canRedo;
  }

  size.addEventListener("input", () => {
    if (ed.prefs.tool === "eraser") ed.setPref("eraser", +size.value);
    else ed.setSize(+size.value);
  });

  const colorButtons = (current: string, attr: string) =>
    PALETTE.map((c) => `<button class="c${c.toLowerCase() === current.toLowerCase() ? " on" : ""}" ${attr}="${c}" style="background:${c}" title="${c}"></button>`).join("");

  function render(kind: string) {
    const p = ed.prefs;
    if (kind === "brushes") {
      pop.innerHTML = `<div class="pop-title">Inks and pens</div><div class="brush-list">${BRUSHES.map((b) => `
        <button class="brush${b.id === p.brush ? " on" : ""}" data-brush="${b.id}">
          <canvas width="260" height="56" data-prev="${b.id}"></canvas>
          <span><strong>${b.name}</strong><em>${b.hint}${b.pressure ? " · pressure" : ""}</em></span>
        </button>`).join("")}</div>`;
      pop.querySelectorAll<HTMLCanvasElement>("canvas[data-prev]").forEach((c) => {
        const id = c.dataset.prev as typeof p.brush;
        const d = brushDef(id);
        const ctx = c.getContext("2d")!;
        ctx.scale(2, 2);
        const dark = PAPERS[ed.paper].dark;
        const col = d.fixedColor ? "#000" : p.color;
        drawStroke(ctx, sampleStroke(id, dark && col === "#14213d" ? "#ffffff" : col, p.color2, Math.min(d.size, 11), 130, 28), { scale: 2, dark });
      });
    } else if (kind === "color") {
      const b = brushDef(p.brush);
      const cur = slot === 2 && b.two ? p.color2 : p.color;
      pop.innerHTML = `<div class="pop-title">Color</div>
        ${b.two ? `<div class="slots"><button data-slot="1" class="${slot === 1 ? "on" : ""}"><i style="background:${p.color}"></i>Color 1</button><button data-slot="2" class="${slot === 2 ? "on" : ""}"><i style="background:${p.color2}"></i>Color 2</button></div>` : ""}
        ${b.fixedColor ? '<div class="note">Rainbow ink picks its own colors.</div>' : ""}
        <div class="palette">${colorButtons(cur, "data-color")}</div>
        <label class="row">Custom <input type="color" data-custom value="${cur}" /></label>`;
    } else if (kind === "shapes") {
      pop.innerHTML = `<div class="pop-title">Shapes (drawn with the current ink)</div><div class="shape-grid">${SHAPES.map((s) => `<button class="${s.id === p.shape ? "on" : ""}" data-shape="${s.id}"><span>${s.icon}</span>${s.name}</button>`).join("")}</div>`;
    } else if (kind === "eraser") {
      pop.innerHTML = `<div class="pop-title">Eraser</div><div class="note">Removes whole strokes the eraser touches. Use the size slider to change its reach. A pen's eraser end or barrel button erases too.</div>`;
    } else if (kind === "menu") {
      pop.innerHTML = `
        <div class="pop-title">Page</div>
        <div class="seg">${BGS.map(([id, n]) => `<button data-bg="${id}" class="${ed.bg === id ? "on" : ""}">${n}</button>`).join("")}</div>
        <div class="seg">${(Object.keys(PAPERS) as Paper[]).map((id) => `<button data-paper="${id}" class="${ed.paper === id ? "on" : ""}"><i style="background:${PAPERS[id].bg}"></i>${PAPERS[id].name}</button>`).join("")}</div>
        <div class="pop-title">Input</div>
        <label class="row"><input type="checkbox" data-toggle="fingerDraws" ${p.fingerDraws ? "checked" : ""}> Finger draws (off: finger pans, pen draws)</label>
        <label class="row"><input type="checkbox" data-toggle="holdSelect" ${p.holdSelect ? "checked" : ""}> Circle and hold to select</label>
        <label class="row"><input type="checkbox" data-toggle="holdLine" ${p.holdLine ? "checked" : ""}> Hold at the end to straighten a line</label>
        <label class="row">Smoothing <input type="range" min="0" max="0.8" step="0.05" value="${p.stabilizer}" data-stab></label>
        <div class="pop-title">View</div>
        <div class="seg"><button data-act="zout">−</button><button data-act="zin">+</button><button data-act="z100">100%</button><button data-act="fit">Fit</button></div>
        <div class="pop-title">Page actions</div>
        <div class="seg"><button data-act="paste" ${ed.clipboardSize ? "" : "disabled"}>Paste</button><button data-act="png">Export PNG</button><button data-act="clear" class="danger">Clear page</button></div>
        <div class="note">Gestures: two-finger tap undoes, three-finger tap redoes, pinch zooms, one finger pans. Draw a circle around ink and hold still to select it. Keys: P pen, E eraser, L lasso, S shape, H pan, Space+drag pans.</div>`;
    }
    pop.hidden = false;
    // Keep the popover above the bar.
    pop.style.bottom = `${bar.offsetHeight + 18}px`;
  }

  function toggle(kind: string) {
    if (open === kind) return closePop();
    open = kind;
    render(kind);
  }

  wrap.addEventListener("pointerdown", (e) => e.stopPropagation());
  wrap.addEventListener("click", (e) => {
    const el = (e.target as HTMLElement).closest<HTMLElement>("button, input");
    if (!el) return;
    const d = el.dataset;
    if (d.tool) {
      const t = d.tool as Tool;
      const was = ed.prefs.tool === t;
      ed.setTool(t);
      if (t === "pen") was ? toggle("brushes") : closePop();
      else if (t === "shape") toggle("shapes");
      else if (t === "eraser") was ? toggle("eraser") : closePop();
      else closePop();
    } else if (d.pop === "color") toggle("color");
    else if (d.pop === "menu") toggle("menu");
    else if (d.brush) { ed.setPref("brush", d.brush as never); ed.setPref("tool", "pen"); closePop(); }
    else if (d.slot) { slot = d.slot === "2" ? 2 : 1; render("color"); }
    else if (d.color) {
      if (slot === 2 && brushDef(ed.prefs.brush).two) ed.setPref("color2", d.color); else ed.setPref("color", d.color);
      render("color");
    } else if (d.shape) { ed.setPref("shape", d.shape as never); ed.setPref("tool", "shape"); closePop(); }
    else if (d.bg) { ed.setBg(d.bg as Bg); render("menu"); }
    else if (d.paper) { ed.setPaper(d.paper as Paper); render("menu"); }
    else if (d.act) {
      const a = d.act;
      if (a === "undo") ed.undo();
      else if (a === "redo") ed.redo();
      else if (a === "zin") ed.zoomBy(1.25);
      else if (a === "zout") ed.zoomBy(0.8);
      else if (a === "z100") ed.resetView();
      else if (a === "fit") ed.fit();
      else if (a === "paste") { ed.paste(); closePop(); }
      else if (a === "png") ed.exportPng();
      else if (a === "clear") { if (confirm("Clear everything on this page? You can undo it.")) { ed.clearPage(); closePop(); } }
    } else if (d.toggle) ed.setPref(d.toggle as "fingerDraws", (el as HTMLInputElement).checked as never);
  });
  wrap.addEventListener("input", (e) => {
    const el = e.target as HTMLInputElement;
    if (el.dataset.custom !== undefined) {
      if (slot === 2 && brushDef(ed.prefs.brush).two) ed.setPref("color2", el.value); else ed.setPref("color", el.value);
    } else if (el.dataset.stab !== undefined) ed.setPref("stabilizer", +el.value);
  });

  return { sync, closePop };
}
