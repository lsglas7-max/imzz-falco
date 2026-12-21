package com.imzyyaxis.launcher;

import org.junit.Test;

public class AxisOnlineInviteTest {
    @Test public void acceptsHttpsRelayOrigin() {
        new AxisOnlineInvite("https://relay.example.test");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsPublicHttpRelay() {
        new AxisOnlineInvite("http://relay.example.test");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsLookalikeLocalhostHost() {
        new AxisOnlineInvite("http://localhost.attacker.test");
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsRelayUrlWithCredentialsOrQuery() {
        new AxisOnlineInvite("https://user:pass@relay.example.test/?token=bad");
    }
}
