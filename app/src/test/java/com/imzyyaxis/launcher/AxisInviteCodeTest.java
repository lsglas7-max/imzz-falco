package com.imzyyaxis.launcher;

import org.junit.Test;
import static org.junit.Assert.*;

public class AxisInviteCodeTest {
    @Test public void generatedLanCodeUsesSixUnambiguousCharacters() {
        String code = AxisInviteCode.create();
        assertTrue(code.matches("AX-[A-HJ-NP-Z2-9]{6}"));
        assertEquals(6, AxisInviteCode.normalizeLan(code).length());
    }

    @Test public void lanAndOnlineCodeLengthsAreNotInterchangeable() {
        assertEquals("ABC234", AxisInviteCode.normalizeLan("ax-abc234"));
        assertEquals("ABCDEFGH", AxisInviteCode.normalizeOnline("AX-ABCDEFGH"));
        assertEquals("", AxisInviteCode.normalizeOnline("AX-ABC234"));
        assertEquals("", AxisInviteCode.normalizeLan("AX-ABCDEFGH"));
    }

    @Test public void rejectsAmbiguousAndMalformedCodes() {
        assertEquals("", AxisInviteCode.normalizeLan("AX-AB01IO"));
        assertEquals("", AxisInviteCode.normalizeLan("https://example.com"));
        assertEquals("", AxisInviteCode.normalizeOnline("too-short"));
    }
}
