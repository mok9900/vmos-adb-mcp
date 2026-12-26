package io.vmosbridge.proxy;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class DiagnosticsTest {
    interface Fixture { void serve(Socket socket) throws Exception; }
    private JSONObject check(String proto, String user, Fixture fixture) throws Exception {
        try (ServerSocket listener=new ServerSocket(0,1,InetAddress.getLoopbackAddress())) {
            listener.setSoTimeout(5000);
            FutureTask<Void> work=new FutureTask<>(()->{
                try (Socket peer=listener.accept()) { peer.setSoTimeout(5000); fixture.serve(peer); }
                return null;
            });
            Thread t=new Thread(work); t.setDaemon(true); t.start();
            JSONObject r=Diagnostics.test(new JSONObject().put("type",proto).put("host",listener.getInetAddress().getHostAddress())
                .put("port",listener.getLocalPort()).put("user",user).put("password","fixture-only"),proto);
            work.get(6,TimeUnit.SECONDS);
            assertTrue(r.getBoolean("tcp"));
            assertFalse(r.toString().contains("fixture-only"));
            return r;
        }
    }
    private static String readHeader(Socket s) throws IOException {
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        while (b.size()<2048) {
            int ch=s.getInputStream().read(); if(ch<0) throw new EOFException();
            b.write(ch);
            String x=b.toString(StandardCharsets.US_ASCII);
            if(x.endsWith("\r\n\r\n")) return x;
        }
        throw new IOException("header too long");
    }
    @Test public void httpAuthenticationRejected() throws Exception {
        JSONObject r=check("http","alice",s->{
            String req=readHeader(s);
            assertTrue(req.startsWith("CONNECT example.com:443 HTTP/1.1\r\n"));
            assertTrue(req.contains("Proxy-Authorization: Basic "));
            s.getOutputStream().write("HTTP/1.1 407 Proxy Authentication Required\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        });
        assertEquals("AUTH",r.getString("failed_stage"));
        assertEquals(407,r.getInt("http_status"));
        assertEquals("rejected_or_unsupported",r.getString("auth_status"));
    }
    @Test public void openHttpProxyDoesNotClaimCredentialAuthentication() throws Exception {
        JSONObject r=check("http","",s->{
            String req=readHeader(s);
            assertFalse(req.contains("Proxy-Authorization:"));
            s.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            assertEquals(22,s.getInputStream().read());
        });
        assertEquals("not_required_for_connect",r.getString("auth_status"));
        assertEquals("TLS",r.getString("failed_stage"));
        assertFalse(r.getBoolean("ok"));
    }
    @Test public void httpTruncatedResponseIsNotSuccess() throws Exception {
        JSONObject r=check("http","",s->{
            readHeader(s);
            s.getOutputStream().write("HTTP/1.1 200 OK\r\n".getBytes(StandardCharsets.US_ASCII));
        });
        assertEquals("PROTOCOL",r.getString("failed_stage"));
        assertFalse(r.optBoolean("connect"));
    }
    @Test public void socksPasswordRejectionIsAnAuthFailure() throws Exception {
        JSONObject r=check("socks5","alice",s->{
            DataInputStream in=new DataInputStream(s.getInputStream()); OutputStream out=s.getOutputStream();
            assertArrayEquals(new byte[]{5,1,2},in.readNBytes(3)); out.write(new byte[]{5,2});
            assertEquals(1,in.readUnsignedByte());
            assertEquals("alice",new String(in.readNBytes(in.readUnsignedByte()),StandardCharsets.UTF_8));
            assertEquals("fixture-only",new String(in.readNBytes(in.readUnsignedByte()),StandardCharsets.UTF_8));
            out.write(new byte[]{1,1});
        });
        assertEquals("AUTH",r.getString("failed_stage"));
        assertFalse(r.optBoolean("connect"));
        assertEquals("rejected",r.getString("auth_status"));
    }
    @Test public void socksAuthAndTunnelSuccessDoNotImplyTlsSuccess() throws Exception {
        JSONObject r=check("socks5","alice",s->{
            DataInputStream in=new DataInputStream(s.getInputStream()); OutputStream out=s.getOutputStream();
            assertArrayEquals(new byte[]{5,1,2},in.readNBytes(3)); out.write(new byte[]{5,2});
            assertEquals(1,in.readUnsignedByte()); in.readNBytes(in.readUnsignedByte()); in.readNBytes(in.readUnsignedByte());
            out.write(new byte[]{1,0});
            assertArrayEquals(new byte[]{5,1,0,3},in.readNBytes(4));
            assertEquals("example.com",new String(in.readNBytes(in.readUnsignedByte()),StandardCharsets.US_ASCII));
            assertEquals(443,in.readUnsignedShort());
            out.write(new byte[]{5,0,0,1,127,0,0,1,1,(byte)187});
            assertEquals(22,in.readUnsignedByte()); // Real client TLS handshake begins; fixture does not serve TLS.
        });
        assertTrue(r.getBoolean("auth"));
        assertEquals("credentials_verified",r.getString("auth_status"));
        assertTrue(r.getBoolean("connect"));
        assertEquals("TLS",r.getString("failed_stage"));
        assertFalse(r.getBoolean("ok"));
    }
}
