import { describe, expect, it } from "vitest";
import { DecryptError, decrypt, deriveKey, encrypt, fromBase64, randomBytes, toBase64 } from "./crypto";

describe("crypto", () => {
  it("encrypts and decrypts, and rejects the wrong key", async () => {
    const salt = randomBytes(16);
    const key = await deriveKey("pass", salt, 1000);
    const plain = new TextEncoder().encode("hello");
    const box = await encrypt(key, plain);
    expect(new TextDecoder().decode(await decrypt(key, box))).toBe("hello");
    const wrong = await deriveKey("other", salt, 1000);
    await expect(decrypt(wrong, box)).rejects.toBeInstanceOf(DecryptError);
  });

  it("base64 round-trips large buffers", () => {
    const big = new Uint8Array(200_000).map((_, i) => i % 256);
    expect([...fromBase64(toBase64(big))]).toEqual([...big]);
  });
});
