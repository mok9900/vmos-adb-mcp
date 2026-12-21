package io.vmosbridge.host;

import static org.junit.Assert.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import org.junit.Test;

public class TcpDiagnosticsTest {
    @Test public void connectsToAControlledLoopbackEndpoint() throws Exception {
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            listener.setSoTimeout(2000);
            TcpDiagnostics.Result result = TcpDiagnostics.probe("127.0.0.1", listener.getLocalPort());
            assertTrue(result.ok());
            assertEquals("tcp_connected", result.status());
            assertEquals("", result.error());
            assertTrue(result.elapsedMs() >= 0);
            try (Socket peer = listener.accept()) {
                assertTrue(peer.getInetAddress().isLoopbackAddress());
            }
        }
    }

    @Test public void closedLoopbackIsNotReportedAsATcpSuccess() throws Exception {
        int port;
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = listener.getLocalPort();
        }
        TcpDiagnostics.Result result = TcpDiagnostics.probe("127.0.0.1", port);
        assertFalse(result.ok());
        assertEquals("connect_failed", result.status());
        assertTrue(result.elapsedMs() >= 0);
    }

    @Test(expected = IllegalArgumentException.class)
    public void malformedNetworkUrlIsNotDialed() {
        TcpDiagnostics.probe("https://127.0.0.1", 443);
    }
}
