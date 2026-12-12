// Saving files out of the app. Rewired to the native share sheet in the APK.
export let saveBlob = async (name: string, data: Blob): Promise<void> => {
  const a = document.createElement("a");
  a.href = URL.createObjectURL(data);
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 4000);
};
export function setSaver(fn: typeof saveBlob) {
  saveBlob = fn;
}
