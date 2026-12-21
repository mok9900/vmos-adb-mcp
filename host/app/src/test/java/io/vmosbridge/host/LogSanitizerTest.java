package io.vmosbridge.host;

import org.junit.Test;
import static org.junit.Assert.*;

public final class LogSanitizerTest {
    @Test public void authorizationHeaderDoesNotLeaveBearerPayload() {
        String raw = "E/App Authorization: Bearer fake.credential.value\nE/App socket closed";
        String clean = LogSanitizer.sanitize(raw);
        assertFalse(clean.contains("fake.credential"));
        assertTrue(clean.contains("socket closed"));
    }

    @Test public void quotedJsonAndProxyUserInfoAreSuppressed() {
        String raw = "E/App {\"api_key\":\"fixture key\"}\nE/App socks5://test:abc123@localhost";
        String clean = LogSanitizer.sanitize(raw);
        assertFalse(clean.contains("fixture key"));
        assertFalse(clean.contains("abc123"));
    }

    @Test public void privateKeyBlocksNeverReturnPayload() {
        String raw = "-----BEGIN ENCRYPTED PRIVATE KEY-----\nfixture-body\n-----END ENCRYPTED PRIVATE KEY-----\nretained";
        String clean = LogSanitizer.sanitize(raw);
        assertFalse(clean.contains("fixture-body"));
        assertTrue(clean.endsWith("retained"));
    }

    @Test public void unremarkableErrorsSurvive() {
        String raw = "E/Net: unable to open fixture socket\n";
        assertEquals(raw, LogSanitizer.sanitize(raw));
    }
}
