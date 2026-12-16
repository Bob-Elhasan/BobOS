// Visual pickers shared by the page menu and the new page dialog: page sizes as
// little proportional sheets, paper colors as swatches, and paper templates as
// real thumbnails instead of drop-downs.

import { FORMATS, PAPERS, sizeFor, type Paper } from "./doc";
import { GROUPS, TEMPLATES, drawTemplate, type Template } from "./templates";
import { icon } from "../icons";

const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/"/g, "&quot;");
const tplName = (id: Template) => TEMPLATES.find((t) => t.id === id)?.name ?? id;

/** Page sizes, grouped, each drawn as a sheet in its real proportions. */
export function formatTiles(cur: string, landscape: boolean, custom: [number, number], attr = "data-fmt"): string {
  const groups = [...new Set(FORMATS.map((f) => f.group))];
  return groups.map((g) => `<div class="pk-group"><div class="pk-label">${g}</div><div class="pk-formats">${FORMATS.filter((f) => f.group === g).map((f) => {
    const { w, h } = sizeFor(f.id, landscape, custom);
    const k = 40 / Math.max(w, h);
    const mm = f.id === "custom" ? `${custom[0]} × ${custom[1]}` : `${Math.round(f.mm[0])} × ${Math.round(f.mm[1])}`;
    return `<button ${attr}="${f.id}" class="pk-fmt${f.id === cur ? " on" : ""}" aria-pressed="${f.id === cur}">
      <span class="pk-sheet"><i style="width:${Math.round(w * k)}px;height:${Math.round(h * k)}px"></i></span>
      <b>${esc(f.name)}</b><small>${mm} mm</small></button>`;
  }).join("")}</div></div>`).join("");
}

/** Paper colors as round swatches with their names. */
export function paperSwatches(cur: Paper, attr = "data-paper"): string {
  const ids = Object.keys(PAPERS) as Paper[];
  const light = ids.filter((id) => !PAPERS[id].dark), dark = ids.filter((id) => PAPERS[id].dark);
  const row = (list: Paper[]) => list.map((id) => `<button ${attr}="${id}" class="pk-paper${id === cur ? " on" : ""}" aria-pressed="${id === cur}" aria-label="${PAPERS[id].name} paper">
      <i style="background:${PAPERS[id].bg}">${id === cur ? icon("check", 16) : ""}</i><span>${PAPERS[id].name}</span></button>`).join("");
  return `<div class="pk-papers">${row(light)}</div><div class="pk-label">Dark</div><div class="pk-papers">${row(dark)}</div>`;
}

/** Template thumbnails, grouped. Call drawTemplateTiles() after inserting to paint them. */
export function templateTiles(cur: Template | undefined, attr = "data-tpl", only?: Template[]): string {
  const groups = only ? [["", only] as [string, Template[]]] : GROUPS;
  return groups.map(([g, ids]) => `<div class="pk-group">${g ? `<div class="pk-label">${g}</div>` : ""}<div class="pk-tpls">${ids.map((id) =>
    `<button ${attr}="${id}" class="pk-tpl${id === cur ? " on" : ""}" aria-pressed="${id === cur}"><canvas data-tplprev="${id}" width="104" height="136"></canvas><span>${esc(tplName(id))}</span></button>`).join("")}</div></div>`).join("");
}

const cache = new Map<string, string>();
/** Paint every template thumbnail inside root on the given paper. */
export function drawTemplateTiles(root: HTMLElement, paper: Paper) {
  const p = PAPERS[paper];
  root.querySelectorAll<HTMLCanvasElement>("canvas[data-tplprev]").forEach((c) => {
    const id = c.dataset.tplprev as Template;
    const key = `${id}:${paper}`;
    let url = cache.get(key);
    if (!url) {
      const ctx = c.getContext("2d")!;
      ctx.fillStyle = p.bg;
      ctx.fillRect(0, 0, c.width, c.height);
      // A page at a small scale: 0.26 of real size, so lines keep their spacing feel.
      ctx.save();
      ctx.scale(0.26, 0.26);
      drawTemplate(ctx, id, 0, 0, c.width / 0.26, c.height / 0.26, p.line.replace(/[\d.]+\)$/, (m) => `${Math.min(1, parseFloat(m) * 2.4)})`), p.accent);
      ctx.restore();
      url = c.toDataURL();
      cache.set(key, url);
    } else {
      const img = new Image();
      img.onload = () => c.getContext("2d")!.drawImage(img, 0, 0);
      img.src = url;
    }
  });
}
