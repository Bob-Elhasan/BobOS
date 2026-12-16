// Stylus settings and Pen Lab: palm and gesture options, teaching the app a
// pencil gesture (double-tap, squeeze, a side key) and a live readout of
// everything the pen reports, so we can see what an M-Pencil actually sends.

import { icon } from "./icons";
import { sheet } from "./dialogs";
import { loadPrefs, savePrefs } from "./ink/editor";
import { COMMANDS, HOLD_TOOLS, type PenBinding, type StylusPrefs } from "./ink/stylus";
import { isNative } from "./native";
import { learnNext, onPenSignal, type NativePenEvent, type PenSignal } from "./penbus";

const esc = (s: string) => s.replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]!);

export function openStylus() {
  let st: StylusPrefs = loadPrefs().stylus;
  const save = (patch: Partial<StylusPrefs>) => { st = { ...st, ...patch }; savePrefs({ stylus: st }); };
  let learning: ReturnType<typeof learnNext> | null = null;

  const s = sheet({ title: "Stylus", sub: "Palm safety, gestures, pencil commands and Pen Lab", cls: "stylus" });
  const wrap = s.el;
  s.body.innerHTML = `
    <div class="sec first"><h4>Gestures</h4><div class="st-opts"></div></div>
    <div class="sec"><h4>Pencil gestures</h4>
      <p class="hint">${isNative()
        ? "Tap Teach, then do the gesture on your pencil (double-tap, squeeze, a side button). If nothing shows up here or in Pen Lab below, your tablet keeps that gesture for itself."
        : "Pencil gestures like double-tap reach the Android app only. Here you can bind keyboard keys such as F-keys, media keys or a presenter clicker."}</p>
      <div class="st-binds"></div>
    </div>
    <div class="sec"><h4>Pen Lab</h4>
      <p class="hint">Write or hover here. Everything the pen and the system report shows up live.</p>
      <div class="lab"><canvas></canvas><div class="readout">Touch the pad with your pen</div></div>
      <ol class="log"></ol>
    </div>`;

  const opts = wrap.querySelector<HTMLElement>(".st-opts")!;
  const binds = wrap.querySelector<HTMLElement>(".st-binds")!;
  const holdSel = (key: "fingerHold" | "penButton") =>
    `<select data-hold="${key}">${HOLD_TOOLS.map(([id, n]) => `<option value="${id}" ${st[key] === id ? "selected" : ""}>${n}</option>`).join("")}</select>`;
  const drawOpts = () => {
    opts.innerHTML = `
      <label class="row"><input type="checkbox" data-opt="holdRing" ${st.holdRing ? "checked" : ""}> Hold the pen still on the page to open quick tools</label>
      <label class="row"><input type="checkbox" data-opt="scratchOut" ${st.scratchOut ? "checked" : ""}> Scribble back and forth over ink to erase it</label>
      <label class="row"><input type="checkbox" data-opt="penOnly" ${st.penOnly ? "checked" : ""}> Once I use the pen, one finger only scrolls (palm safety)</label>
      <label class="pick">Rest a finger away from the pen while writing ${holdSel("fingerHold")}</label>
      <label class="pick">While the pen's side button is held ${holdSel("penButton")}</label>
      <label class="pick">Click the side button while the pen hovers <select data-tapcmd>${COMMANDS.map(([id, n]) => `<option value="${id}" ${st.buttonTap === id ? "selected" : ""}>${n}</option>`).join("")}</select></label>`;
  };
  const cmdSel = (b: PenBinding, i: number) =>
    `<select data-cmd="${i}">${COMMANDS.map(([id, n]) => `<option value="${id}" ${b.cmd === id ? "selected" : ""}>${n}</option>`).join("")}</select>`;
  const drawBinds = (msg = "") => {
    binds.innerHTML = `${st.bindings.length ? `<div class="bind-list">${st.bindings.map((b, i) => `
        <div class="bind"><input data-name="${i}" value="${esc(b.label)}" title="${esc(b.signal)}">${cmdSel(b, i)}<button class="icon-btn" data-del="${i}" title="Forget this gesture">${icon("trash", 16)}</button></div>`).join("")}</div>` : ""}
      ${learning
        ? `<div class="learn on"><span class="pulse"></span><span>Do the gesture now…</span><button data-learn-stop>Cancel</button></div>`
        : `<div class="learn"><button data-learn class="primary">${icon("stylus", 16)}<span>Teach a gesture</span></button><span class="msg">${esc(msg)}</span></div>`}`;
  };
  drawOpts();
  drawBinds();

  wrap.addEventListener("change", (e) => {
    const el = e.target as HTMLInputElement & HTMLSelectElement;
    if (el.dataset.opt) save({ [el.dataset.opt]: el.checked } as Partial<StylusPrefs>);
    else if (el.dataset.tapcmd !== undefined) save({ buttonTap: el.value as StylusPrefs["buttonTap"] });
    else if (el.dataset.hold) save({ [el.dataset.hold]: el.value } as Partial<StylusPrefs>);
    else if (el.dataset.cmd) save({ bindings: st.bindings.map((b, i) => (i === +el.dataset.cmd! ? { ...b, cmd: el.value as PenBinding["cmd"] } : b)) });
    else if (el.dataset.name) save({ bindings: st.bindings.map((b, i) => (i === +el.dataset.name! ? { ...b, label: el.value.trim() || b.label } : b)) });
  });
  wrap.addEventListener("click", async (e) => {
    const b = (e.target as HTMLElement).closest<HTMLElement>("button");
    if (!b) return;
    if (b.dataset.del) { save({ bindings: st.bindings.filter((_, i) => i !== +b.dataset.del!) }); drawBinds(); }
    else if (b.hasAttribute("data-learn-stop")) learning?.cancel();
    else if (b.hasAttribute("data-learn")) {
      learning = learnNext();
      drawBinds();
      const s = await learning.done;
      learning = null;
      if (!s) return drawBinds("Nothing came through. Check Pen Lab below while you try it.");
      if (st.bindings.some((x) => x.signal === s.signal)) return drawBinds(`Already taught: ${s.label}`);
      const label = /STYLUS|PEN/i.test(s.label) ? s.label.replace(/^KEYCODE_/, "").replace(/_/g, " ").toLowerCase() : `Pencil gesture ${st.bindings.length + 1}`;
      save({ bindings: [...st.bindings, { signal: s.signal, label, cmd: "toggleEraser" }] });
      drawBinds(`Learned ${s.label}. Pick what it does.`);
    }
  });

  /* ----- Pen Lab ----- */
  const canvas = wrap.querySelector<HTMLCanvasElement>(".lab canvas")!;
  const readout = wrap.querySelector<HTMLElement>(".readout")!;
  const log = wrap.querySelector<HTMLOListElement>(".log")!;
  const ctx = canvas.getContext("2d")!;
  const fit = () => {
    const r = canvas.getBoundingClientRect();
    canvas.width = Math.round(r.width * devicePixelRatio);
    canvas.height = Math.round(r.height * devicePixelRatio);
    ctx.setTransform(devicePixelRatio, 0, 0, devicePixelRatio, 0, 0);
  };
  requestAnimationFrame(fit);
  const line = (text: string) => {
    const li = document.createElement("li");
    li.textContent = `${new Date().toLocaleTimeString([], { hour12: false })}  ${text}`;
    log.prepend(li);
    while (log.children.length > 16) log.lastElementChild!.remove();
  };
  let lastButtons = -1;
  let lastType = "";
  const show = (e: PointerEvent, phase: string) => {
    readout.textContent = `${e.pointerType} ${phase} · pressure ${e.pressure.toFixed(2)} · tilt ${e.tiltX}°/${e.tiltY}° · twist ${e.twist}° · buttons ${e.buttons} · contact ${Math.round(e.width)}×${Math.round(e.height)}`;
    if (e.buttons !== lastButtons || e.pointerType !== lastType) {
      if (lastButtons !== -1) line(`${e.pointerType} buttons ${lastButtons} → ${e.buttons} (${phase})`);
      lastButtons = e.buttons;
      lastType = e.pointerType;
    }
  };
  let drawing = false;
  canvas.addEventListener("pointerdown", (e) => {
    drawing = true;
    try { canvas.setPointerCapture(e.pointerId); } catch { /* pointer already gone */ }
    line(`${e.pointerType} down · buttons ${e.buttons} · pressure ${e.pressure.toFixed(2)}`);
    show(e, "down");
  });
  canvas.addEventListener("pointermove", (e) => {
    show(e, drawing ? "move" : "hover");
    if (!drawing) return;
    const r = canvas.getBoundingClientRect();
    for (const ce of e.getCoalescedEvents?.() ?? [e]) {
      ctx.fillStyle = e.buttons & 32 || e.buttons & 2 ? "#d64545" : "#1b2230";
      ctx.beginPath();
      ctx.arc(ce.clientX - r.left, ce.clientY - r.top, 0.6 + ce.pressure * 4, 0, 7);
      ctx.fill();
    }
  });
  const upEv = (e: PointerEvent) => { drawing = false; line(`${e.pointerType} ${e.type === "pointercancel" ? "cancelled" : "up"}`); };
  canvas.addEventListener("pointerup", upEv);
  canvas.addEventListener("pointercancel", upEv);
  canvas.addEventListener("dblclick", () => { ctx.clearRect(0, 0, canvas.width, canvas.height); log.innerHTML = ""; });

  const offSig = onPenSignal((s: PenSignal) => {
    const raw = s.raw as NativePenEvent;
    const extra = "device" in raw && raw.device ? ` · ${raw.device}` : "";
    line(`${s.down ? "▼" : "▲"} ${s.label} [${s.signal}]${s.learnable ? "" : " (typing key)"}${extra}`);
  });

  s.onClose(() => { learning?.cancel(); offSig(); });
}
