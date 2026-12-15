// Tasks live in text notes as checklist lines, so they sync, search and export
// with everything else. A few plain-text tokens carry the details:
//
//   - [ ] Call Sam @2026-12-20T15:00 !2 *weekly #lynkrs
//
//   @date or @dateTtime   due date, optional time (24 h)
//   !1 !2 !3              priority: low, medium, high
//   *daily *weekdays *weekly *monthly *yearly   repeat
//
// The quick-add box understands everyday phrases ("tomorrow 3pm !!",
// "every monday", "بكرة") and writes them as these tokens.

export type Repeat = "daily" | "weekdays" | "weekly" | "monthly" | "yearly";
export const REPEATS: Repeat[] = ["daily", "weekdays", "weekly", "monthly", "yearly"];

export interface TaskFields {
  title: string;
  due?: string;   // YYYY-MM-DD
  time?: string;  // HH:MM
  prio: 0 | 1 | 2 | 3;
  repeat?: Repeat;
}
export interface Task extends TaskFields {
  noteId: string;
  line: number;
  done: boolean;
  indent: string;
}

const CHECK = /^(\s*)[-*]\s+\[( |x|X)\]\s+(.*)$/;
const DUE = /(?:^|\s)@(\d{4}-\d{2}-\d{2})(?:T(\d{2}:\d{2}))?(?=\s|$)/;
const PRIO = /(?:^|\s)!([123])(?=\s|$)/;
const REP = /(?:^|\s)\*(daily|weekdays|weekly|monthly|yearly)(?=\s|$)/;

/** Read the tokens out of a task's text. */
export function parseFields(text: string): TaskFields {
  const d = DUE.exec(text), p = PRIO.exec(text), r = REP.exec(text);
  const title = text.replace(DUE, " ").replace(PRIO, " ").replace(REP, " ").replace(/\s+/g, " ").trim();
  return { title, due: d?.[1], time: d?.[2], prio: (p ? +p[1] : 0) as TaskFields["prio"], repeat: r?.[1] as Repeat | undefined };
}

/** Write fields back as task text (tokens at the end, in a fixed order). */
export function formatFields(f: TaskFields): string {
  const parts = [f.title.trim()];
  if (f.due) parts.push(`@${f.due}${f.time ? `T${f.time}` : ""}`);
  if (f.prio) parts.push(`!${f.prio}`);
  if (f.repeat) parts.push(`*${f.repeat}`);
  return parts.join(" ");
}

/** Every checklist line in a note body (code blocks skipped). */
export function tasksIn(noteId: string, body: string): Task[] {
  const out: Task[] = [];
  let code = false;
  body.split("\n").forEach((l, i) => {
    if (/^```/.test(l)) { code = !code; return; }
    if (code) return;
    const m = CHECK.exec(l);
    if (!m) return;
    out.push({ noteId, line: i, done: m[2] !== " ", indent: m[1], ...parseFields(m[3]) });
  });
  return out;
}


/** Replace one task line's fields (and/or done state). Returns the new body, or the same body if that line is not a task. */
export function updateTask(body: string, line: number, patch: Partial<TaskFields> & { done?: boolean }): string {
  const lines = body.split("\n");
  const m = CHECK.exec(lines[line] ?? "");
  if (!m) return body;
  const f = { ...parseFields(m[3]), ...patch };
  const done = patch.done ?? m[2] !== " ";
  // Keep words the parser doesn't own (like #tags) by rebuilding from fields only when fields changed.
  const text = Object.keys(patch).some((k) => k !== "done") ? formatFields(f) : m[3];
  lines[line] = `${m[1]}- [${done ? "x" : " "}] ${text}`;
  return lines.join("\n");
}

export const removeTask = (body: string, line: number) => {
  const lines = body.split("\n");
  if (CHECK.test(lines[line] ?? "")) lines.splice(line, 1);
  return lines.join("\n");
};

/* ---------- dates ---------- */
export const ymd = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
export const fromYmd = (s: string) => { const [y, m, d] = s.split("-").map(Number); return new Date(y, m - 1, d); };
export const addDays = (s: string, n: number) => { const d = fromYmd(s); d.setDate(d.getDate() + n); return ymd(d); };
export const daysBetween = (a: string, b: string) => Math.round((fromYmd(b).getTime() - fromYmd(a).getTime()) / 864e5);

/** The next due date for a repeating task. */
export function nextDue(due: string, r: Repeat): string {
  const d = fromYmd(due);
  if (r === "daily") d.setDate(d.getDate() + 1);
  else if (r === "weekly") d.setDate(d.getDate() + 7);
  else if (r === "weekdays") do d.setDate(d.getDate() + 1); while (d.getDay() === 0 || d.getDay() === 6);
  else if (r === "monthly") { const day = d.getDate(); d.setDate(1); d.setMonth(d.getMonth() + 1); d.setDate(Math.min(day, new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate())); }
  else d.setFullYear(d.getFullYear() + 1);
  return ymd(d);
}

/**
 * Check a task off. A repeating task stays open and moves to its next date
 * (from whichever is later, its due date or today, so an overdue one catches up).
 */
export function completeTask(body: string, line: number, today: string): string {
  const t = tasksIn("", body).find((x) => x.line === line);
  if (!t) return body;
  if (t.done) return updateTask(body, line, { done: false });
  if (t.repeat) {
    let next = nextDue(t.due ?? today, t.repeat);
    while (next <= today && (t.due ?? today) < today) next = nextDue(next, t.repeat);
    return updateTask(body, line, { due: next });
  }
  return updateTask(body, line, { done: true });
}

const WD = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];
const MON = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

/** "Today", "Tomorrow", "Yesterday", "Fri", "Fri 9 Jan", "9 Jan 2027". */
export function dueLabel(due: string, today: string): string {
  const n = daysBetween(today, due);
  if (n === 0) return "Today";
  if (n === 1) return "Tomorrow";
  if (n === -1) return "Yesterday";
  const d = fromYmd(due);
  if (n > 1 && n < 7) return WD[d.getDay()];
  const t = fromYmd(today);
  return `${WD[d.getDay()]} ${d.getDate()} ${MON[d.getMonth()]}${d.getFullYear() !== t.getFullYear() ? ` ${d.getFullYear()}` : ""}`;
}

export function timeLabel(t: string): string {
  const [h, m] = t.split(":").map(Number);
  return `${((h + 11) % 12) + 1}${m ? `:${String(m).padStart(2, "0")}` : ""} ${h < 12 ? "AM" : "PM"}`;
}

/* ---------- quick add ---------- */
export interface Quick extends TaskFields { found: string[] }

const DAYS: Record<string, number> = { sun: 0, sunday: 0, mon: 1, monday: 1, tue: 2, tues: 2, tuesday: 2, wed: 3, wednesday: 3, thu: 4, thur: 4, thurs: 4, thursday: 4, fri: 5, friday: 5, sat: 6, saturday: 6 };
const MONTHS: Record<string, number> = { jan: 0, january: 0, feb: 1, february: 1, mar: 2, march: 2, apr: 3, april: 3, may: 4, jun: 5, june: 5, jul: 6, july: 6, aug: 7, august: 7, sep: 8, sept: 8, september: 8, oct: 9, october: 9, nov: 10, november: 10, dec: 11, december: 11 };
const B = "(?<![\\p{L}\\p{N}.@/_-])", E = "(?![\\p{L}\\p{N}.@/_-])"; // whole words only, not parts of "Monday.com"
const rx = (s: string) => new RegExp(`${B}(?:${s})${E}`, "iu");

/**
 * Turn "Call Sam tomorrow at 3pm !! every week" into fields. `found` lists the
 * phrases it understood, so the UI can show them as chips while you type.
 */
export function parseQuick(input: string, today: string): Quick {
  let s = ` ${input} `;
  const found: string[] = [];
  const take = (re: RegExp): RegExpExecArray | null => {
    const m = re.exec(s);
    if (m) { found.push(m[0].trim()); s = s.slice(0, m.index) + " " + s.slice(m.index + m[0].length); }
    return m;
  };
  const q: Quick = { title: "", prio: 0, found };

  // Priority: !!! / !! / ! or !high !medium !low (also the stored !1-3 form).
  let m = take(/(?:^|\s)(!{1,3}|!high|!med(?:ium)?|!low|![123])(?=\s|$)/i);
  if (m) { const t = m[1].toLowerCase(); q.prio = (t === "!!!" || t === "!high" || t === "!3" ? 3 : t === "!!" || t.startsWith("!med") || t === "!2" ? 2 : 1) as Quick["prio"]; }

  // Repeat.
  m = take(rx("every\\s+day|daily|كل\\s+يوم"));
  if (m) q.repeat = "daily";
  else if ((m = take(rx("every\\s+weekday|weekdays")))) q.repeat = "weekdays";
  else if ((m = take(rx(`every\\s+(${Object.keys(DAYS).join("|")})`)))) {
    q.repeat = "weekly";
    const wd = DAYS[m[0].trim().split(/\s+/)[1].toLowerCase()];
    q.due = nextWeekday(today, wd, true);
  } else if ((m = take(rx("every\\s+week|weekly|كل\\s+أسبوع|كل\\s+اسبوع")))) q.repeat = "weekly";
  else if ((m = take(rx("every\\s+month|monthly|كل\\s+شهر")))) q.repeat = "monthly";
  else if ((m = take(rx("every\\s+year|yearly|annually")))) q.repeat = "yearly";

  // Time: 3pm, 3:30 pm, 15:00, at 9, noon, tonight.
  m = take(rx("(?:at\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)"));
  if (m) { let h = +m[1] % 12; if (m[3].toLowerCase() === "pm") h += 12; q.time = hm(h, +(m[2] ?? 0)); }
  else if ((m = take(rx("(?:at\\s+)?([01]?\\d|2[0-3]):([0-5]\\d)")))) q.time = hm(+m[1], +m[2]);
  else if ((m = take(rx("noon|midday")))) q.time = "12:00";
  else if ((m = take(rx("at\\s+(\\d{1,2})")))) { const h = +m[1]; q.time = hm(h < 8 ? h + 12 : h, 0); }

  // Date words (English and Arabic, including Egyptian).
  if (!q.due) {
    if ((m = take(rx("today|tod|النهارده|النهاردة|اليوم")))) q.due = today;
    else if ((m = take(rx("tonight")))) { q.due = today; q.time ??= "20:00"; }
    else if ((m = take(rx("day\\s+after\\s+tomorrow|بعد\\s+بكرة|بعد\\s+بكره|بعد\\s+غد")))) q.due = addDays(today, 2);
    else if ((m = take(rx("tomorrow|tmrw?|tmw|بكرة|بكره|غدا|غداً")))) q.due = addDays(today, 1);
    else if ((m = take(rx("next\\s+week")))) q.due = nextWeekday(today, 1, true);
    else if ((m = take(rx("next\\s+month")))) { const d = fromYmd(today); d.setDate(1); d.setMonth(d.getMonth() + 1); q.due = ymd(d); }
    else if ((m = take(rx("in\\s+(\\d{1,3})\\s+(day|days|week|weeks)")))) q.due = addDays(today, +m[1] * (m[2].toLowerCase().startsWith("week") ? 7 : 1));
    else if ((m = take(rx(`(?:on\\s+)?(next\\s+)?(${Object.keys(DAYS).join("|")})`)))) q.due = nextWeekday(today, DAYS[m[2].toLowerCase()], !!m[1]);
    else if ((m = take(rx(`(\\d{1,2})\\s+(${Object.keys(MONTHS).join("|")})|(${Object.keys(MONTHS).join("|")})\\s+(\\d{1,2})`)))) {
      const day = +(m[1] ?? m[4]), mon = MONTHS[(m[2] ?? m[3]).toLowerCase()];
      const t = fromYmd(today);
      let d = new Date(t.getFullYear(), mon, day);
      if (ymd(d) < today) d = new Date(t.getFullYear() + 1, mon, day);
      q.due = ymd(d);
    } else if ((m = take(/(?:^|\s)(\d{4}-\d{2}-\d{2})(?=\s|$)/))) q.due = m[1];
  }
  // A time or a repeat with no date starts today.
  if (q.time && !q.due) q.due = today;
  if (q.repeat && !q.due) q.due = today;

  q.title = s.replace(/\s+/g, " ").replace(/^\s*(on|at|by)\s+|\s+(on|at|by)\s*$/gi, "").trim();
  return q;
}

const hm = (h: number, m: number) => `${String(h).padStart(2, "0")}:${String(m).padStart(2, "0")}`;

/** The next given weekday after today (today itself counts unless `strictlyAfter`). */
function nextWeekday(today: string, wd: number, strictlyAfter: boolean): string {
  const d = fromYmd(today);
  let n = (wd - d.getDay() + 7) % 7;
  if (n === 0 && strictlyAfter) n = 7;
  return addDays(today, n);
}

/* ---------- grouping ---------- */
export type Bucket = "overdue" | "today" | "tomorrow" | "week" | "later" | "nodate" | "done";
export const BUCKET_LABEL: Record<Bucket, string> = { overdue: "Overdue", today: "Today", tomorrow: "Tomorrow", week: "Next 7 days", later: "Later", nodate: "No date", done: "Completed" };

export function bucketOf(t: Pick<Task, "done" | "due">, today: string): Bucket {
  if (t.done) return "done";
  if (!t.due) return "nodate";
  const n = daysBetween(today, t.due);
  return n < 0 ? "overdue" : n === 0 ? "today" : n === 1 ? "tomorrow" : n < 8 ? "week" : "later";
}

/** Sort: date, then time (untimed last within a day), then priority high first. */
export const byDue = (a: TaskFields, b: TaskFields) =>
  (a.due ?? "9999").localeCompare(b.due ?? "9999") || (a.time ?? "99").localeCompare(b.time ?? "99") || b.prio - a.prio || a.title.localeCompare(b.title);
