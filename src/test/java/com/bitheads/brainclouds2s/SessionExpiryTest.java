package com.bitheads.brainclouds2s;

import static com.bitheads.brainclouds2s.CannedServer.EXPIRED;
import static com.bitheads.brainclouds2s.CannedServer.OK;
import static com.bitheads.brainclouds2s.CannedServer.tagOf;
import static com.bitheads.brainclouds2s.CannedServer.tagged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;

import org.junit.Test;

import com.bitheads.brainclouds2s.CannedServer.Results;

public class SessionExpiryTest extends TestFixtureBase {

    @Test
    public void packetLevelRecovers() throws Exception {
        String original = _s2sClient.getSessionId();
        Field sessionId = BrainCloudS2S.class.getDeclaredField("_sessionId");
        sessionId.setAccessible(true);
        sessionId.set(_s2sClient, "bogus-session");

        runSimple(TIME_READ);

        assertNotNull(_s2sClient.getSessionId());
        assertNotEquals("bogus-session", _s2sClient.getSessionId());
        assertNotEquals(original, _s2sClient.getSessionId());
    }

    @Test
    public void messageLevelRecovers() {
        CannedServer server = new CannedServer();
        int[] aCalls = { 0 };
        server.onRequest = m -> "a".equals(tagOf(m)) && aCalls[0]++ == 0 ? EXPIRED : OK;
        BrainCloudS2S client = server.client();

        Results a = new Results();
        Results b = new Results();
        client.request(tagged("a"), a.callback());
        client.request(tagged("b"), b.callback());
        assertTrue("Timeout", pumpUntil(client, () -> a.list.size() + b.list.size() == 2));

        assertEquals(200, a.list.get(0).getInt("status"));
        assertEquals(200, b.list.get(0).getInt("status"));
        assertEquals("Re-auth count", 2, server.auths);
        assertEquals("a resent once", 2, server.sent("a"));
        assertEquals("b sent once", 1, server.sent("b"));
        assertEquals("Resend uses the new session", "s2", server.packets.get(1).getString("sessionId"));
        assertEquals("s2", client.getSessionId());
        client.disconnect();
    }

    @Test
    public void retryLimit() {
        CannedServer server = new CannedServer();
        int[] cCalls = { 0 };
        server.onRequest = m -> {
            String tag = tagOf(m);
            if ("a".equals(tag)) return EXPIRED;
            if ("c".equals(tag)) return cCalls[0]++ == 0 ? EXPIRED : OK;
            return OK;
        };
        BrainCloudS2S client = server.client();

        Results a = new Results();
        Results b = new Results();
        client.request(tagged("a"), a.callback());
        client.request(tagged("b"), b.callback());
        assertTrue("Timeout", pumpUntil(client, () -> a.list.size() + b.list.size() == 2));

        assertEquals(403, a.list.get(0).getInt("status"));
        assertEquals(40365, a.list.get(0).getInt("reason_code"));
        assertEquals("a sent + 3 retries", 4, server.sent("a"));
        assertEquals("Initial auth + 3 re-auths", 4, server.auths);
        assertEquals(200, b.list.get(0).getInt("status"));

        // Retry count reset: a later expiry still recovers
        Results c = new Results();
        client.request(tagged("c"), c.callback());
        assertTrue("Timeout", pumpUntil(client, () -> c.list.size() == 1));
        assertEquals(200, c.list.get(0).getInt("status"));
        client.disconnect();
    }

    @Test
    public void reauthFailureFailsQueue() {
        CannedServer server = new CannedServer();
        server.failAuths.add(2);
        server.onRequest = m -> EXPIRED;
        BrainCloudS2S client = server.client();

        Results a = new Results();
        Results b = new Results();
        client.request(tagged("a"), a.callback());
        client.request(tagged("b"), b.callback());
        assertTrue("Timeout", pumpUntil(client, () -> a.list.size() + b.list.size() == 2));

        assertEquals(40211, a.list.get(0).getInt("reason_code"));
        assertEquals(40211, b.list.get(0).getInt("reason_code"));
        assertEquals("a not resent after auth failure", 1, server.sent("a"));
        assertEquals("b never sent", 0, server.sent("b"));
        assertEquals(1, a.list.size());
        assertEquals(1, b.list.size());
        client.disconnect();
    }

    @Test
    public void otherErrorsNotRetried() {
        CannedServer server = new CannedServer();
        server.onRequest = m -> {
            String tag = tagOf(m);
            if ("a".equals(tag)) return "{\"status\":500,\"reason_code\":40001,\"severity\":\"ERROR\"}";
            if ("b".equals(tag)) return "{\"status\":403,\"reason_code\":40304,\"severity\":\"ERROR\"}";
            return OK;
        };
        BrainCloudS2S client = server.client();

        Results a = new Results();
        Results b = new Results();
        Results c = new Results();
        client.request(tagged("a"), a.callback());
        client.request(tagged("b"), b.callback());
        client.request(tagged("c"), c.callback());
        assertTrue("Timeout", pumpUntil(client, () -> a.list.size() + b.list.size() + c.list.size() == 3));

        assertEquals(500, a.list.get(0).getInt("status"));
        assertEquals(40304, b.list.get(0).getInt("reason_code"));
        assertEquals(200, c.list.get(0).getInt("status"));
        assertEquals("No re-auth", 1, server.auths);
        assertEquals(1, server.sent("a"));
        assertEquals(1, server.sent("b"));
        assertEquals("s1", client.getSessionId());
        client.disconnect();
    }
}
