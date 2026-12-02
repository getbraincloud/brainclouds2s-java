package com.bitheads.brainclouds2s;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.json.JSONObject;
import org.junit.Test;

public class ValidContextTest extends TestFixtureBase {

    @Test
    public void authenticate() {
        TestResult tr = new TestResult();
        _s2sClient.authenticate(tr);
        JSONObject result = tr.getResult(_s2sClient);
        assertNotNull(result);
        assertEquals(200, result.getInt("status"));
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
    public void badRequestJson() {
        TestResult tr = new TestResult();
        _s2sClient.request(new JSONObject(), tr);
        JSONObject result = tr.getResult(_s2sClient);
        assertNotNull("No callback for an empty request", result);
        assertNotEquals(200, result.getInt("status"));
        runSimple(TIME_READ);
    }

    @Test
    public void badRequest() {
        runSimpleExpectFail("{\"service\":\"bad_service\",\"operation\":\"bad_op\",\"data\":{}}");
        runSimple(TIME_READ);
    }

    @Test
    public void runScriptUnicode() {
        String text = "Player wysłał(a) ci zaproszenie do znajomych — 日本語 ✓";
        JSONObject request = new JSONObject()
            .put("service", "script")
            .put("operation", "RUN")
            .put("data", new JSONObject()
                .put("scriptName", "testScript2")
                .put("scriptData", new JSONObject().put("text", text)));

        TestResult tr = new TestResult();
        _s2sClient.request(request, tr);
        JSONObject result = tr.getResult(_s2sClient);
        assertNotNull(result);
        assertEquals(200, result.getInt("status"));
    }

    @Test
    public void requestBeforeAuthFails() {
        BrainCloudS2S client = newClient(false, null);
        try {
            TestResult tr = new TestResult();
            client.request(new JSONObject(TIME_READ), tr);
            JSONObject result = tr.getResult(client);
            assertNotNull("No callback", result);
            assertNotEquals(200, result.getInt("status"));
            assertNull("Context authenticated itself", client.getSessionId());
        } finally {
            client.disconnect();
        }
    }
}
