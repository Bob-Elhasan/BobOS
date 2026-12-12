// End-to-end encryption for sync: AES-256-GCM with a key derived from the
// user's passphrase by PBKDF2-SHA256. Uses WebCrypto only (browsers, Node 22).

export type Bytes = Uint8Array<ArrayBuffer>;

export const PBKDF2_ITERATIONS = 250_000;
const IV_BYTES = 12;

const subtle = () => {
  const s = globalThis.crypto?.subtle;
  if (!s) throw new Error("WebCrypto is not available (needs a secure context)");
  return s;
};

export function randomBytes(n: number): Bytes {
  return globalThis.crypto.getRandomValues(new Uint8Array(n));
}

/** Derives a non-extractable AES-GCM key from a passphrase and salt. */
export async function deriveKey(passphrase: string, salt: Bytes, iterations = PBKDF2_ITERATIONS): Promise<CryptoKey> {
  const base = await subtle().importKey("raw", new TextEncoder().encode(passphrase), "PBKDF2", false, ["deriveKey"]);
  return subtle().deriveKey(
    { name: "PBKDF2", hash: "SHA-256", salt, iterations },
    base,
    { name: "AES-GCM", length: 256 },
    false,
    ["encrypt", "decrypt"],
  );
}

/** Output layout: 12-byte random IV, then ciphertext with the GCM tag. */
export async function encrypt(key: CryptoKey, plain: Bytes): Promise<Bytes> {
  const iv = randomBytes(IV_BYTES);
  const ct = new Uint8Array(await subtle().encrypt({ name: "AES-GCM", iv }, key, plain));
  const out = new Uint8Array(IV_BYTES + ct.length);
  out.set(iv);
  out.set(ct, IV_BYTES);
  return out;
}

/** Throws DecryptError when the key is wrong or the data was tampered with. */
export async function decrypt(key: CryptoKey, data: Bytes): Promise<Bytes> {
  if (data.length < IV_BYTES + 16) throw new DecryptError();
  try {
    const iv = data.slice(0, IV_BYTES);
    return new Uint8Array(await subtle().decrypt({ name: "AES-GCM", iv }, key, data.slice(IV_BYTES)));
  } catch {
    throw new DecryptError();
  }
}

export class DecryptError extends Error {
  constructor() {
    super("Could not decrypt sync data: wrong passphrase or corrupted file");
    this.name = "DecryptError";
  }
}

// Base64 in chunks so large blobs do not overflow the argument stack.
export function toBase64(bytes: Uint8Array): string {
  let s = "";
  for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(s);
}

export function fromBase64(b64: string): Bytes {
  const s = atob(b64);
  const out = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
  return out;
}
