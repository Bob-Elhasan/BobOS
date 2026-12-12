// TEMPORARY STUB so sync/auth.ts compiles. The real native bridge (Capacitor)
// is being written separately; drop this file in favour of that one on merge.

export function isNative(): boolean {
  return false;
}

export async function openExternal(_url: string): Promise<void> {}

export function onAppUrl(_handler: (url: string) => void): void {}
