package com.bitheads.brainclouds2s;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.json.JSONArray;
import org.json.JSONObject;

// Fixed server responses fed through BrainCloudS2S._transport.
class CannedServer implements Function<JSONObject, JSONObject> {
    static final String EXPIRED = "{\"status\":403,\"reason_code\":40365,\"severity\":\"ERROR\",\"status_message\":\"Session expired\"}";
    static final String OK = "{\"status\":200,\"data\":{}}";
    static final String AUTH_FAILED = "{\"status\":403,\"reason_code\":40211,\"severity\":\"ERROR\",\"status_message\":\"Auth failed\"}";

    int auths = 0;
    List<Integer> failAuths = new ArrayList<>();
    List<JSONObject> packets = new ArrayList<>();
    // Message for messageResponses[0]
    Function<JSONObject, String> onRequest;
    // Whole packet instead (null = no response); wins over onRequest
    Function<JSONObject, JSONObject> onRequestRaw;

    @Override
    public JSONObject apply(JSONObject packet) {
        JSONObject message = packet.getJSONArray("messages").getJSONObject(0);
        JSONObject response;
        if ("authenticationV2".equals(message.getString("service"))) {
            auths++;
            response = failAuths.contains(auths)
                ? new JSONObject(AUTH_FAILED)
                : new JSONObject().put("status", 200).put("data", new JSONObject().put("sessionId", "s" + auths));
        } else {
            packets.add(new JSONObject(packet.toString()));
            if (onRequestRaw != null) return onRequestRaw.apply(message);
            response = new JSONObject(onRequest.apply(message));
        }
        return new JSONObject()
            .put("packetId", packet.getLong("packetId"))
            .put("messageResponses", new JSONArray().put(response));
    }

    int sent(String tag) {
        int n = 0;
        for (JSONObject p : packets) {
            if (tag.equals(tagOf(p.getJSONArray("messages").getJSONObject(0)))) n++;
        }
        return n;
    }

    static String tagOf(JSONObject message) {
        return message.getJSONObject("data").optString("tag");
    }

    static JSONObject tagged(String tag) {
        return new JSONObject(TestFixtureBase.TIME_READ).put("data", new JSONObject().put("tag", tag));
    }

    // An authenticated context talking to this server.
    BrainCloudS2S client() {
        BrainCloudS2S client = new BrainCloudS2S();
        client.init("app", "server", "secret", "http://localhost.invalid", false);
        client._transport = this;

        TestResult tr = new TestResult();
        client.authenticate(tr);
        assertEquals(200, tr.getResult(client).getInt("status"));
        return client;
    }

    static class Results {
        List<JSONObject> list = new ArrayList<>();
        IS2SCallback callback() {
            return (BrainCloudS2S context, JSONObject json) -> list.add(json);
        }
    }
}
