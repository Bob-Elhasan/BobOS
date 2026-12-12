import type { CapacitorConfig } from "@capacitor/cli";

const config: CapacitorConfig = {
  appId: "com.bobbywriter.app",
  appName: "BobbyWriter",
  webDir: "dist",
  backgroundColor: "#3a70b8",
  android: {
    backgroundColor: "#3a70b8",
  },
  plugins: {
    // Light status bar icons on the blue window background.
    SystemBars: { style: "DARK" },
  },
};

export default config;
