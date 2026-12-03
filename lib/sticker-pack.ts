export type StickerPackAsset = {
  fileName: string;
  animated: boolean;
  size: number;
};

export type StickerPackManifestInput = {
  identifier: string;
  name: string;
  publisher: string;
  animated: boolean;
  items: StickerPackAsset[];
};

export function validateStickerPackAssets(items: StickerPackAsset[]): string | null {
  if (items.length < 3) return "Paket WhatsApp memerlukan minimal 3 sticker.";
  if (items.length > 30) return "Satu paket WhatsApp maksimal 30 sticker.";
  const animated = items[0]?.animated;
  if (items.some((item) => item.animated !== animated)) return "Satu paket hanya boleh berisi sticker statis atau semuanya animasi.";
  for (const item of items) {
    if (!/^sticker_\d{2}\.webp$/i.test(item.fileName)) return `Nama file sticker tidak valid: ${item.fileName}`;
    const limit = animated ? 500 * 1024 : 100 * 1024;
    if (!Number.isFinite(item.size) || item.size <= 0 || item.size > limit) {
      return `${item.fileName} melewati batas ${(limit / 1024).toFixed(0)} KB untuk sticker ${animated ? "animasi" : "statis"}.`;
    }
  }
  return null;
}

export function buildStickerPackManifest(input: StickerPackManifestInput) {
  return {
    android_play_store_link: "",
    ios_app_store_link: "",
    sticker_packs: [{
      identifier: input.identifier,
      name: input.name.slice(0, 40),
      publisher: input.publisher.slice(0, 40),
      tray_image_file: "tray.png",
      image_data_version: "1",
      animated_sticker_pack: input.animated,
      stickers: input.items.map((item) => ({
        image_file: item.fileName,
        emojis: ["✨", "😎", "👍"],
        accessibility_text: item.fileName.replace(/[_\.]/g, " ")
      }))
    }]
  };
}

/** Metadata untuk berkas .wastickers (dipakai aplikasi pembuat sticker pack di Android). */
export function buildWaStickersMeta(name: string, publisher: string) {
  const title = name.trim().slice(0, 40) || "IMZYY Sticker Pack";
  const author = publisher.trim().slice(0, 40) || "IMZYY";
  const slug = title.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "imzyy-stickers";
  return { title, author, slug };
}
