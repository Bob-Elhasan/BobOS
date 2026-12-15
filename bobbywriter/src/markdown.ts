// Small, safe Markdown renderer. Everything is escaped first, then a fixed set
// of constructs is turned into tags, so note content can never inject HTML.

import { parseFields, ymd } from "./tasks/parse";
import { metaHtml } from "./tasks/view";

const esc = (s: string) =>
  s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");

function inline(raw: string): string {
  // [[Page title]] links are cut out first so nothing inside them turns into a tag or emphasis.
  const links: string[] = [];
  raw = raw.replace(/\[\[([^\[\]\n]{1,120})\]\]/g, (_, t: string) => {
    const title = esc(t.trim());
    links.push(`<a class="wl" href="#" data-link="${title}">${title}</a>`);
    return `\u0000${links.length - 1}\u0000`;
  });
  let s = esc(raw);
  s = s.replace(/`([^`]+)`/g, "<code>$1</code>");
  s = s.replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>");
  s = s.replace(/(^|[^*])\*([^*\s][^*]*)\*/g, "$1<em>$2</em>");
  s = s.replace(/\[([^\]]+)\]\((https?:\/\/[^\s)]+)\)/g, '<a href="$2" target="_blank" rel="noopener noreferrer">$1</a>');
  s = s.replace(/(^|\s)#([\p{L}\p{N}_-]+)/gu, '$1<span class="tag">#$2</span>');
  return s.replace(/\u0000(\d+)\u0000/g, (_, i: string) => links[+i]);
}

/** Render Markdown to HTML. Checklist items carry data-line for toggling. */
export function renderMarkdown(src: string): string {
  const lines = src.split("\n");
  const out: string[] = [];
  let list: "ul" | "ol" | null = null;
  let para: string[] = [];
  let code: string[] | null = null;

  const closeList = () => {
    if (list) out.push(`</${list}>`);
    list = null;
  };
  const flushPara = () => {
    if (para.length) out.push(`<p dir="auto">${para.map(inline).join("<br>")}</p>`);
    para = [];
  };

  lines.forEach((line, i) => {
    if (code) {
      if (/^```/.test(line)) {
        out.push(`<pre dir="ltr"><code>${esc(code.join("\n"))}</code></pre>`);
        code = null;
      } else code.push(line);
      return;
    }
    if (/^```/.test(line)) {
      flushPara();
      closeList();
      code = [];
      return;
    }
    const h = /^(#{1,3})\s+(.*)$/.exec(line);
    if (h) {
      flushPara();
      closeList();
      out.push(`<h${h[1].length} dir="auto">${inline(h[2])}</h${h[1].length}>`);
      return;
    }
    if (/^---+\s*$/.test(line)) {
      flushPara();
      closeList();
      out.push("<hr>");
      return;
    }
    const q = /^>\s?(.*)$/.exec(line);
    if (q) {
      flushPara();
      closeList();
      out.push(`<blockquote dir="auto">${inline(q[1])}</blockquote>`);
      return;
    }
    const task = /^\s*[-*]\s+\[( |x|X)\]\s+(.*)$/.exec(line);
    const ul = /^\s*[-*]\s+(.*)$/.exec(line);
    const ol = /^\s*\d+[.)]\s+(.*)$/.exec(line);
    if (task || ul || ol) {
      flushPara();
      const kind = ol && !task && !ul ? "ol" : "ul";
      if (list !== kind) {
        closeList();
        out.push(`<${kind}>`);
        list = kind;
      }
      if (task) {
        const done = task[1] !== " ";
        // Due date, priority and repeat tokens show as chips; tapping the text opens the task's details.
        const f = parseFields(task[2]);
        const meta = f.due || f.prio || f.repeat ? `<span class="tmeta">${metaHtml({ ...f, done }, ymd(new Date()))}</span>` : "";
        out.push(
          `<li class="task${done ? " done" : ""} p${f.prio}" dir="auto"><input type="checkbox" data-line="${i}"${done ? " checked" : ""}> <span class="ttxt" data-tline="${i}">${inline(f.title)}${meta}</span></li>`,
        );
      } else out.push(`<li dir="auto">${inline((ul || ol)![1])}</li>`);
      return;
    }
    if (line.trim() === "") {
      flushPara();
      closeList();
      return;
    }
    closeList();
    para.push(line);
  });
  const open = code as string[] | null;
  if (open) out.push(`<pre dir="ltr"><code>${esc(open.join("\n"))}</code></pre>`);
  flushPara();
  closeList();
  return out.join("\n");
}

/** Flip the checkbox on a given source line. Returns the new body. */
export function toggleTask(body: string, line: number): string {
  const lines = body.split("\n");
  const l = lines[line];
  if (l === undefined) return body;
  lines[line] = /\[ \]/.test(l) ? l.replace("[ ]", "[x]") : l.replace(/\[[xX]\]/, "[ ]");
  return lines.join("\n");
}

/** Tags are #words in the note text (not headings, which need a space). */
export function extractTags(body: string): string[] {
  const set = new Set<string>();
  for (const m of body.matchAll(/(^|\s)#([\p{L}\p{N}_-]+)/gu)) set.add(m[2].toLowerCase());
  return [...set];
}

/** First non-empty line, stripped of Markdown markers, used as the title. */
export function titleOf(body: string): string {
  for (const l of body.split("\n")) {
    const t = l.replace(/^#{1,3}\s+/, "").replace(/^\s*[-*]\s+(\[[ xX]\]\s+)?/, "").trim();
    if (t) return t.slice(0, 80);
  }
  return "";
}
