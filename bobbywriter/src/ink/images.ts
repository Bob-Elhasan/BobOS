// Decoded images for blobs (inserted pictures, PDF page renders), shared by
// every renderer. Loading is async: callers redraw when onReady fires.
import { getBlob } from "../db";

const cache = new Map<string, ImageBitmap | "loading" | "missing">();
const listeners = new Set<() => void>();

export function onImagesReady(fn: () => void): () => void {
  listeners.add(fn);
  return () => listeners.delete(fn);
}

export function imageFor(id: string): ImageBitmap | undefined {
  const v = cache.get(id);
  if (v instanceof ImageBitmap) return v;
  if (v) return undefined;
  cache.set(id, "loading");
  getBlob(id)
    .then(async (b) => {
      if (!b) return cache.set(id, "missing");
      cache.set(id, await createImageBitmap(b.data));
      listeners.forEach((l) => l());
    })
    .catch(() => cache.set(id, "missing"));
  return undefined;
}

/** Wait for a set of images (used before exports). */
export async function preloadImages(ids: string[]): Promise<void> {
  await Promise.all(
    ids.map(async (id) => {
      if (cache.get(id) instanceof ImageBitmap) return;
      const b = await getBlob(id);
      if (b) cache.set(id, await createImageBitmap(b.data));
    }),
  );
}
