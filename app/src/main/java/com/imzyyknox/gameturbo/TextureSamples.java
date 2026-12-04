package com.imzyyknox.gameturbo;

import android.graphics.Bitmap;

/**
 * Built-in 64x64 block textures, generated in code (no copyrighted game art is bundled).
 * They give the before/after slider something real to show before the user picks a pack.
 */
final class TextureSamples {
    static final String[] NAMES = {"RUMPUT", "BATU", "TANAH", "KAYU", "BIJIH", "DAUN"};
    static final int SIZE = 64;

    private TextureSamples() { }

    private static int hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 362437;
        h = (h ^ (h >>> 13)) * 1274126177;
        return h ^ (h >>> 16);
    }

    /** Pseudo random value in 0..1, stable for the same x, y and seed. */
    private static float rnd(int x, int y, int seed) {
        return (hash(x, y, seed) & 0xFFFF) / 65535f;
    }

    private static int pick(int[] palette, float r) {
        int i = (int) (r * palette.length);
        return palette[Math.min(palette.length - 1, Math.max(0, i))];
    }

    private static int shade(int color, float f) {
        int a = color >>> 24;
        int r = Math.min(255, Math.max(0, (int) (((color >> 16) & 255) * f)));
        int g = Math.min(255, Math.max(0, (int) (((color >> 8) & 255) * f)));
        int b = Math.min(255, Math.max(0, (int) ((color & 255) * f)));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    static Bitmap build(int index) {
        final int n = SIZE;
        int[] px = new int[n * n];
        final int[] grass = {0xFF5C9E3A, 0xFF67AD41, 0xFF4E8A31, 0xFF76BC4C, 0xFF418028};
        final int[] stone = {0xFF7F7F7F, 0xFF8A8A8A, 0xFF747474, 0xFF979797, 0xFF686868};
        final int[] dirt = {0xFF866043, 0xFF7A553A, 0xFF93694A, 0xFF6B4A32, 0xFF9A7352};
        final int[] plank = {0xFFB8945F, 0xFFAE8A57, 0xFFC29E68};
        final int[] diamond = {0xFF4AEDD9, 0xFF2FB8C9, 0xFF8FF5EA};
        final int[] leaf = {0xFF3F7F2A, 0xFF4F9435, 0xFF336B22, 0xFF5BA63D};
        // Fixed ore cluster centres (x, y, radius).
        final int[][] ore = {{14, 16, 5}, {44, 12, 4}, {30, 38, 6}, {10, 50, 4}, {52, 46, 5}};
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int c;
                switch (index) {
                    case 0: { // grass top
                        c = pick(grass, rnd(x >> 1, y >> 1, 1));
                        float s = rnd(x, y, 2);
                        if (s < 0.07f) c = shade(c, 0.78f);
                        else if (s > 0.95f) c = shade(c, 1.2f);
                        break;
                    }
                    case 1: { // stone
                        c = pick(stone, rnd(x >> 1, y >> 1, 3));
                        float s = rnd(x, y, 4);
                        if (s < 0.06f) c = shade(c, 0.72f);
                        else if (s > 0.96f) c = shade(c, 1.15f);
                        break;
                    }
                    case 2: { // dirt with pebbles
                        c = pick(dirt, rnd(x >> 1, y >> 1, 5));
                        float s = rnd(x, y, 6);
                        if (s < 0.05f) c = 0xFF8C8C8C;
                        else if (s > 0.94f) c = shade(c, 0.8f);
                        break;
                    }
                    case 3: { // oak planks: four boards, offset joints
                        int board = y / 16;
                        c = plank[board % plank.length];
                        c = shade(c, 0.94f + rnd(x >> 3, y, 7 + board) * 0.12f);
                        if (y % 16 == 0 || y % 16 == 15) c = shade(c, 0.62f);
                        int joint = (board % 2 == 0) ? 20 : 44;
                        if (x == joint || x == joint + 1) c = shade(c, 0.66f);
                        if (rnd(x >> 2, y, 11) < 0.12f) c = shade(c, 0.86f);
                        break;
                    }
                    case 4: { // diamond ore on stone
                        c = pick(stone, rnd(x >> 1, y >> 1, 3));
                        if (rnd(x, y, 4) < 0.06f) c = shade(c, 0.72f);
                        for (int[] o : ore) {
                            int dx = x - o[0], dy = y - o[1];
                            int d2 = dx * dx + dy * dy;
                            if (d2 <= o[2] * o[2]) {
                                c = d2 > (o[2] - 1) * (o[2] - 1) ? 0xFF2B3B3F : pick(diamond, rnd(x >> 1, y >> 1, 9));
                            }
                        }
                        break;
                    }
                    default: { // leaves with see-through holes
                        if (rnd(x >> 1, y >> 1, 13) < 0.2f) {
                            c = 0;
                        } else {
                            c = pick(leaf, rnd(x >> 1, y >> 1, 12));
                            if (rnd(x, y, 14) < 0.1f) c = shade(c, 0.75f);
                        }
                        break;
                    }
                }
                px[y * n + x] = c;
            }
        }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
    }
}
