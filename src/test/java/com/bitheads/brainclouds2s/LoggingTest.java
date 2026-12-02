package com.bitheads.brainclouds2s;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

import org.junit.Test;

public class LoggingTest extends TestFixtureBase {

    // Captures (doesn't echo) the log of an authenticate + request.
    private String captureLog() {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buffer, true));
        try {
            TestResult tr = new TestResult();
            _s2sClient.authenticate(tr);
            tr.getResult(_s2sClient);
            runSimple(TIME_READ);
        } finally {
            System.setOut(original);
        }
        return buffer.toString();
    }

    @Test
    public void secretRedaction() {
        String log = captureLog();
        String sessionId = _s2sClient.getSessionId();
        assertTrue("Nothing logged", log.contains("OUTGOING"));
        assertFalse("Server secret in log", log.contains(serverSecret()));
        assertFalse("Session id in log", log.contains(sessionId));

        _s2sClient.showSecretLogs(true);
        log = captureLog();
        assertTrue("Server secret not shown with showSecretLogs", log.contains(serverSecret()));
        assertTrue("Session id not shown with showSecretLogs", log.contains(_s2sClient.getSessionId()));
    }
}
