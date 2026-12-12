// Voice recording with MediaRecorder. Recordings are stored as blobs and
// listed on the page; on ink pages playback replays the writing in time.

export interface Recording { id: string; blob: string; name: string; startedAt: number; duration: number; type: string }

function pickType(): string {
  for (const t of ["audio/webm;codecs=opus", "audio/webm", "audio/mp4", "audio/ogg;codecs=opus"]) {
    if (typeof MediaRecorder !== "undefined" && MediaRecorder.isTypeSupported(t)) return t;
  }
  return "";
}

export class Recorder {
  private rec: MediaRecorder | null = null;
  private chunks: Blob[] = [];
  private stream: MediaStream | null = null;
  startedAt = 0;

  get recording() { return !!this.rec; }
  get elapsed() { return this.rec ? Date.now() - this.startedAt : 0; }

  async start(): Promise<void> {
    if (this.rec) return;
    if (!navigator.mediaDevices?.getUserMedia) throw new Error("This device does not allow recording here.");
    this.stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true } });
    const type = pickType();
    this.rec = new MediaRecorder(this.stream, type ? { mimeType: type } : undefined);
    this.chunks = [];
    this.rec.ondataavailable = (e) => { if (e.data.size) this.chunks.push(e.data); };
    this.startedAt = Date.now();
    this.rec.start(1000);
  }

  stop(): Promise<{ blob: Blob; startedAt: number; duration: number }> {
    const rec = this.rec;
    if (!rec) return Promise.reject(new Error("Not recording"));
    return new Promise((resolve) => {
      rec.onstop = () => {
        this.stream?.getTracks().forEach((t) => t.stop());
        const blob = new Blob(this.chunks, { type: rec.mimeType || "audio/webm" });
        const out = { blob, startedAt: this.startedAt, duration: Date.now() - this.startedAt };
        this.rec = null;
        this.stream = null;
        resolve(out);
      };
      rec.stop();
    });
  }
}

export const fmtTime = (ms: number) => {
  const s = Math.max(0, Math.round(ms / 1000));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
};
