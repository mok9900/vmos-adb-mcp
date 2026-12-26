package io.vmosbridge.proxy;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class ProbeHttpTest {
    private static String parse(String raw) throws Exception {
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw.getBytes(StandardCharsets.US_ASCII)));
        return ProbeHttp.ipv4(in,ProbeHttp.read(in));
    }
    private static final String OK="HTTP/1.1 200 OK\r\n";
    @Test public void completeReplies() throws Exception {
        assertEquals("8.8.8.8",parse(OK+"Content-Length: 7\r\n\r\n8.8.8.8"));
        assertEquals("8.8.8.8",parse(OK+"Transfer-Encoding: chunked\r\n\r\n4\r\n8.8.\r\n3\r\n8.8\r\n0\r\n\r\n"));
        assertEquals("8.8.8.8",parse(OK+"Connection: close\r\n\r\n8.8.8.8\n"));
    }
    @Test public void rejectWrongOrTruncatedReplies(){
        for(String raw:new String[]{"HTTP/1.1 401 Unauthorized\r\n\r\n8.8.8.8",
            "HTTP/1.1 500 Error\r\n\r\n8.8.8.8","HTTP/1.1 302 Redirect\r\n\r\n8.8.8.8",
            OK+"Content-Length: 12\r\n\r\n8.8.8.8",OK+"Content-Length: 1024\r\n\r\n8.8.8.8",
            OK+"Transfer-Encoding: chunked\r\nContent-Length: 7\r\n\r\n8.8.8.8",
            OK+"Transfer-Encoding: chunked\r\n\r\n7\r\n8.8.8.8\r\n",OK+"Bad field\n",OK+"X: "+"a".repeat(16384)})
            assertThrows(IOException.class,()->parse(raw));
    }
    @Test public void invalidBodies(){
        for(String body:new String[]{"127.0.0.1","203.0.113.1","1.2.3","010.0.0.1","192.168.1.1","100.64.0.1","255.255.255.255",
            "123.4.5.256","<html>","", "8.8.8.8\n8.8.8.8","::1","2001:db8::1"})
            assertThrows(IOException.class,()->parse(OK+"\r\n"+body));
    }
    @Test public void mismatchedProtocolNeverDials() throws Exception {
        JSONObject cfg=new JSONObject().put("type","socks5").put("user","fixture").put("password","fixture-only");
        JSONObject result=Diagnostics.test(cfg,"http");
        assertEquals("PROFILE_PROTOCOL_MISMATCH",result.getString("error"));
        assertFalse(result.has("tcp"));
        assertFalse(result.toString().contains("fixture"));
    }
}