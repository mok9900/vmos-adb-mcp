package io.vmosbridge.host;

import static org.junit.Assert.*;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class AdbSessionCheckTest {
    @Test public void healthyLocalSessionDoesNotRedial() throws Exception {
        assertEquals("device", AdbSessionCheck.check(() -> true, () -> {
            throw new AssertionError("An active session should not be reopened");
        }, () -> "uid=2000(shell) gid=2000(shell)"));
    }
    @Test public void disconnectedLocalSessionOpensExactlyOnce() throws Exception {
        AtomicInteger dials = new AtomicInteger();
        assertEquals("device", AdbSessionCheck.check(() -> false, () ->
            dials.incrementAndGet() == 1, () -> "uid=2000(shell) gid=2000(shell)"));
        assertEquals(1, dials.get());
    }
    @Test(expected = IOException.class)
    public void failedDialNeverReadsIdentity() throws Exception {
        AdbSessionCheck.check(() -> false, () -> false, () -> {
            throw new AssertionError("Identity cannot be read without a session");
        });
    }
    @Test public void incidentalUidTextIsNotAResult() throws Exception {
        assertEquals("unknown", AdbSessionCheck.check(() -> true, () -> false,
            () -> "error while reading uid=2000(shell)"));
    }
}
