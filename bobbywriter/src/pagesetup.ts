// "New page" dialog: layout, page format, orientation, paper template, scroll direction.
// Choices are remembered as the defaults for next time.
import { FORMATS, newInkDoc, sizeFor, type Flow, type InkDoc, type Layout } from "./ink/doc";
import { loadPrefs, savePrefs, setupOf } from "./ink/editor";
import { TEMPLATES, type Template } from "./ink/templates";
import { icon } from "./icons";
import { sheet } from "./dialogs";

const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/"/g, "&quot;");
const LAYOUTS: [Layout, string, string, string][] = [
  ["paged", "paged", "Pages", "Separate sheets, like a paper notebook. Exports page by page."],
  ["endless", "endless", "Endless page", "One page width that keeps growing down as you write."],
  ["infinite", "infinite", "Infinite canvas", "No edges. Pan and write in any direction."],
];

/** Ask for a page setup and return a new ink document, or undefined if cancelled. */
export function askPageSetup(initial: Layout = "paged"): Promise<InkDoc | undefined> {
  const p = loadPrefs();
  const st = { layout: initial, format: p.pageFormat, landscape: p.landscape, template: p.pageTemplate as Template, flow: p.flow as Flow, mm: p.customMm.slice() as [number, number] };
  return new Promise((resolve) => {
    const s = sheet({ title: "New page", cls: "setup", foot: `<button data-close>Cancel</button><button class="primary" data-create>${icon("plus", 16)}<span>Create page</span></button>` });
    const preview = (id: string) => {
      const { w, h } = sizeFor(id, st.landscape, st.mm);
      const k = 44 / Math.max(w, h);
      return `<i style="width:${Math.round(w * k)}px;height:${Math.round(h * k)}px"></i>`;
    };
    const draw = () => {
      const sheets = st.layout !== "infinite";
      const keep = s.body.scrollTop;
      s.body.innerHTML = `
        <div class="layout-pick">${LAYOUTS.map(([id, ic, name, hint]) => `<button data-layout="${id}" class="${st.layout === id ? "on" : ""}">${icon(ic, 24)}<strong>${name}</strong><small>${hint}</small></button>`).join("")}</div>
        ${sheets ? `
        <h4>Format</h4>
        <div class="formats">${FORMATS.map((f) => `<button data-fmt="${f.id}" class="${st.format === f.id ? "on" : ""}" title="${f.id === "custom" ? "Your own size" : `${f.mm[0]} × ${f.mm[1]} mm`}">${preview(f.id)}<span>${esc(f.name)}</span></button>`).join("")}</div>
        ${st.format === "custom" ? `<div class="seg custom-mm"><label>Width <input type="number" min="30" max="2000" value="${st.mm[0]}" data-mm="0"> mm</label><label>Height <input type="number" min="30" max="2000" value="${st.mm[1]}" data-mm="1"> mm</label></div>` : ""}
        <div class="seg"><button data-orient="p" class="${st.landscape ? "" : "on"}">${icon("portrait")} Portrait</button><button data-orient="l" class="${st.landscape ? "on" : ""}">${icon("landscape")} Landscape</button></div>
        <h4>Paper</h4>
        <select data-tpl>${TEMPLATES.map((t) => `<option value="${t.id}" ${t.id === st.template ? "selected" : ""}>${t.name}</option>`).join("")}</select>
        ${st.layout === "paged" ? `<h4>Scroll</h4><div class="seg"><button data-flow="vertical" class="${st.flow === "vertical" ? "on" : ""}">${icon("flowV")} Vertical</button><button data-flow="horizontal" class="${st.flow === "horizontal" ? "on" : ""}">${icon("flowH")} Horizontal</button></div>` : ""}
        ` : `<p class="hint">Background and paper color are in the page's More menu.</p>`}
`;
      s.body.scrollTop = keep;
    };
    draw();
    let out: InkDoc | undefined;
    s.onClose(() => resolve(out));
    const done = (v: InkDoc | undefined) => { out = v; s.close(); };
    s.el.addEventListener("click", (e) => {
      const b = (e.target as HTMLElement).closest<HTMLElement>("button");
      if (!b) return;
      const d = b.dataset;
      if (d.layout) st.layout = d.layout as Layout;
      else if (d.fmt) st.format = d.fmt;
      else if (d.orient) st.landscape = d.orient === "l";
      else if (d.flow) st.flow = d.flow as Flow;
      else if (d.create !== undefined) {
        savePrefs({ pageFormat: st.format, landscape: st.landscape, pageTemplate: st.template, flow: st.flow, customMm: st.mm });
        return done(newInkDoc(st.layout, setupOf({ pageFormat: st.format, landscape: st.landscape, customMm: st.mm, pageTemplate: st.template }), st.flow));
      } else return;
      draw();
    });
    s.el.addEventListener("change", (e) => {
      const el = e.target as HTMLInputElement;
      if (el.dataset.tpl !== undefined) st.template = el.value as Template;
      else if (el.dataset.mm !== undefined) {
        st.mm[+el.dataset.mm] = Math.min(2000, Math.max(30, +el.value || 30));
        draw();
      }
    });
  });
}
