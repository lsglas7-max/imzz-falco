package com.imzyyaxis.launcher;

import java.security.SecureRandom;
import java.util.Locale;

final class AxisInviteCode {
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private AxisInviteCode() { }

    static String create() {
        StringBuilder code = new StringBuilder("AX-");
        for (int i = 0; i < 6; i++) code.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        return code.toString();
    }

    static String normalizeLan(String input) {
        String value = normalizeBase(input);
        return value.matches("[A-HJ-NP-Z2-9]{6}") ? value : "";
    }

    static String normalizeOnline(String input) {
        String value = normalizeBase(input);
        return value.matches("[A-HJ-NP-Z2-9]{8}") ? value : "";
    }

    private static String normalizeBase(String input) {
        if (input == null) return "";
        String value = input.trim().toUpperCase(Locale.ROOT).replace("-", "").replace(" ", "");
        if (value.startsWith("AX")) value = value.substring(2);
        return value;
    }
}
