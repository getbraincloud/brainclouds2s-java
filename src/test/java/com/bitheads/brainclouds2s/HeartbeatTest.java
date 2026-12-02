package com.bitheads.brainclouds2s;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HeartbeatTest extends TestFixtureBase {

    @Test
    public void keepsSessionAlive() {
        String sessionId = _s2sClient.getSessionId();

        runSimple("{\"service\":\"heartbeat\",\"operation\":\"HEARTBEAT\"}");
        _s2sClient.run(); // What the heartbeat timer fires
        runSimple(TIME_READ);

        assertEquals("Session changed", sessionId, _s2sClient.getSessionId());
    }
}
