package com.bitheads.brainclouds2s;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.json.JSONObject;
import org.junit.Test;

public class SyncTest extends TestFixtureBase {

    @Test
    public void request() {
        JSONObject result = _s2sClient.requestSync(new JSONObject(TIME_READ));
        assertNotNull(result);
        assertEquals(200, result.getInt("status"));
    }
}
