export type Template = "blank" | "ruled" | "grid" | "dots" | "cornell" | "staff" | "planner" | "todo" | "isometric";

export const TEMPLATES: { id: Template; name: string }[] = [
  { id: "blank", name: "Blank" }, { id: "ruled", name: "Ruled" }, { id: "grid", name: "Grid" },
  { id: "dots", name: "Dots" }, { id: "cornell", name: "Cornell" }, { id: "staff", name: "Music staff" },
  { id: "planner", name: "Week planner" }, { id: "todo", name: "To-do" }, { id: "isometric", name: "Isometric" },
];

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
  }
  ctx.restore();
}
