package io.vmosbridge.host;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class HostFailureDiagnosticTest {
    @Test public void timeoutRetainsAnObservedTunnelCategory() {
        assertEquals("TUNNEL_AUTH_ERROR", HostFailureDiagnostic.select("TUNNEL","TUNNEL_NOT_READY","AUTH"));
        assertEquals("TUNNEL_TLS_ERROR", HostFailureDiagnostic.select("TUNNEL","TUNNEL_NOT_READY","TLS"));
        assertEquals("TUNNEL_DNS_ERROR", HostFailureDiagnostic.select("TUNNEL","TUNNEL_NOT_READY","DNS"));
    }
    @Test public void arbitraryObservationsAreNeverReflected() {
        assertEquals("TUNNEL_NOT_READY",HostFailureDiagnostic.select("TUNNEL","TUNNEL_NOT_READY","fixture secret"));
        assertEquals("TUNNEL_NOT_READY",HostFailureDiagnostic.select("TUNNEL","TUNNEL_NOT_READY",null));
    }
    @Test public void otherFailuresAreNotReclassified() {
        assertEquals("CONNECTION_REFUSED",HostFailureDiagnostic.select("ADB","CONNECTION_REFUSED","AUTH"));
        assertEquals("PERMISSION_DENIED",HostFailureDiagnostic.select("TUNNEL","PERMISSION_DENIED","DNS"));
    }
}
