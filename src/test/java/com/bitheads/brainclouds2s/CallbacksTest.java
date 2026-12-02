package com.bitheads.brainclouds2s;

import static com.bitheads.brainclouds2s.CannedServer.OK;
import static com.bitheads.brainclouds2s.CannedServer.tagOf;
import static com.bitheads.brainclouds2s.CannedServer.tagged;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import com.bitheads.brainclouds2s.CannedServer.Results;

public class CallbacksTest extends TestFixtureBase {

    @Test
    public void runWithTimeout() {
        processedCount = 0;
        successCount = 0;
        _s2sClient.request(new JSONObject(TIME_READ), (BrainCloudS2S context, JSONObject jsonData) -> {
            if (jsonData != null && jsonData.getInt("status") == 200) successCount++;
            processedCount++;
        });

        long start = System.currentTimeMillis();
        _s2sClient.runCallbacks(20 * 1000); // The request
        _s2sClient.runCallbacks(2 * 1000);  // Nothing pending, returns after the timeout
        if (System.currentTimeMillis() - start > 25 * 1000) fail("runCallbacks didn't honour its timeout");

        if (processedCount != 1) fail("processedCount != 1");
        if (successCount != 1) fail("successCount != 1");
    }

    @Test
    public void nullCallback() {
        _s2sClient.request(new JSONObject(TIME_READ), null);
        runSimple(TIME_READ); // Queued behind the null-callback one
    }

    @Test
    public void errorReturnsJson() {
        CannedServer server = new CannedServer();
        server.onRequestRaw = m -> {
            switch (tagOf(m)) {
                case "network": return null;                // No response at all
                case "empty": return new JSONObject();       // Empty body
                case "packet": return new JSONObject("{\"status\":500,\"reason_code\":40001}"); // HTTP error, no messages
                case "nomessages": return new JSONObject().put("packetId", 1).put("messageResponses", new JSONArray());
                default: return new JSONObject().put("messageResponses", new JSONArray().put(new JSONObject(OK)));
            }
        };
        BrainCloudS2S client = server.client();

        String[] tags = { "network", "empty", "packet", "nomessages", "ok" };
        Results results = new Results();
        for (String tag : tags) client.request(tagged(tag), results.callback());
        assertTrue("Timeout", pumpUntil(client, () -> results.list.size() == tags.length));

        for (int i = 0; i < tags.length; i++) {
            JSONObject r = results.list.get(i);
            assertNotNull(tags[i] + ": null callback", r);
            assertTrue(tags[i] + ": no status", r.has("status"));
        }
        assertEquals(900, results.list.get(0).getInt("status"));
        assertEquals(900, results.list.get(1).getInt("status"));
        assertEquals(500, results.list.get(2).getInt("status"));
        assertEquals(900, results.list.get(3).getInt("status"));
        assertEquals("Queue still runs", 200, results.list.get(4).getInt("status"));
        client.disconnect();
    }
}
