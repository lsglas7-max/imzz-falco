import type { Metadata, Viewport } from "next";
import type { ReactNode } from "react";
import "./globals.css";

export const metadata: Metadata = {
  title: "VULKANX AGEN — Vulkanx Intelligence 1.5",
  description: "AI workspace premium. Asisten AI dibuat oleh Imzyy.",
  applicationName: "VULKANX AGEN",
  appleWebApp: { capable: true, statusBarStyle: "black-translucent", title: "VULKANX" },
  robots: { index: false, follow: false }
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  themeColor: "#050607",
  colorScheme: "dark"
};

export default function RootLayout({ children }: Readonly<{ children: ReactNode }>) {
  return <html lang="id"><body>{children}</body></html>;
}
