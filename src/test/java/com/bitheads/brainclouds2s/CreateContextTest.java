package com.bitheads.brainclouds2s;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CreateContextTest {

    @Test
    public void create() {
        BrainCloudS2S client = TestFixtureBase.newClient(false, null);
        assertTrue(client.isIsInitialized());
        assertNull("New context shouldn't have a session", client.getSessionId());
        client.disconnect();
    }
}
