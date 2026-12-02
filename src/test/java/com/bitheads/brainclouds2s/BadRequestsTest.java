package com.bitheads.brainclouds2s;

import org.junit.Test;

public class BadRequestsTest extends TestFixtureBase {

    @Test
    public void singleBadRequest() {
        runSimpleExpectFail(BAD_OP);
    }

    @Test
    public void queueWithOneBad() {
        runQueued(_s2sClient, 4, TIME_READ, TIME_READ, BAD_OP, TIME_READ, TIME_READ);
    }
}
