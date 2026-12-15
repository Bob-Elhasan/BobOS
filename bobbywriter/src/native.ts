// Thin bridge between the web app and the Capacitor Android shell.
// Every Capacitor plugin is loaded with a dynamic import(), so the PWA bundle
// never pulls them in eagerly; on the web each function falls back to a
// browser API or does nothing.

import { Capacitor } from "@capacitor/core";

/** True when running inside the Capacitor Android (or iOS) app. */
export function isNative(): boolean {
  return Capacitor.isNativePlatform();
}

function blobToBase64(data: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onerror = () => reject(reader.error ?? new Error("Could not read file data"));
    reader.onload = () => {
      const result = String(reader.result);
      const comma = result.indexOf(",");
      resolve(comma >= 0 ? result.slice(comma + 1) : result);
    };
    reader.readAsDataURL(data);
  });
}

/**
 * Save or hand off a file. Web: triggers a normal download. Native: writes the
 * file to the app cache and opens the Android share sheet so the user picks
 * where it goes (Files, Drive, email, ...).
 */
export async function saveFile(name: string, data: Blob): Promise<void> {
  if (!isNative()) {
    const url = URL.createObjectURL(data);
    const a = document.createElement("a");
    a.href = url;
    a.download = name;
    a.rel = "noopener";
    a.style.display = "none";
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 60_000);
    return;
  }
  const [{ Filesystem, Directory }, { Share }] = await Promise.all([
    import("@capacitor/filesystem"),
    import("@capacitor/share"),
  ]);
  const safeName = name.replace(/[\\/:*?"<>|]+/g, "_") || "file";
  const written = await Filesystem.writeFile({
    path: safeName,
    data: await blobToBase64(data),
    directory: Directory.Cache,
    recursive: true,
  });
  await Share.share({ title: safeName, files: [written.uri] });
}

/**
 * Handle the Android back button. The handler returns true when it consumed
 * the press (closed a dialog, went up a level); when it returns false the app
 * is sent to the background. No-op on the web.
 */
export function onBackButton(handler: () => boolean): void {
  if (!isNative()) return;
  void import("@capacitor/app").then(({ App }) =>
    App.addListener("backButton", () => {
      if (!handler()) void App.minimizeApp();
    }),
  );
}

/** Open a URL outside the app: Custom Tab / system browser on native, new tab on the web. */
export async function openExternal(url: string): Promise<void> {
  if (!isNative()) {
    window.open(url, "_blank", "noopener");
    return;
  }
  const { Browser } = await import("@capacitor/browser");
  await Browser.open({ url });
}

/**
 * Called when the app is opened through a deep link, such as the OAuth
 * redirect `com.bobbywriter.app:/...`. No-op on the web.
 */
export function onAppUrl(handler: (url: string) => void): void {
  if (!isNative()) return;
  void import("@capacitor/app").then(({ App }) =>
    App.addListener("appUrlOpen", (event) => {
      handler(event.url);
    }),
  );
}

/** The deep link the app was cold-started with, if any. */
export async function launchUrl(): Promise<string | null> {
  if (!isNative()) return null;
  const { App } = await import("@capacitor/app");
  return (await App.getLaunchUrl())?.url ?? null;
}
