package com.bitheads.brainclouds2s;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

public class PRLTest {

    @Test
    public void isPreReadyLaunch() {
        assertTrue(BrainCloudS2SPrl.isPreReadyLaunch("true"));
        assertTrue(BrainCloudS2SPrl.isPreReadyLaunch("TRUE"));
        assertFalse(BrainCloudS2SPrl.isPreReadyLaunch("false"));
        assertFalse(BrainCloudS2SPrl.isPreReadyLaunch(null));
    }

    @Test
    public void getTimeoutSecs() {
        assertEquals(60, BrainCloudS2SPrl.getTimeoutSecs(null, null));
        assertEquals(30, BrainCloudS2SPrl.getTimeoutSecs(" 30 ", "90"));
        assertEquals(90, BrainCloudS2SPrl.getTimeoutSecs(null, "90"));
        assertEquals(90, BrainCloudS2SPrl.getTimeoutSecs("abc", "90"));
        assertEquals(60, BrainCloudS2SPrl.getTimeoutSecs("abc", "xyz"));
    }

    @Test
    public void parseServerContext() {
        assertEquals(0, BrainCloudS2SPrl.parseServerContext(null).length());
        assertEquals(0, BrainCloudS2SPrl.parseServerContext("not json").length());

        JSONObject plain = BrainCloudS2SPrl.parseServerContext("{\"lobbyId\":\"abc\"}");
        assertEquals("abc", plain.getString("lobbyId"));

        JSONObject quoted = BrainCloudS2SPrl.parseServerContext("'{\\\"lobbyId\\\":\\\"abc\\\"}'");
        assertEquals("abc", quoted.getString("lobbyId"));
    }
}
