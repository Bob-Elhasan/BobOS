export type Template =
  | "blank" | "ruled" | "grid" | "dots" | "cornell" | "staff" | "planner" | "todo" | "isometric"
  | "narrow" | "wide" | "margin" | "smallgrid" | "engineering" | "finedots" | "hex"
  | "handwriting" | "calligraphy" | "storyboard" | "daily" | "month" | "meeting" | "columns";

export const TEMPLATES: { id: Template; name: string }[] = [
  { id: "blank", name: "Blank" }, { id: "ruled", name: "Ruled" }, { id: "grid", name: "Grid" },
  { id: "dots", name: "Dots" }, { id: "cornell", name: "Cornell" }, { id: "staff", name: "Music staff" },
  { id: "planner", name: "Week planner" }, { id: "todo", name: "To-do" }, { id: "isometric", name: "Isometric" },
  { id: "narrow", name: "College ruled" }, { id: "wide", name: "Wide ruled" }, { id: "margin", name: "Ruled with margins" },
  { id: "smallgrid", name: "Small grid" }, { id: "engineering", name: "Engineering graph" }, { id: "finedots", name: "Fine dots" },
  { id: "hex", name: "Hexagon" }, { id: "handwriting", name: "Handwriting practice" }, { id: "calligraphy", name: "Calligraphy slant" },
  { id: "storyboard", name: "Storyboard" }, { id: "daily", name: "Daily planner" }, { id: "month", name: "Month calendar" },
  { id: "meeting", name: "Meeting notes" }, { id: "columns", name: "Two columns" },
];

export const GROUPS: [string, Template[]][] = [
  ["Basics", ["blank", "ruled", "narrow", "wide", "margin", "columns"]],
  ["Grids", ["grid", "smallgrid", "engineering", "dots", "finedots", "isometric", "hex"]],
  ["Writing", ["handwriting", "calligraphy", "staff", "cornell"]],
  ["Planning", ["todo", "meeting", "daily", "planner", "month", "storyboard"]],
];
/** <option>s for a template <select>, grouped. */
export function templateOptions(cur?: Template): string {
  const name = (id: Template) => TEMPLATES.find((t) => t.id === id)?.name ?? id;
  return GROUPS.map(([g, ids]) => `<optgroup label="${g}">${ids.map((id) => `<option value="${id}" ${id === cur ? "selected" : ""}>${name(id)}</option>`).join("")}</optgroup>`).join("");
}

const G = 32;

/** Draw a sheet's template inside its rectangle (page coordinates). */
export function drawTemplate(ctx: CanvasRenderingContext2D, t: Template, x: number, y: number, w: number, h: number, line: string, accent: string) {
  ctx.save();
  ctx.beginPath();
  ctx.rect(x, y, w, h);
  ctx.clip();
  ctx.strokeStyle = line;
  ctx.fillStyle = line;
  ctx.lineWidth = 1;
  const hline = (yy: number, x0 = x, x1 = x + w) => { ctx.beginPath(); ctx.moveTo(x0, yy); ctx.lineTo(x1, yy); ctx.stroke(); };
  const vline = (xx: number, y0 = y, y1 = y + h) => { ctx.beginPath(); ctx.moveTo(xx, y0); ctx.lineTo(xx, y1); ctx.stroke(); };
  switch (t) {
    case "ruled":
      for (let yy = y + G * 3; yy < y + h - G; yy += G) hline(yy, x + 24, x + w - 24);
      ctx.strokeStyle = accent; vline(x + 72);
      break;
    case "grid":
      for (let yy = y + G; yy < y + h; yy += G) hline(yy);
      for (let xx = x + G; xx < x + w; xx += G) vline(xx);
      break;
    case "dots":
      for (let yy = y + G; yy < y + h; yy += G) for (let xx = x + G; xx < x + w; xx += G) { ctx.beginPath(); ctx.arc(xx, yy, 1.4, 0, 7); ctx.fill(); }
      break;
    case "cornell": {
      const top = y + G * 3, cue = x + w * 0.3, sum = y + h - h * 0.2;
      for (let yy = top + G; yy < sum; yy += G) hline(yy, cue, x + w - 24);
      ctx.strokeStyle = accent; ctx.lineWidth = 2;
      hline(top); vline(cue, top, sum); hline(sum);
      break;
    }
    case "staff": {
      let yy = y + G * 3;
      while (yy + 4 * 10 < y + h - G) {
        for (let k = 0; k < 5; k++) hline(yy + k * 10, x + 40, x + w - 40);
        yy += 4 * 10 + G * 2;
      }
      break;
    }
    case "planner": {
      ctx.strokeStyle = accent; ctx.lineWidth = 2;
      const top = y + G * 3, rows = 4, cw = (w - 48) / 2, rh = (h - G * 3 - 24) / rows;
      const days = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday", "Notes"];
      ctx.font = "600 13px system-ui, sans-serif";
      for (let i = 0; i < 8; i++) {
        const cx = x + 24 + (i % 2) * cw, cy = top + Math.floor(i / 2) * rh;
        ctx.strokeRect(cx + 4, cy + 4, cw - 8, rh - 8);
        ctx.fillStyle = accent; ctx.fillText(days[i], cx + 14, cy + 24);
      }
      break;
    }
    case "todo": {
      for (let yy = y + G * 3; yy < y + h - G; yy += G * 1.25) {
        ctx.strokeRect(x + 32, yy - 18, 14, 14);
        hline(yy, x + 56, x + w - 24);
      }
      break;
    }
    case "isometric": {
      const s = G, hgt = s * Math.sin(Math.PI / 3);
      for (let yy = y; yy < y + h; yy += hgt) hline(yy);
      for (let k = -h / hgt; k < w / s + h / hgt; k++) {
        ctx.beginPath(); ctx.moveTo(x + k * s, y); ctx.lineTo(x + k * s + h / Math.tan(Math.PI / 3), y + h); ctx.stroke();
        ctx.beginPath(); ctx.moveTo(x + k * s, y); ctx.lineTo(x + k * s - h / Math.tan(Math.PI / 3), y + h); ctx.stroke();
      }
      break;
    }
    case "narrow":
      for (let yy = y + G * 3; yy < y + h - G; yy += 24) hline(yy, x + 24, x + w - 24);
      ctx.strokeStyle = accent; vline(x + 64);
      break;
    case "wide":
      for (let yy = y + G * 3; yy < y + h - G; yy += 44) hline(yy, x + 24, x + w - 24);
      ctx.strokeStyle = accent; vline(x + 80);
      break;
    case "margin":
      for (let yy = y + G * 3; yy < y + h - G; yy += G) hline(yy, x + 24, x + w - 24);
      ctx.strokeStyle = accent; vline(x + 72); vline(x + w - 72); hline(y + G * 2, x + 24, x + w - 24);
      break;
    case "smallgrid":
      for (let yy = y + 16; yy < y + h; yy += 16) hline(yy);
      for (let xx = x + 16; xx < x + w; xx += 16) vline(xx);
      break;
    case "engineering": {
      const m = 16;
      ctx.globalAlpha = 0.55;
      for (let yy = y + m, i = 1; yy < y + h; yy += m, i++) if (i % 5) hline(yy);
      for (let xx = x + m, i = 1; xx < x + w; xx += m, i++) if (i % 5) vline(xx);
      ctx.globalAlpha = 1; ctx.lineWidth = 1.4;
      for (let yy = y + m * 5; yy < y + h; yy += m * 5) hline(yy);
      for (let xx = x + m * 5; xx < x + w; xx += m * 5) vline(xx);
      break;
    }
    case "finedots":
      for (let yy = y + 16; yy < y + h; yy += 16) for (let xx = x + 16; xx < x + w; xx += 16) { ctx.beginPath(); ctx.arc(xx, yy, 0.9, 0, 7); ctx.fill(); }
      break;
    case "hex": {
      const r = 18, hw = Math.sqrt(3) * r;
      for (let row = 0, cy = y; cy < y + h + r; row++, cy += r * 1.5) {
        for (let cx = x + (row % 2 ? hw / 2 : 0); cx < x + w + hw; cx += hw) {
          ctx.beginPath();
          for (let k = 0; k < 6; k++) {
            const a = Math.PI / 6 + (k * Math.PI) / 3;
            const px = cx + r * Math.cos(a), py = cy + r * Math.sin(a);
            if (k) ctx.lineTo(px, py); else ctx.moveTo(px, py);
          }
          ctx.closePath(); ctx.stroke();
        }
      }
      break;
    }
    case "handwriting": {
      // Ascender, dashed midline, baseline (accent), descender: classic writing practice.
      for (let yy = y + G * 3; yy + 48 < y + h - G; yy += 84) {
        hline(yy, x + 24, x + w - 24);
        ctx.setLineDash([6, 6]); hline(yy + 24, x + 24, x + w - 24); ctx.setLineDash([]);
        ctx.strokeStyle = accent; hline(yy + 48, x + 24, x + w - 24); ctx.strokeStyle = line;
        ctx.globalAlpha = 0.5; hline(yy + 66, x + 24, x + w - 24); ctx.globalAlpha = 1;
      }
      break;
    }
    case "calligraphy": {
      for (let yy = y + G * 3; yy + 40 < y + h - G; yy += 72) {
        hline(yy, x + 24, x + w - 24);
        ctx.strokeStyle = accent; hline(yy + 40, x + 24, x + w - 24); ctx.strokeStyle = line;
      }
      // 55 degree slant guides
      ctx.globalAlpha = 0.45;
      const dx = h / Math.tan((55 * Math.PI) / 180);
      for (let xx = x - dx; xx < x + w; xx += 40) { ctx.beginPath(); ctx.moveTo(xx + dx, y); ctx.lineTo(xx, y + h); ctx.stroke(); }
      ctx.globalAlpha = 1;
      break;
    }
    case "storyboard": {
      ctx.strokeStyle = accent; ctx.lineWidth = 2;
      const cols = w > h ? 3 : 2, rows = w > h ? 2 : 3;
      const pad = 28, cw = (w - pad * (cols + 1)) / cols, rh = (h - G * 2 - pad * (rows + 1)) / rows;
      const fh = rh * 0.68;
      for (let r = 0; r < rows; r++) for (let c = 0; c < cols; c++) {
        const fx = x + pad + c * (cw + pad), fy = y + G * 2 + pad + r * (rh + pad);
        ctx.strokeStyle = accent; ctx.lineWidth = 2; ctx.strokeRect(fx, fy, cw, fh);
        ctx.strokeStyle = line; ctx.lineWidth = 1;
        for (let yy = fy + fh + 22; yy < fy + rh; yy += 22) hline(yy, fx, fx + cw);
      }
      break;
    }
    case "daily": {
      const top = y + G * 3, left = x + 84;
      ctx.font = "600 12px system-ui, sans-serif";
      ctx.strokeStyle = accent; ctx.lineWidth = 2; hline(top, x + 24, x + w - 24); vline(left, top, y + h - G);
      ctx.lineWidth = 1;
      const hours = 16, step = (y + h - G - top) / hours;
      for (let i = 0; i < hours; i++) {
        const yy = top + i * step;
        ctx.strokeStyle = line; hline(yy + step, x + 24, x + w - 24);
        ctx.globalAlpha = 0.45; ctx.setLineDash([3, 5]); hline(yy + step / 2, left, x + w - 24); ctx.setLineDash([]); ctx.globalAlpha = 1;
        ctx.fillStyle = accent; ctx.fillText(`${String(i + 6).padStart(2, "0")}:00`, x + 30, yy + 18);
      }
      break;
    }
    case "month": {
      const top = y + G * 3, cols = 7, cw = (w - 48) / cols, rows = 6, rh = (y + h - G - top - 22) / rows;
      ctx.font = "600 12px system-ui, sans-serif";
      ctx.fillStyle = accent;
      ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"].forEach((d, i) => ctx.fillText(d, x + 24 + i * cw + 8, top + 15));
      const gy = top + 22;
      for (let r = 0; r <= rows; r++) hline(gy + r * rh, x + 24, x + w - 24);
      for (let c = 0; c <= cols; c++) vline(x + 24 + c * cw, gy, gy + rows * rh);
      ctx.strokeStyle = accent; ctx.lineWidth = 2; hline(gy, x + 24, x + w - 24);
      break;
    }
    case "meeting": {
      ctx.font = "600 12px system-ui, sans-serif";
      ctx.fillStyle = accent;
      const top = y + G * 2;
      ["Date", "Attendees", "Topic"].forEach((l, i) => { ctx.fillText(l, x + 28, top + i * G + 20); hline(top + i * G + 24, x + 110, x + w - 24); });
      const notes = top + G * 3 + 18;
      ctx.strokeStyle = accent; ctx.lineWidth = 2; hline(notes, x + 24, x + w - 24);
      const act = y + h - h * 0.24;
      ctx.lineWidth = 1; ctx.strokeStyle = line;
      for (let yy = notes + G; yy < act - 8; yy += G) hline(yy, x + 24, x + w - 24);
      ctx.strokeStyle = accent; ctx.lineWidth = 2; hline(act, x + 24, x + w - 24);
      ctx.fillText("Action items", x + 28, act + 20);
      ctx.lineWidth = 1;
      for (let yy = act + G + 14; yy < y + h - G / 2; yy += G) { ctx.strokeStyle = accent; ctx.strokeRect(x + 30, yy - 16, 13, 13); ctx.strokeStyle = line; hline(yy, x + 54, x + w - 24); }
      break;
    }
    case "columns": {
      const mid = x + w / 2;
      for (let yy = y + G * 3; yy < y + h - G; yy += G) { hline(yy, x + 24, mid - 14); hline(yy, mid + 14, x + w - 24); }
      ctx.strokeStyle = accent; vline(mid, y + G * 2, y + h - G);
      break;
    }
  }
  ctx.restore();
}
