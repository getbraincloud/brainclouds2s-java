package com.bitheads.brainclouds2s;

import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONObject;
import org.junit.Test;

public class AutoAuthTest extends TestFixtureBase {
    public AutoAuthTest() {
        m_autoAuth = true;
    }

    @Test
    public void firstRequestAuthenticates() {
        assertNull(_s2sClient.getSessionId());
        runSimple(TIME_READ);
        assertNotNull(_s2sClient.getSessionId());
    }

    @Test
    public void runScript() {
        runSimple("{\"service\":\"script\",\"operation\":\"RUN\",\"data\":{\"scriptName\":\"testScript2\"}}");
    }

    @Test
    public void successiveCalls() {
        runQueued(_s2sClient, 5, TIME_READ, TIME_READ, TIME_READ, TIME_READ, TIME_READ);
    }

    @Test
    public void badRequest() {
        runSimpleExpectFail("{\"service\":\"bad_service\",\"operation\":\"bad_op\",\"data\":{}}");
        // Queued with the auth: only the bad one fails
        BrainCloudS2S client = newClient(true, null);
        try {
            runQueued(client, 2, TIME_READ, BAD_OP, TIME_READ);
        } finally {
            client.disconnect();
        }
    }

    @Test
    public void badSecretFails() {
        BrainCloudS2S client = newClient(true, "null");
        try {
            List<JSONObject> results = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                client.request(new JSONObject(TIME_READ), (BrainCloudS2S context, JSONObject json) -> results.add(json));
            }
            assertTrue("Not every request called back", pumpUntil(client, () -> results.size() == 3));
            for (JSONObject r : results) {
                assertNotNull(r);
                assertNotEquals(200, r.getInt("status"));
                assertNotEquals("Expected the auth error", 40365, r.optInt("reason_code"));
            }
            assertNull(client.getSessionId());
        } finally {
            client.disconnect();
        }
    }
}
