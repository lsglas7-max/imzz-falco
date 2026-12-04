package com.imzyyknox.gameturbo;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** SAF-based texture pack studio for user-supplied Java and Bedrock resource packs. */
public final class TexturePackStudioActivity extends Activity {
    private static final int REQ_SOURCE = 701;
    private static final int REQ_OUTPUT = 702;
    private static final int REQ_JAVA_FOLDER = 703;
    private static final int BG = Color.rgb(7, 7, 9);
    private static final int CARD = Color.rgb(25, 25, 29);
    private static final int WHITE = Color.WHITE;
    private static final int MUTED = Color.rgb(174, 174, 182);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView sourceLabel;
    private TextView resultLabel;
    private TextView strengthLabel;
    private Button buildButton;
    private Button javaInstallButton;
    private Button bedrockOpenButton;
    private Uri sourceUri;
    private Uri outputUri;
    private TexturePackProcessor.PackInfo packInfo;
    private File sourceCache;
    private File outputCache;
    private Uri javaTreeUri;
    private int pixelBlock = 4;
    private boolean busy;
    private boolean shrinkVram;
    private volatile boolean cancelRequested;
    private Button cancelButton;
    private Button vramButton;
    private TextureCompareView compare;
    private TextView compareSource;
    private TextView compareInfo;
    private LinearLayout sampleChips;
    private final List<Bitmap> sampleBitmaps = new ArrayList<>();
    private final List<String> sampleNames = new ArrayList<>();
    private final List<int[]> sampleDims = new ArrayList<>();   // original width, height
    private final List<Long> samplePngBytes = new ArrayList<>(); // original PNG bytes, -1 = unknown
    private int sampleIndex;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        buildUi();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable shell(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), 0x33FFFFFF);
        return d;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(Typeface.create(bold ? "sans-serif-black" : "sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return v;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card() {
        LinearLayout layout = column();
        layout.setPadding(dp(16), dp(15), dp(16), dp(15));
        layout.setBackground(shell(CARD, 20));
        return layout;
    }

    private void addGap(LinearLayout parent, int height) {
        TextView gap = new TextView(this);
        parent.addView(gap, new LinearLayout.LayoutParams(1, dp(height)));
    }

    private Button button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(Color.BLACK);
        b.setTextSize(12);
        b.setAllCaps(false);
        b.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        b.setBackground(shell(WHITE, 15));
        b.setMinHeight(dp(46));
        b.setOnClickListener(v -> { if (!busy) action.run(); });
        return b;
    }

    private LinearLayout.LayoutParams fullTop(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);
        LinearLayout root = column();
        root.setPadding(dp(18), dp(24), dp(18), dp(28));

        root.addView(text("IMZYY KNOX", 27, WHITE, true));
        root.addView(text("GRAPHIC PIXEL STUDIO", 12, MUTED, true), fullTop(3));
        root.addView(text("POTATO TEXTURE • RESOLUSI LAYAR HP TIDAK DIUBAH", 9, MUTED, false), fullTop(8));

        LinearLayout sourceCard = card();
        sourceCard.addView(text("SOURCE RESOURCE PACK", 13, WHITE, true));
        sourceLabel = text("Belum ada pack dipilih", 11, MUTED, false);
        sourceLabel.setPadding(0, dp(9), 0, dp(10));
        sourceCard.addView(sourceLabel);
        sourceCard.addView(button("PILIH JAVA PACK (.ZIP / CLIENT.JAR) / BEDROCK (.MCPACK)", this::pickSource));
        root.addView(sourceCard, fullTop(18));

        LinearLayout strengthCard = card();
        strengthCard.addView(text("PIXEL BLOCK STRENGTH", 13, WHITE, true));
        strengthLabel = text("BLOCK 4 • DETAIL SEIMBANG", 11, MUTED, true);
        strengthLabel.setPadding(0, dp(8), 0, dp(10));
        strengthCard.addView(strengthLabel);
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.HORIZONTAL);
        addOption(options, "2x", 2);
        addOption(options, "3x", 3);
        addOption(options, "4x", 4);
        addOption(options, "6x", 6);
        addOption(options, "8x", 8);
        strengthCard.addView(options);
        vramButton = new Button(this);
        vramButton.setAllCaps(false);
        vramButton.setTextSize(11);
        vramButton.setOnClickListener(v -> {
            if (busy) return;
            shrinkVram = !shrinkVram;
            paintVramButton();
            refreshCompare();
        });
        paintVramButton();
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-1, dp(43));
        vp.topMargin = dp(10);
        strengthCard.addView(vramButton, vp);
        strengthCard.addView(text("EKSPERIMEN • Java saja. Ukuran asli tekstur blok dan item benar-benar diperkecil, jadi memori GPU ikut turun. Tekstur beranimasi, GUI, font, dan entity tidak disentuh.", 9, MUTED, false), fullTop(7));
        root.addView(strengthCard, fullTop(12));

        LinearLayout compareCard = card();
        compareCard.addView(text("PERBANDINGAN TEKSTUR", 13, WHITE, true));
        compareSource = text("CONTOH BAWAAN • geser garis ke kiri atau kanan sampai mentok", 10, MUTED, false);
        compareCard.addView(compareSource, fullTop(6));
        compare = new TextureCompareView(this);
        compareCard.addView(compare, fullTop(10));
        compareInfo = text("", 10, WHITE, true);
        compareCard.addView(compareInfo, fullTop(10));
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        sampleChips = new LinearLayout(this);
        sampleChips.setOrientation(LinearLayout.HORIZONTAL);
        chipScroll.addView(sampleChips);
        compareCard.addView(chipScroll, fullTop(10));
        root.addView(compareCard, fullTop(12));

        LinearLayout outputCard = card();
        outputCard.addView(text("BUILD PIXEL TEXTURE PACK", 13, WHITE, true));
        outputCard.addView(text("Tekstur PNG dalam folder textures/ dirata-ratakan per blok warna (tekstur tembus pandang tetap tembus pandang). Metadata pack dipertahankan. File sumber tidak diubah.", 10, MUTED, false), fullTop(7));
        buildButton = button("BUILD PIXEL PACK", this::createOutput);
        buildButton.setEnabled(false);
        outputCard.addView(buildButton, fullTop(12));
        cancelButton = new Button(this);
        cancelButton.setText("BATALKAN PROSES");
        cancelButton.setAllCaps(false);
        cancelButton.setTextSize(11);
        cancelButton.setTextColor(WHITE);
        cancelButton.setBackground(shell(0xFF3A2024, 15));
        cancelButton.setVisibility(android.view.View.GONE);
        cancelButton.setOnClickListener(v -> cancelRequested = true);
        outputCard.addView(cancelButton, fullTop(8));
        resultLabel = text("HASIL BELUM DIBUAT", 10, MUTED, true);
        resultLabel.setPadding(0, dp(11), 0, 0);
        outputCard.addView(resultLabel);
        root.addView(outputCard, fullTop(12));

        LinearLayout installCard = card();
        installCard.addView(text("INSTALL / IMPORT", 13, WHITE, true));
        javaInstallButton = button("PASANG KE FOLDER resourcepacks JAVA", this::pickJavaResourceFolder);
        javaInstallButton.setEnabled(false);
        installCard.addView(javaInstallButton, fullTop(10));
        bedrockOpenButton = button("OPEN WITH MINECRAFT BEDROCK", this::openBedrockPack);
        bedrockOpenButton.setEnabled(false);
        installCard.addView(bedrockOpenButton, fullTop(8));
        root.addView(installCard, fullTop(12));

        LinearLayout allGames = card();
        allGames.addView(text("OTHER ANDROID GAMES", 13, WHITE, true));
        allGames.addView(text("Universal in-game pixel filtering requires a compatible GLES/Vulkan layer and OS permission. On stock Android, ordinary non-debuggable games generally cannot load an external layer unless their manifest opts in. KNOX will not claim universal support or change the phone display size.", 10, MUTED, false), fullTop(7));
        allGames.addView(text("STATUS: DEVICE / GAME COMPATIBILITY REQUIRED", 9, 0xFFFFD27A, true), fullTop(8));
        root.addView(allGames, fullTop(12));

        root.addView(text("Java: pilih resource pack .zip atau client.jar dari versi game untuk membuat pack vanilla pixel, lalu pasang ke folder resourcepacks instance. Bedrock: pilih resource pack .mcpack / .zip lalu impor hasil .mcpack ke Minecraft. Hanya tekstur yang tersedia pada file sumber yang diproses; TGA dan format lain tetap asli.", 9, MUTED, false), fullTop(16));
        scroll.addView(root);
        setContentView(scroll);
        useBuiltInSamples();
    }

    // ------------------------------------------------------------ before / after preview
    private void paintVramButton() {
        vramButton.setText(shrinkVram ? "HEMAT VRAM: ON (UKURAN TEKSTUR DIPERKECIL)" : "HEMAT VRAM: OFF (RESOLUSI TEKSTUR TETAP)");
        vramButton.setTextColor(shrinkVram ? Color.BLACK : WHITE);
        vramButton.setBackground(shell(shrinkVram ? WHITE : 0xFF222226, 12));
    }

    private void useBuiltInSamples() {
        clearSamples();
        for (int i = 0; i < TextureSamples.NAMES.length; i++) {
            sampleBitmaps.add(TextureSamples.build(i));
            sampleNames.add(TextureSamples.NAMES[i]);
            sampleDims.add(new int[]{TextureSamples.SIZE, TextureSamples.SIZE});
            samplePngBytes.add(-1L);
        }
        sampleIndex = 0;
        compareSource.setText("CONTOH BAWAAN • geser garis ke kiri atau kanan sampai mentok");
        rebuildSampleChips();
        refreshCompare();
    }

    private void usePackSamples(List<TexturePackProcessor.Sample> samples) {
        if (samples == null || samples.isEmpty()) {
            compareSource.setText("PACK TIDAK PUNYA TEKSTUR BLOK YANG BISA DIPREVIEW • MEMAKAI CONTOH BAWAAN");
            return;
        }
        clearSamples();
        for (TexturePackProcessor.Sample sample : samples) {
            sampleBitmaps.add(sample.bitmap);
            sampleNames.add(sample.name);
            sampleDims.add(new int[]{sample.originalWidth, sample.originalHeight});
            samplePngBytes.add(sample.pngBytes);
        }
        sampleIndex = 0;
        compareSource.setText("DARI PACK KAMU • geser garis ke kiri atau kanan sampai mentok");
        rebuildSampleChips();
        refreshCompare();
    }

    private void clearSamples() {
        sampleBitmaps.clear(); sampleNames.clear(); sampleDims.clear(); samplePngBytes.clear();
    }

    private void rebuildSampleChips() {
        sampleChips.removeAllViews();
        for (int i = 0; i < sampleNames.size(); i++) {
            final int index = i;
            TextView chip = text(sampleNames.get(i), 10, i == sampleIndex ? Color.BLACK : WHITE, true);
            chip.setPadding(dp(13), dp(9), dp(13), dp(9));
            chip.setBackground(shell(i == sampleIndex ? WHITE : 0xFF222226, 12));
            chip.setSingleLine(true);
            chip.setOnClickListener(v -> {
                sampleIndex = index;
                rebuildSampleChips();
                refreshCompare();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(6);
            sampleChips.addView(chip, lp);
        }
    }

    private static String kb(long bytes) {
        if (bytes < 1024) return bytes + " B";
        return String.format(Locale.US, "%.1f KB", bytes / 1024f);
    }

    private static String percentLess(long before, long after) {
        if (before <= 0) return "";
        long delta = Math.round((before - after) * 100.0 / before);
        return delta >= 0 ? " (-" + delta + "%)" : " (+" + (-delta) + "%)";
    }

    private void refreshCompare() {
        if (compare == null || sampleBitmaps.isEmpty() || sampleIndex >= sampleBitmaps.size()) return;
        try {
            Bitmap original = sampleBitmaps.get(sampleIndex);
            int[] dims = sampleDims.get(sampleIndex);
            Bitmap potato = TexturePackProcessor.potatoBitmap(original, pixelBlock, shrinkVram);
            if (potato == null) return;
            compare.setImages(original, potato, "ASLI", "POTATO " + pixelBlock + "x");
            long originalBytes = samplePngBytes.get(sampleIndex);
            if (originalBytes < 0) originalBytes = TexturePackProcessor.pngSize(original);
            long potatoBytes = TexturePackProcessor.pngSize(potato);
            int ow = dims[0], oh = dims[1];
            StringBuilder out = new StringBuilder();
            out.append(sampleNames.get(sampleIndex)).append(" • ").append(ow).append("x").append(oh)
                    .append(" • BLOK ").append(pixelBlock).append("x").append(pixelBlock);
            out.append("\nPNG ").append(kb(originalBytes)).append(" → ").append(kb(potatoBytes)).append(percentLess(originalBytes, potatoBytes));
            boolean actuallyShrunk = potato.getWidth() != original.getWidth();
            if (shrinkVram && actuallyShrunk) {
                long before = (long) ow * oh * 4L;
                long after = (long) (ow / pixelBlock) * (oh / pixelBlock) * 4L;
                out.append("\nMEMORI GPU ≈ ").append(kb(before)).append(" → ").append(kb(after)).append(percentLess(before, after))
                        .append(" • ukuran jadi ").append(ow / pixelBlock).append("x").append(oh / pixelBlock);
            } else if (shrinkVram) {
                out.append("\nHEMAT VRAM dilewati untuk ukuran ini (harus habis dibagi ").append(pixelBlock).append(" dan minimal 4x4 setelah dikecilkan)");
            } else {
                out.append("\nMEMORI GPU SAMA • resolusi tetap. Nyalakan HEMAT VRAM untuk memperkecil ukuran asli.");
            }
            compareInfo.setText(out.toString());
        } catch (Throwable error) {
            compareInfo.setText("PREVIEW GAGAL: " + shortError(error));
        }
    }

    private void loadPackSamples(final File file) {
        new Thread(() -> {
            try {
                final List<TexturePackProcessor.Sample> samples = TexturePackProcessor.extractSamples(file, 8);
                ui.post(() -> usePackSamples(samples));
            } catch (Throwable error) {
                ui.post(() -> compareSource.setText("PREVIEW PACK GAGAL • MEMAKAI CONTOH BAWAAN"));
            }
        }, "knox-pack-samples").start();
    }

    private void addOption(LinearLayout parent, String label, int value) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(11);
        b.setTextColor(WHITE);
        b.setAllCaps(false);
        b.setBackground(shell(value == pixelBlock ? 0xFF494950 : 0xFF222226, 12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(43), 1f);
        p.rightMargin = dp(3);
        b.setOnClickListener(v -> {
            pixelBlock = value;
            strengthLabel.setText("BLOCK " + value + " • " + (value <= 3 ? "DETAIL HALUS" : value <= 4 ? "DETAIL SEIMBANG" : value <= 6 ? "POTATO PIXEL" : "POTATO EKSTRIM"));
            refreshCompare();
            for (int i = 0; i < parent.getChildCount(); i++) {
                parent.getChildAt(i).setBackground(shell(parent.getChildAt(i) == b ? 0xFF494950 : 0xFF222226, 12));
            }
        });
        parent.addView(b, p);
    }

    private void pickSource() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/java-archive", "application/x-minecraft-pack", "application/octet-stream"});
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_SOURCE);
    }

    private void createOutput() {
        if (packInfo == null || sourceCache == null) return;
        String filename = packInfo.format == TexturePackProcessor.Format.BEDROCK
                ? "IMZYY_POTATO_BEDROCK.mcpack" : "IMZYY_POTATO_JAVA.zip";
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(packInfo.format == TexturePackProcessor.Format.BEDROCK ? "application/x-minecraft-pack" : "application/zip");
        i.putExtra(Intent.EXTRA_TITLE, filename);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        startActivityForResult(i, REQ_OUTPUT);
    }

    private void pickJavaResourceFolder() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_JAVA_FOLDER);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_SOURCE) {
            sourceUri = uri;
            try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Throwable ignored) { }
            inspectSource(uri);
        } else if (requestCode == REQ_OUTPUT) {
            outputUri = uri;
            try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (Throwable ignored) { }
            buildPack(uri);
        } else if (requestCode == REQ_JAVA_FOLDER) {
            javaTreeUri = uri;
            try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (Throwable ignored) { }
            installJavaPack(uri);
        }
    }

    private void inspectSource(Uri uri) {
        setBusy(true, "MEMERIKSA RESOURCE PACK...");
        new Thread(() -> {
            try {
                File file = new File(getCacheDir(), "knox_pixel_source_" + System.currentTimeMillis() + ".zip");
                TexturePackProcessor.copyUriToFile(getContentResolver(), uri, file);
                TexturePackProcessor.PackInfo info = TexturePackProcessor.inspect(file);
                sourceCache = file;
                packInfo = info;
                ui.post(() -> {
                    sourceLabel.setText(info.formatLabel() + "\n" + uri.getLastPathSegment());
                    buildButton.setEnabled(true);
                    setBusy(false, "SOURCE PACK SIAP • " + info.outputExtension().toUpperCase());
                    loadPackSamples(file);
                });
            } catch (Throwable error) {
                ui.post(() -> { packInfo = null; sourceCache = null; buildButton.setEnabled(false); setBusy(false, "PACK TIDAK VALID: " + shortError(error)); });
            }
        }, "knox-pack-inspect").start();
    }

    private void buildPack(Uri destination) {
        if (busy || sourceCache == null || packInfo == null) return;
        setBusy(true, "MEMPROSES TEKSTUR PNG... 0%");
        cancelRequested = false;
        cancelButton.setVisibility(android.view.View.VISIBLE);
        final boolean shrinkNow = shrinkVram;
        final int blockNow = pixelBlock;
        new Thread(() -> {
            File out = new File(getCacheDir(), "knox_pixel_output_" + System.currentTimeMillis() + packInfo.outputExtension());
            try {
                TexturePackProcessor.Progress progress = new TexturePackProcessor.Progress() {
                    private int last = -1;
                    @Override public void onProgress(int done, int total) {
                        final int percent = Math.min(100, done * 100 / Math.max(1, total));
                        if (percent == last) return;
                        last = percent;
                        ui.post(() -> { if (busy) resultLabel.setText("MEMPROSES TEKSTUR PNG... " + percent + "%"); });
                    }
                    @Override public boolean isCancelled() { return cancelRequested; }
                };
                TexturePackProcessor.Result result = TexturePackProcessor.convert(sourceCache, out, blockNow, shrinkNow, progress);
                TexturePackProcessor.copyFileToUri(out, getContentResolver(), destination);
                outputCache = out;
                ui.post(() -> {
                    cancelButton.setVisibility(android.view.View.GONE);
                    setBusy(false, "BERHASIL • " + result.converted + " TEKSTUR DIPOTATOKAN • " + result.skipped + " DILEWATI"
                            + (result.shrunk > 0 ? " • " + result.shrunk + " DIPERKECIL" : ""));
                    resultLabel.setText(resultLabel.getText() + "\nOUTPUT " + result.format.name() + " • " + result.outputBytes / 1024 + " KB (dari " + result.inputBytes / 1024 + " KB)");
                    if (result.format == TexturePackProcessor.Format.BEDROCK) bedrockOpenButton.setEnabled(true);
                    else javaInstallButton.setEnabled(true);
                    Toast.makeText(this, "Pixel resource pack berhasil dibuat", Toast.LENGTH_LONG).show();
                });
            } catch (Throwable error) {
                if (out.exists()) out.delete();
                final boolean cancelled = error instanceof java.util.concurrent.CancellationException;
                ui.post(() -> {
                    cancelButton.setVisibility(android.view.View.GONE);
                    setBusy(false, cancelled ? "BUILD DIBATALKAN • FILE SUMBER TIDAK BERUBAH" : "BUILD GAGAL: " + shortError(error));
                });
            }
        }, "knox-pixel-pack-build").start();
    }

    private void installJavaPack(Uri treeUri) {
        if (outputCache == null || packInfo == null || packInfo.format != TexturePackProcessor.Format.JAVA) return;
        setBusy(true, "MENYALIN KE FOLDER RESOURCEPACKS...");
        new Thread(() -> {
            try {
                String treeId = DocumentsContract.getTreeDocumentId(treeUri);
                Uri parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeId);
                Uri file = DocumentsContract.createDocument(getContentResolver(), parent, "application/zip", "IMZYY_POTATO_JAVA.zip");
                if (file == null) throw new IllegalStateException("Folder tujuan menolak pembuatan file");
                TexturePackProcessor.copyFileToUri(outputCache, getContentResolver(), file);
                ui.post(() -> setBusy(false, "JAVA RESOURCE PACK TERSALIN • AKTIFKAN DARI MENU RESOURCE PACK GAME"));
            } catch (Throwable error) {
                ui.post(() -> setBusy(false, "INSTALL GAGAL: " + shortError(error)));
            }
        }, "knox-java-pack-install").start();
    }

    private void openBedrockPack() {
        if (outputUri == null || outputCache == null || packInfo == null || packInfo.format != TexturePackProcessor.Format.BEDROCK) return;
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(outputUri, "application/x-minecraft-pack");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "Import resource pack ke Minecraft"));
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, "Pack tersimpan. Buka file .mcpack dari pengelola file untuk mengimpor.", Toast.LENGTH_LONG).show();
        }
    }

    private void setBusy(boolean value, String message) {
        busy = value;
        if (buildButton != null) buildButton.setEnabled(!value && packInfo != null);
        if (resultLabel != null) resultLabel.setText(message);
    }

    private String shortError(Throwable error) {
        String m = error == null ? null : error.getMessage();
        if (m == null || m.trim().isEmpty()) m = error == null ? "Error" : error.getClass().getSimpleName();
        return m.length() > 130 ? m.substring(0, 130) : m;
    }
}
