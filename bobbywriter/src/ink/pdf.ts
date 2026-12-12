import { storeFile } from "../db";
import { newSheet, type Sheet } from "./doc";

/** Build a PDF from JPEG page images, no library needed (DCTDecode streams). */
export function buildPdf(pages: { jpeg: Uint8Array; px: number; py: number; w: number; h: number }[]): Blob {
  const enc = new TextEncoder();
  const parts: (Uint8Array | string)[] = [];
  const offsets: number[] = [];
  let size = 0;
  const push = (p: Uint8Array | string) => { parts.push(p); size += typeof p === "string" ? enc.encode(p).length : p.length; };
  const obj = (n: number, body: () => void) => { offsets[n] = size; push(`${n} 0 obj\n`); body(); push("\nendobj\n"); };
  push("%PDF-1.4\n%\xE2\xE3\xCF\xD3\n");
  const n = pages.length;
  // 1 catalog, 2 pages, then per page: page, image, content
  const kids = pages.map((_, i) => `${3 + i * 3} 0 R`).join(" ");
  obj(1, () => push("<< /Type /Catalog /Pages 2 0 R >>"));
  obj(2, () => push(`<< /Type /Pages /Kids [${kids}] /Count ${n} >>`));
  pages.forEach((p, i) => {
    const pg = 3 + i * 3, im = pg + 1, ct = pg + 2;
    obj(pg, () => push(`<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${p.w} ${p.h}] /Resources << /XObject << /Im${i} ${im} 0 R >> >> /Contents ${ct} 0 R >>`));
    obj(im, () => {
      push(`<< /Type /XObject /Subtype /Image /Width ${p.px} /Height ${p.py} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${p.jpeg.length} >>\nstream\n`);
      push(p.jpeg);
      push("\nendstream");
    });
    const draw = `q ${p.w} 0 0 ${p.h} 0 0 cm /Im${i} Do Q`;
    obj(ct, () => push(`<< /Length ${draw.length} >>\nstream\n${draw}\nendstream`));
  });
  const xref = size;
  const total = 3 + n * 3;
  let x = `xref\n0 ${total}\n0000000000 65535 f \n`;
  for (let i = 1; i < total; i++) x += `${String(offsets[i]).padStart(10, "0")} 00000 n \n`;
  push(x + `trailer\n<< /Size ${total} /Root 1 0 R >>\nstartxref\n${xref}\n%%EOF\n`);
  return new Blob(parts.map((p) => (typeof p === "string" ? enc.encode(p) : p)) as BlobPart[], { type: "application/pdf" });
}

export async function canvasToJpeg(c: HTMLCanvasElement): Promise<Uint8Array> {
  const b = await new Promise<Blob | null>((r) => c.toBlob(r, "image/jpeg", 0.9));
  return new Uint8Array(await b!.arrayBuffer());
}

/** Render each PDF page to an image blob and return sheets that show them. */
export async function importPdf(file: Blob, onProgress?: (done: number, total: number) => void): Promise<Sheet[]> {
  const pdfjs = await import("pdfjs-dist");
  const worker = await import("pdfjs-dist/build/pdf.worker.min.mjs?url");
  pdfjs.GlobalWorkerOptions.workerSrc = worker.default;
  const doc = await pdfjs.getDocument({ data: new Uint8Array(await file.arrayBuffer()) }).promise;
  const sheets: Sheet[] = [];
  for (let i = 1; i <= doc.numPages; i++) {
    const page = await doc.getPage(i);
    const base = page.getViewport({ scale: 96 / 72 });
    const scale = Math.min(2.2, 1800 / base.width) * (96 / 72);
    const vp = page.getViewport({ scale });
    const c = document.createElement("canvas");
    c.width = Math.round(vp.width);
    c.height = Math.round(vp.height);
    const ctx = c.getContext("2d")!;
    ctx.fillStyle = "#fff";
    ctx.fillRect(0, 0, c.width, c.height);
    await page.render({ canvasContext: ctx, viewport: vp, canvas: c } as never).promise;
    const blob = await new Promise<Blob | null>((r) => c.toBlob(r, "image/jpeg", 0.88));
    const id = await storeFile(blob!);
    sheets.push({ ...newSheet(Math.round(base.width), Math.round(base.height), "blank"), pdf: id });
    onProgress?.(i, doc.numPages);
  }
  return sheets;
}
