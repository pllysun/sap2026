package com.sap;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.fail;

class Issue57FailureProbeTest {
    @Test
    void controlledFailure() {
        fail("Issue #57: controlled Surefire failure");
    }
}
