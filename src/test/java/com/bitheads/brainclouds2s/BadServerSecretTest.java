package com.bitheads.brainclouds2s;

import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import org.json.JSONObject;
import org.junit.Test;

public class BadServerSecretTest extends TestFixtureBase {

    public BadServerSecretTest() {
        m_serverSecretOverride = "null";
        m_expectAuthFail = true;
    }

    @Test
    public void authFails() {
        TestResult tr = new TestResult();
        _s2sClient.authenticate(tr);
        JSONObject result = tr.getResult(_s2sClient);
        assertNotNull(result);
        assertNotEquals(200, result.getInt("status"));
        runSimpleExpectFail(TIME_READ);
    }

    @Test
    public void successiveCallsFail() {
        runQueued(_s2sClient, 0, TIME_READ, TIME_READ, TIME_READ, TIME_READ, TIME_READ);
    }
}
