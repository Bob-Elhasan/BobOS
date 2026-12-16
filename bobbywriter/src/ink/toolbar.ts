import { BRUSHES, brushDef, drawStroke, sampleStroke, type BrushId } from "./brushes";
import { FORMATS, PAPERS, STICKY_COLORS, formatName, hasSheets, type Bg, type Paper } from "./doc";
import { STICKERS, type InkEditor, type Tool } from "./editor";
import { importPdf } from "./pdf";
import { SHAPES } from "./shapes";
import { ask, askText } from "../dialogs";
import { icon } from "../icons";
import { TEMPLATES, type Template } from "./templates";
import { drawTemplateTiles, formatTiles, paperSwatches, templateTiles } from "./pickers";
import { makeDockable } from "./dock";

export interface Toolbar { sync(): void; closePop(): void; openLayersFor(): void; toggleCollapsed(): void }

export const PALETTE = [
  "#14213d", "#000000", "#ffffff", "#6b7280", "#c4c7cf", "#b3263a", "#e5484d", "#f76b15", "#f5a524", "#ffd60a",
  "#9bcd3f", "#2fa84f", "#0f9d8a", "#17b8d8", "#3a70b8", "#1e3a66", "#6e56cf", "#a855f7", "#e93d82", "#ff8fb1", "#8b5e3c", "#f6d9b4",
];

const TOOLS: [Tool, string, string][] = [
  ["pen", "pen", "Pen"], ["eraser", "eraser", "Eraser"], ["lasso", "lasso", "Lasso"], ["shape", "shapes", "Shapes"],
  ["text", "text", "Text"], ["sticker", "sticker", "Sticker"], ["sticky", "sticky", "Sticky note"], ["check", "checkbox", "Checkbox"], ["hand", "hand", "Pan"], ["laser", "laser", "Laser"],
];
const tplName = (id?: Template) => TEMPLATES.find((t) => t.id === id)?.name ?? "Blank";
const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/"/g, "&quot;");

export function buildToolbar(root: HTMLElement, ed: InkEditor): Toolbar {
  const wrap = document.createElement("div");
  wrap.className = "ink-ui";
  wrap.innerHTML = `
    <div class="ink-pop" hidden></div>
    <div class="ink-bar">
      <button class="ink-grip" title="Drag to move the toolbar. Double-tap to send it home." aria-label="Move toolbar"><i></i></button>
      <div class="ink-group tools">${TOOLS.map(([t, ic, l]) => `<button data-tool="${t}" title="${l}"><span class="ic">${icon(ic, 20)}</span><span class="lbl">${l}</span></button>`).join("")}</div>
      <div class="ink-group">
        <button data-pop="color" class="swatch-btn" title="Color"><span class="sw"></span></button>
        <input type="range" class="size" title="Size" />
        <span class="size-val"></span>
      </div>
      <div class="ink-group favs"></div>
      <div class="ink-group acts">
        <button data-act="ruler" title="Ruler (R)">${icon("ruler", 20)}</button>
        <button data-act="zoom" title="Zoom box for small writing (Z)">${icon("zoom", 20)}</button>
        <button data-pop="insert" title="Insert image, PDF, recognized text">${icon("plus", 20)}</button>
        <button data-pop="layers" title="Layers">${icon("layers", 20)}</button>
        <button data-pop="sheets" class="paged-only" title="Pages">${icon("pages", 20)}</button>
        <span class="sep"></span>
        <button data-act="undo" title="Undo (Ctrl+Z, or tap with two fingers)">${icon("undo", 20)}</button>
        <button data-act="redo" title="Redo (Ctrl+Shift+Z, or tap with three fingers)">${icon("redo", 20)}</button>
        <button data-pop="menu" title="Page, paper, pen and export">${icon("more", 20)}</button>
      </div>
      <button class="ink-collapse" data-act="collapse" title="Collapse the toolbar" aria-label="Collapse the toolbar">${icon("collapse", 18)}</button>
    </div>
    <input type="file" class="file-img" accept="image/*" hidden>
    <input type="file" class="file-pdf" accept="application/pdf" hidden>`;
  root.appendChild(wrap);
  const pop = wrap.querySelector<HTMLElement>(".ink-pop")!;
  const bar = wrap.querySelector<HTMLElement>(".ink-bar")!;
  const size = wrap.querySelector<HTMLInputElement>(".size")!;
  /** Popovers open on the side of the bar that faces the page. */
  const placePop = () => {
    if (pop.hidden) return;
    const W = wrap.clientWidth, H = wrap.clientHeight, g = 10, m = 12;
    const b = { x: bar.offsetLeft, y: bar.offsetTop, w: bar.offsetWidth, h: bar.offsetHeight };
    const t = new DOMMatrixReadOnly(getComputedStyle(bar).transform);
    b.x += t.m41; b.y += t.m42;
    const pw = pop.offsetWidth, ph = pop.offsetHeight;
    const edge = docker?.dock().edge ?? "bottom";
    let x: number, y: number;
    if (edge === "left" || edge === "right") {
      x = edge === "left" ? b.x + b.w + g : b.x - pw - g;
      y = Math.min(Math.max(m, b.y + b.h / 2 - ph / 2), Math.max(m, H - ph - m));
    } else {
      x = Math.min(Math.max(m, b.x + b.w / 2 - pw / 2), Math.max(m, W - pw - m));
      y = edge === "top" ? b.y + b.h + g : b.y - ph - g;
    }
    pop.style.left = `${x}px`; pop.style.top = `${y}px`;
    pop.style.maxHeight = `${Math.max(160, edge === "top" ? H - y - m : edge === "bottom" ? b.y - g - m : H - 2 * m)}px`;
    pop.dataset.edge = edge;
  };
  let docker: ReturnType<typeof makeDockable> | null = null;
  docker = makeDockable(wrap, bar, wrap.querySelector<HTMLElement>(".ink-grip")!, placePop);
  const fileImg = wrap.querySelector<HTMLInputElement>(".file-img")!;
  const filePdf = wrap.querySelector<HTMLInputElement>(".file-pdf")!;
  let open: string | null = null;
  let slot: 1 | 2 = 1;
  let favHold = 0;
  let menuTab: "page" | "paper" | "input" | "more" = "page";
  let tplTarget = 0;

  const closePop = () => { open = null; pop.hidden = true; pop.innerHTML = ""; };

  function sync() {
    const p = ed.prefs;
    wrap.querySelectorAll<HTMLElement>("[data-tool]").forEach((b) => b.classList.toggle("on", b.dataset.tool === p.tool));
    wrap.querySelector<HTMLElement>('[data-tool="pen"] .lbl')!.textContent = brushDef(p.brush).name;
    wrap.querySelector<HTMLElement>('[data-tool="shape"] .ic')!.innerHTML = icon(p.shape === "auto" ? "shapes" : SHAPES.find((s) => s.id === p.shape)!.icon, 20);
    const sw = wrap.querySelector<HTMLElement>(".sw")!;
    const b = brushDef(p.brush);
    sw.style.background = b.fixedColor ? "conic-gradient(red, yellow, lime, cyan, blue, magenta, red)"
      : b.two ? `linear-gradient(135deg, ${p.color} 50%, ${p.color2} 50%)` : p.color;
    const showSize = !["hand", "lasso", "sticker", "laser", "check", "sticky"].includes(p.tool);
    size.hidden = !showSize;
    wrap.querySelector<HTMLElement>(".size-val")!.hidden = !showSize;
    if (p.tool === "eraser") { size.min = "6"; size.max = "90"; size.step = "1"; size.value = String(p.eraser); }
    else if (p.tool === "text") { size.min = "10"; size.max = "72"; size.step = "1"; size.value = String(p.textSize); }
    else { size.min = String(b.min); size.max = String(b.max); size.step = "0.5"; size.value = String(ed.size); }
    wrap.querySelector<HTMLElement>(".size-val")!.textContent = String(+(+size.value).toFixed(1));
    wrap.querySelector<HTMLButtonElement>('[data-act="undo"]')!.disabled = !ed.canUndo;
    wrap.querySelector<HTMLButtonElement>('[data-act="redo"]')!.disabled = !ed.canRedo;
    wrap.querySelector<HTMLElement>('[data-act="ruler"]')!.classList.toggle("on", ed.rulerOn);
    wrap.querySelector<HTMLElement>('[data-act="zoom"]')!.classList.toggle("on", ed.zoomOn);
    wrap.querySelector<HTMLElement>('[data-pop="sheets"]')!.hidden = ed.layout !== "paged";
    wrap.querySelector<HTMLElement>(".favs")!.innerHTML =
      p.favorites.map((f, i) => `<button class="fav" data-fav="${i}" title="${brushDef(f.brush).name} (hold to remove)"><i style="background:${f.color}; width:${Math.min(6 + f.size, 22)}px; height:${Math.min(6 + f.size, 22)}px"></i></button>`).join("") +
      `<button data-act="addfav" title="Save the current pen as a favorite">${icon("star", 18)}</button>`;
    bar.classList.toggle("locked", ed.locked);
    const wasCollapsed = bar.classList.contains("collapsed");
    bar.classList.toggle("collapsed", p.barCollapsed);
    bar.dataset.size = p.barSize;
    const cb = wrap.querySelector<HTMLElement>(".ink-collapse")!;
    cb.innerHTML = icon(p.barCollapsed ? "uncollapse" : "collapse", 18);
    cb.title = p.barCollapsed ? "Show the full toolbar" : "Collapse the toolbar";
    if (wasCollapsed !== p.barCollapsed) docker?.place();
  }
  const toggleCollapsed = () => { closePop(); ed.setPref("barCollapsed", !ed.prefs.barCollapsed); };

  size.addEventListener("input", () => {
    const t = ed.prefs.tool;
    if (t === "eraser") ed.setPref("eraser", +size.value);
    else if (t === "text") ed.setPref("textSize", +size.value);
    else ed.setSize(+size.value);
  });

  const colorButtons = (current: string) =>
    PALETTE.map((c) => `<button class="c${c.toLowerCase() === current.toLowerCase() ? " on" : ""}" data-color="${c}" style="background:${c}" title="${c}"></button>`).join("");
  const pageSetupHtml = () => {
    const p = ed.prefs;
    const cur = ed.sheets[ed.layout === "paged" ? ed.currentSheet() : 0];
    const groups = [...new Set(FORMATS.map((f) => f.group))];
    const fmt = p.pageFormat;
    void groups;
    return `<div class="pop-title">Page size</div>
      ${formatTiles(fmt, p.landscape, p.customMm)}
      ${fmt === "custom" ? `<div class="custom-mm"><label>Width <input type="number" min="30" max="2000" value="${p.customMm[0]}" data-mm="0"> mm</label><label>Height <input type="number" min="30" max="2000" value="${p.customMm[1]}" data-mm="1"> mm</label></div>` : ""}
      <div class="segc"><button data-orient="p" class="${p.landscape ? "" : "on"}">${icon("portrait", 18)} Portrait</button><button data-orient="l" class="${p.landscape ? "on" : ""}">${icon("landscape", 18)} Landscape</button></div>
      ${ed.layout === "paged"
        ? `<div class="pop-title">Apply size to</div>
           <div class="segc"><button data-act="fmt-this">This page</button><button data-act="fmt-all">All pages</button></div>
           <div class="note">This page is ${esc(cur ? formatName(cur) : "")}. New pages use the size above.</div>
           <div class="pop-title">Scroll direction</div>
           <div class="segc"><button data-flow="vertical" class="${ed.flow === "vertical" ? "on" : ""}">${icon("flowV", 18)} Vertical</button><button data-flow="horizontal" class="${ed.flow === "horizontal" ? "on" : ""}">${icon("flowH", 18)} Horizontal</button></div>`
        : `<div class="note">The page is ${esc(cur ? formatName(cur) : "")} wide and grows down as you write. It scrolls up and down only. PDF export cuts it into pages of this size.</div>`}`;
  };
  const toggleRow = (key: string, on: boolean, label: string, sub = "") => `<label class="row sw"><span>${label}${sub ? `<small>${sub}</small>` : ""}</span><input type="checkbox" class="switch" data-toggle="${key}" ${on ? "checked" : ""}></label>`;

  function render(kind: string) {
    const p = ed.prefs;
    let html = "";
    if (kind === "brushes") {
      html = `<div class="pop-title">Inks and pens</div><div class="brush-list">${BRUSHES.map((b) => `
        <button class="brush${b.id === p.brush ? " on" : ""}" data-brush="${b.id}">
          <canvas width="260" height="56" data-prev="${b.id}"></canvas>
          <span><strong>${b.name}</strong><em>${b.hint}${b.pressure ? " · pressure" : ""}</em></span>
        </button>`).join("")}</div>
        <div class="pop-title">Pressure</div>
        <div class="seg">${(["soft", "linear", "firm"] as const).map((c) => `<button data-curve="${c}" class="${p.curve === c ? "on" : ""}">${c === "soft" ? "Soft (light hand)" : c === "firm" ? "Firm (heavy hand)" : "Linear"}</button>`).join("")}</div>`;
    } else if (kind === "color") {
      const b = brushDef(p.brush);
      const cur = slot === 2 && b.two ? p.color2 : p.color;
      html = `<div class="pop-title">Color</div>
        ${b.two ? `<div class="slots"><button data-slot="1" class="${slot === 1 ? "on" : ""}"><i style="background:${p.color}"></i>Color 1</button><button data-slot="2" class="${slot === 2 ? "on" : ""}"><i style="background:${p.color2}"></i>Color 2</button></div>` : ""}
        ${b.fixedColor ? '<div class="note">Rainbow ink picks its own colors.</div>' : ""}
        <div class="palette">${colorButtons(cur)}</div>
        <label class="row">Custom <input type="color" data-custom value="${cur}" /></label>`;
    } else if (kind === "shapes") {
      html = `<div class="pop-title">Shapes (drawn with the current ink)</div>
        <div class="shape-grid">${SHAPES.map((s) => `<button class="${s.id === p.shape ? "on" : ""}" data-shape="${s.id}">${icon(s.icon, 20)}${s.name}</button>`).join("")}</div>
        ${toggleRow("shapeFill", p.shapeFill, "Fill closed shapes")}
        ${toggleRow("snap", p.snap, "Snap shapes to the grid")}
        <div class="note">Auto: draw freehand and it becomes a clean line, rectangle, ellipse or polygon. With the pen, hold at the end of a stroke to do the same.</div>`;
    } else if (kind === "eraser") {
      html = `<div class="pop-title">Eraser</div>
        <div class="seg"><button data-emode="stroke" class="${p.eraserMode === "stroke" ? "on" : ""}">Whole stroke</button><button data-emode="pixel" class="${p.eraserMode === "pixel" ? "on" : ""}">Pixel (cuts strokes)</button></div>
        <div class="note">A pen's eraser end or barrel button erases too. Locked and hidden layers are never erased.</div>`;
    } else if (kind === "stickers") {
      html = `<div class="pop-title">Stickers</div><div class="stickers">${STICKERS.map((s) => `<button data-sticker="${s}" class="${s === p.sticker ? "on" : ""}">${s}</button>`).join("")}</div>
        <div class="note">Tap the page to place. Select with the lasso to move or resize.</div>`;
    } else if (kind === "stickies") {
      html = `<div class="pop-title">Sticky note color</div><div class="sticky-colors">${STICKY_COLORS.map((c) => `<button data-stickycol="${c.id}" class="${c.id === p.sticky ? "on" : ""}" title="${c.name}" aria-label="${c.name}"><i style="background:${c.fill};--edge:${c.edge}"></i></button>`).join("")}</div>
        <div class="note">Tap the page to add a note and type, or write on it with the pen. The lasso moves a note with its ink.</div>`;
    } else if (kind === "insert") {
      html = `<div class="pop-title">Insert</div>
        <div class="seg"><button data-act="img">${icon("image")} Image</button><button data-act="pdf">${icon("file")} PDF pages</button><button data-act="ocr">${icon("scan")} Recognize text</button></div>
        <div class="note">Recognize text reads the selection, or the whole page, in English and Arabic.</div>`;
    } else if (kind === "layers") {
      const layers = ed.layers.slice().reverse();
      html = `<div class="pop-title">Layers (top first)</div><div class="layers">${layers.map((l) => `
        <div class="layer${l.id === ed.activeLayer ? " on" : ""}">
          <button data-layer-act="active" data-id="${l.id}" class="lname">${esc(l.name)}</button>
          <button data-layer-act="vis" data-id="${l.id}" title="Show or hide">${icon(l.visible ? "eye" : "eyeOff", 16)}</button>
          <button data-layer-act="lock" data-id="${l.id}" title="Lock">${icon(l.locked ? "lock" : "unlock", 16)}</button>
          <button data-layer-act="up" data-id="${l.id}" title="Up">${icon("up", 16)}</button>
          <button data-layer-act="down" data-id="${l.id}" title="Down">${icon("down", 16)}</button>
          <button data-layer-act="rename" data-id="${l.id}" title="Rename">${icon("edit", 16)}</button>
          ${ed.hasSelection ? `<button data-layer-act="moveto" data-id="${l.id}" title="Move selection here">${icon("moveTo", 16)}</button>` : ""}
          <button data-layer-act="del" data-id="${l.id}" class="danger" title="Delete layer and its content">${icon("trash", 16)}</button>
        </div>`).join("")}</div>
        <div class="seg"><button data-act="addlayer">+ New layer</button></div>
        <div class="note">New ink goes on the highlighted layer. ${ed.hasSelection ? "The arrow moves the current selection to that layer." : ""}</div>`;
    } else if (kind === "sheets") {
      const cur = ed.currentSheet();
      html = `<div class="pop-title">Pages</div><div class="sheets">${ed.sheets.map((s, i) => `
        <div class="sheet-row${i === cur ? " on" : ""}">
          <button data-sheet-act="go" data-i="${i}" class="sthumb"><canvas data-sheet="${i}"></canvas><span>${i + 1}</span></button>
          <div class="sheet-btns">
            <small class="fmt">${esc(formatName(s))}</small>
            ${s.pdf ? "" : `<button class="tplbtn" data-sheet-act="tpl" data-i="${i}">${icon("pages", 15)}<span>${esc(tplName(s.template))}</span>${icon("right", 14)}</button>`}
            <div class="seg"><button data-sheet-act="up" data-i="${i}" title="Move up">${icon("up", 16)}</button><button data-sheet-act="down" data-i="${i}" title="Move down">${icon("down", 16)}</button><button data-sheet-act="add" data-i="${i}" title="Add a page after this one">${icon("plus", 16)}</button><button data-sheet-act="del" data-i="${i}" class="danger" title="Delete page">${icon("trash", 16)}</button></div>
          </div>
        </div>`).join("")}</div>
        <div class="note">New pages: ${esc(FORMATS.find((f) => f.id === p.pageFormat)?.name ?? "A4")} ${p.landscape ? "landscape" : "portrait"}. Change it under More, Page.</div>`;
    } else if (kind === "tplsheet") {
      const s = ed.sheets[tplTarget];
      html = `<div class="pop-head"><button class="backbtn" data-pop="sheets">${icon("back", 16)} Pages</button><b>Paper for page ${tplTarget + 1}</b></div>
        ${templateTiles(s?.template, "data-sheettpl")}`;
    } else if (kind === "menu") {
      const cur = ed.sheets[ed.layout === "paged" ? ed.currentSheet() : 0];
      const tabs: [typeof menuTab, string][] = [["page", "Page"], ["paper", "Paper"], ["input", "Pen & touch"], ["more", "More"]];
      html = `<div class="segc tabs" role="tablist">${tabs.map(([id, n]) => `<button role="tab" data-mtab="${id}" class="${menuTab === id ? "on" : ""}" aria-selected="${menuTab === id}">${n}</button>`).join("")}</div>`;
      if (menuTab === "page") {
        html += `<div class="pop-title">Layout</div>
          <div class="layouts">
            <button data-layout="paged" class="${ed.layout === "paged" ? "on" : ""}">${icon("paged", 24)}<b>Pages</b><small>Separate sheets</small></button>
            <button data-layout="endless" class="${ed.layout === "endless" ? "on" : ""}">${icon("endless", 24)}<b>Endless</b><small>Scrolls down</small></button>
            <button data-layout="infinite" class="${ed.layout === "infinite" ? "on" : ""}">${icon("infinite", 24)}<b>Infinite</b><small>Any direction</small></button>
          </div>
          ${hasSheets(ed.document) ? pageSetupHtml() : `<div class="note">The infinite canvas has no edges. Pick its background under Paper.</div>`}
          <div class="pop-title">Zoom</div>
          <div class="segc"><button data-act="zout" aria-label="Zoom out">−</button><button data-act="z100">Reset</button><button data-act="fit">Fit</button><button data-act="zin" aria-label="Zoom in">+</button></div>`;
      } else if (menuTab === "paper") {
        html += `<div class="pop-title">Color</div>${paperSwatches(ed.paper)}`;
        if (ed.layout === "infinite") html += `<div class="pop-title">Background</div>${templateTiles(ed.bg as Template, "data-bg", ["blank", "ruled", "grid", "dots"])}`;
        else {
          html += `<div class="pop-title">${ed.layout === "paged" ? "Template for this page" : "Template"}</div>${templateTiles(cur?.template, "data-tpl")}`;
          if (ed.layout === "paged" && ed.sheets.length > 1) html += `<div class="segc"><button data-act="tpl-all">Use ${esc(tplName(cur?.template))} on all pages</button></div>`;
        }
      } else if (menuTab === "input") {
        html += `<div class="grp">
            ${toggleRow("holdLine", p.holdLine, "Hold to make shapes", "Draw, then keep the pen still: lines go straight, loops become circles, boxes and triangles")}
            ${toggleRow("squareCheck", p.squareCheck, "Small squares become checkboxes")}
            ${toggleRow("fingerDraws", p.fingerDraws, "Finger draws", "Off: one finger scrolls and only the pen draws")}
          </div>
          <div class="pop-title">Circle something and hold</div>
          <div class="segc"><button data-loop="shape" class="${p.loopHold === "shape" ? "on" : ""}">Makes a shape</button><button data-loop="select" class="${p.loopHold === "select" ? "on" : ""}">Selects it</button></div>
          <div class="note">${p.loopHold === "shape" ? "If the loop goes around ink, a Select instead button shows up for a few seconds. The Lasso tool always selects." : "Loops you hold select what is inside. Hold other strokes to clean them up."}</div>
          <div class="pop-title">Smoothing</div>
          <label class="row slider"><small>Raw</small><input type="range" min="0" max="0.8" step="0.05" value="${p.stabilizer}" data-stab><small>Smooth</small></label>
          <button class="rowbtn" data-act="stylus">${icon("stylus", 18)}<span>Pen buttons, gestures and Pen Lab</span>${icon("right", 16)}</button>`;
      } else {
        html += `<div class="pop-title">Toolbar size</div>
          <div class="segc">${(["s", "m", "l"] as const).map((z) => `<button data-barsize="${z}" class="${p.barSize === z ? "on" : ""}">${z === "s" ? "Small" : z === "m" ? "Medium" : "Large"}</button>`).join("")}</div>
          <button class="rowbtn" data-act="collapse">${icon(p.barCollapsed ? "uncollapse" : "collapse", 18)}<span>${p.barCollapsed ? "Show the full toolbar" : "Collapse the toolbar"}</span></button>
          <div class="pop-title">Page</div>
          <div class="grp list">
            <button class="rowbtn" data-act="lock">${icon(ed.locked ? "unlock" : "lock", 18)}<span>${ed.locked ? "Unlock page" : "Lock page"}</span></button>
            <button class="rowbtn" data-act="paste" ${ed.clipboardSize ? "" : "disabled"}>${icon("copy", 18)}<span>Paste</span></button>
            <button class="rowbtn" data-act="png">${icon("image", 18)}<span>Export image</span></button>
            <button class="rowbtn" data-act="pdfout">${icon("file", 18)}<span>Export PDF</span></button>
            <button class="rowbtn danger" data-act="clear">${icon("trash", 18)}<span>Clear page</span></button>
          </div>
          <div class="note">Two-finger tap undoes, three-finger tap redoes, pinch zooms. Keys: P pen, E eraser, L lasso, S shape, T text, H pan, R ruler, Z zoom box.</div>`;
      }
    }
    pop.innerHTML = html;
    pop.hidden = false;
    placePop();
    requestAnimationFrame(placePop);
    if (kind === "brushes") {
      pop.querySelectorAll<HTMLCanvasElement>("canvas[data-prev]").forEach((c) => {
        const id = c.dataset.prev as BrushId;
        const d = brushDef(id);
        const ctx = c.getContext("2d")!;
        ctx.scale(2, 2);
        const dark = PAPERS[ed.paper].dark;
        const col = d.fixedColor ? "#000" : p.color;
        drawStroke(ctx, sampleStroke(id, dark && col === "#14213d" ? "#ffffff" : col, p.color2, Math.min(d.size, 11), 130, 28), { scale: 2, dark });
      });
    }
    if (kind === "menu" || kind === "tplsheet") drawTemplateTiles(pop, ed.paper);
    if (kind === "sheets") {
      pop.querySelectorAll<HTMLCanvasElement>("canvas[data-sheet]").forEach((c) => {
        const i = +c.dataset.sheet!;
        const s = ed.sheets[i];
        const h = 84, w = Math.round((h * s.w) / s.h);
        const t = ed.sheetThumb(i, w * 2, h * 2);
        c.width = t.width; c.height = t.height;
        c.style.width = w + "px"; c.style.height = h + "px";
        c.getContext("2d")!.drawImage(t, 0, 0);
      });
    }
  }

  function toggle(kind: string) {
    if (open === kind) return closePop();
    open = kind;
    render(kind);
  }
  const rerender = () => open && render(open);

  wrap.addEventListener("pointerdown", (e) => {
    e.stopPropagation();
    const f = (e.target as HTMLElement).closest<HTMLElement>("[data-fav]");
    if (f) {
      favHold = window.setTimeout(() => {
        favHold = -1;
        void ask("Remove this favorite pen?", { ok: "Remove", danger: true }).then((ok) => ok && ed.removeFavorite(+f.dataset.fav!));
      }, 600);
    }
  });
  wrap.addEventListener("pointerup", () => { if (favHold > 0) clearTimeout(favHold); });
  wrap.addEventListener("contextmenu", (e) => {
    const f = (e.target as HTMLElement).closest<HTMLElement>("[data-fav]");
    if (f) { e.preventDefault(); ed.removeFavorite(+f.dataset.fav!); }
  });
  wrap.addEventListener("click", async (e) => {
    const el = (e.target as HTMLElement).closest<HTMLElement>("button, input");
    if (!el) return;
    const d = el.dataset;
    if (d.tool) {
      const t = d.tool as Tool;
      const was = ed.prefs.tool === t;
      ed.setTool(t);
      if (t === "pen") was ? toggle("brushes") : closePop();
      else if (t === "shape") toggle("shapes");
      else if (t === "sticker") toggle("stickers");
      else if (t === "sticky") toggle("stickies");
      else if (t === "eraser") was ? toggle("eraser") : closePop();
      else closePop();
    } else if (d.pop) { if (el.classList.contains("backbtn")) { open = d.pop; render(d.pop); } else toggle(d.pop); }
    else if (d.mtab) { menuTab = d.mtab as typeof menuTab; render("menu"); pop.scrollTop = 0; }
    else if (d.fmt) {
      ed.setPref("pageFormat", d.fmt);
      if (ed.layout === "endless") ed.setSheetFormat(-1, d.fmt, ed.prefs.landscape);
      rerender();
    }
    else if (d.tpl) {
      const t = d.tpl as Template;
      if (ed.layout === "paged") ed.setSheetTemplate(ed.currentSheet(), t);
      else { ed.setSheetTemplate(0, t); ed.setPref("pageTemplate", t); }
      rerender();
    }
    else if (d.sheettpl) { ed.setSheetTemplate(tplTarget, d.sheettpl as Template); open = "sheets"; render("sheets"); }
    else if (d.loop) { ed.setPref("loopHold", d.loop as "shape"); rerender(); }
    else if (d.barsize) { ed.setPref("barSize", d.barsize as "m"); docker?.place(); rerender(); }
    else if (d.fav) {
      if (favHold === -1) { favHold = 0; return; }
      ed.useFavorite(+d.fav);
    }
    else if (d.brush) { ed.setPref("brush", d.brush as BrushId); ed.setPref("tool", "pen"); closePop(); }
    else if (d.curve) { ed.setPref("curve", d.curve as "soft"); rerender(); }
    else if (d.slot) { slot = d.slot === "2" ? 2 : 1; render("color"); }
    else if (d.color) {
      if (slot === 2 && brushDef(ed.prefs.brush).two) ed.setPref("color2", d.color); else ed.setPref("color", d.color);
      render("color");
    } else if (d.shape) { ed.setPref("shape", d.shape as never); ed.setPref("tool", "shape"); rerender(); }
    else if (d.emode) { ed.setPref("eraserMode", d.emode as "stroke"); rerender(); }
    else if (d.stickycol) { ed.setPref("sticky", d.stickycol); ed.setPref("tool", "sticky"); closePop(); }
    else if (d.sticker) { ed.setPref("sticker", d.sticker); ed.setPref("tool", "sticker"); closePop(); }
    else if (d.bg) { ed.setBg(d.bg as Bg); rerender(); }
    else if (d.paper) { ed.setPaper(d.paper as Paper); rerender(); }
    else if (d.layout) { ed.setLayout(d.layout as "paged"); rerender(); }
    else if (d.orient) {
      ed.setPref("landscape", d.orient === "l");
      if (ed.layout === "endless") ed.setSheetFormat(-1, ed.prefs.pageFormat, ed.prefs.landscape);
      rerender();
    } else if (d.flow) { ed.setFlow(d.flow as "vertical"); rerender(); }
    else if (d.layerAct) {
      const id = d.id!;
      const l = ed.layers.find((x) => x.id === id)!;
      const a = d.layerAct;
      if (a === "active") ed.setActiveLayer(id);
      else if (a === "vis") ed.updateLayer(id, { visible: !l.visible });
      else if (a === "lock") ed.updateLayer(id, { locked: !l.locked });
      else if (a === "up") ed.moveLayer(id, 1);
      else if (a === "down") ed.moveLayer(id, -1);
      else if (a === "moveto") ed.moveSelectionToLayer(id);
      else if (a === "rename") { void askText("Rename layer", l.name, { ok: "Rename" }).then((n) => { if (n) { ed.updateLayer(id, { name: n }); rerender(); } }); }
      else if (a === "del") { void ask(`Delete "${l.name}"?`, { message: "Everything on this layer goes with it. You can undo.", ok: "Delete layer", danger: true }).then((ok) => { if (ok) { ed.deleteLayer(id); rerender(); } }); }
      rerender();
    } else if (d.sheetAct) {
      const i = +d.i!;
      const a = d.sheetAct;
      if (a === "go") { ed.jumpToSheet(i); closePop(); return; }
      if (a === "tpl") { tplTarget = i; open = "tplsheet"; render("tplsheet"); return; }
      if (a === "up") ed.moveSheet(i, -1);
      else if (a === "down") ed.moveSheet(i, 1);
      else if (a === "add") {
        ed.addSheet(i, ed.sheets[i]?.template);
      } else if (a === "del") { void ask(`Delete page ${i + 1}?`, { message: "Everything on it goes too. You can undo.", ok: "Delete page", danger: true }).then((ok) => { if (ok) { ed.deleteSheet(i); rerender(); } }); }
      rerender();
    } else if (d.act) {
      const a = d.act;
      if (a === "undo") ed.undo();
      else if (a === "redo") ed.redo();
      else if (a === "ruler") ed.toggleRuler();
      else if (a === "zoom") ed.toggleZoom();
      else if (a === "addfav") ed.addFavorite();
      else if (a === "collapse") toggleCollapsed();
      else if (a === "tpl-all") { const t = ed.sheets[ed.currentSheet()]?.template ?? "blank"; ed.sheets.forEach((_, k) => ed.setSheetTemplate(k, t)); ed.toast("Applied to all pages"); rerender(); }
      else if (a === "addlayer") { ed.addLayer(); rerender(); }
      else if (a === "zin") ed.zoomBy(1.25);
      else if (a === "zout") ed.zoomBy(0.8);
      else if (a === "z100") ed.resetView();
      else if (a === "fit") ed.fit();
      else if (a === "lock") { ed.setLocked(!ed.locked); rerender(); }
      else if (a === "paste") { ed.paste(); closePop(); }
      else if (a === "png") void ed.exportPng();
      else if (a === "fmt-this") { ed.setSheetFormat(ed.currentSheet(), ed.prefs.pageFormat, ed.prefs.landscape); rerender(); }
      else if (a === "fmt-all") { ed.setSheetFormat(-1, ed.prefs.pageFormat, ed.prefs.landscape); rerender(); }
      else if (a === "pdfout") void ed.exportPdf();
      else if (a === "img") { closePop(); fileImg.click(); }
      else if (a === "pdf") { closePop(); filePdf.click(); }
      else if (a === "stylus") { closePop(); root.dispatchEvent(new CustomEvent("open-stylus", { bubbles: true })); }
      else if (a === "ocr") { closePop(); root.dispatchEvent(new CustomEvent("ink-ocr", { bubbles: true })); }
      else if (a === "clear") { closePop(); void ask("Clear this page?", { message: "Everything on it is removed. You can undo.", ok: "Clear page", danger: true }).then((ok) => ok && ed.clearPage()); }
    } else if (d.toggle) ed.setPref(d.toggle as "fingerDraws", (el as HTMLInputElement).checked as never);
  });
  wrap.addEventListener("change", (e) => {
    const el = e.target as HTMLSelectElement;
    if (el.dataset.mm !== undefined) {
      const mm = ed.prefs.customMm.slice() as [number, number];
      mm[+el.dataset.mm] = Math.min(2000, Math.max(30, +el.value || 30));
      ed.setPref("customMm", mm);
      if (ed.layout === "endless") ed.setSheetFormat(-1, "custom", ed.prefs.landscape);
    }
  });
  wrap.addEventListener("input", (e) => {
    const el = e.target as HTMLInputElement;
    if (el.dataset.custom !== undefined) {
      if (slot === 2 && brushDef(ed.prefs.brush).two) ed.setPref("color2", el.value); else ed.setPref("color", el.value);
    } else if (el.dataset.stab !== undefined) ed.setPref("stabilizer", +el.value);
  });
  fileImg.addEventListener("change", async () => {
    const f = fileImg.files?.[0];
    fileImg.value = "";
    if (f) await ed.insertImage(f);
  });
  filePdf.addEventListener("change", async () => {
    const f = filePdf.files?.[0];
    filePdf.value = "";
    if (!f) return;
    ed.toast("Importing PDF…");
    try {
      const sheets = await importPdf(f, (n, t) => ed.toast(`Importing page ${n} of ${t}`));
      if (ed.layout !== "paged") { ed.setLayout("paged"); }
      const blankOnly = ed.sheets.length === 1 && !ed.document.strokes.length && !ed.document.objects.length && !ed.sheets[0].pdf;
      if (blankOnly) ed.document.sheets = [];
      ed.addSheets(sheets);
      ed.resetView();
      ed.toast(`Imported ${sheets.length} pages`);
    } catch (err) {
      ed.toast("Could not read that PDF");
      console.error(err);
    }
  });

  return { sync, closePop, toggleCollapsed, openLayersFor: () => { open = "layers"; render("layers"); } };
}
