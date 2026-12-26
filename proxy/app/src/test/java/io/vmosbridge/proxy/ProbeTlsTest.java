package io.vmosbridge.proxy;

import java.io.*;
import java.net.*;
import javax.net.ssl.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.util.concurrent.*;
import org.json.JSONObject;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;

/** HTTPS through a local CONNECT fixture. All destination names are .test, no public traffic. */
public final class ProbeTlsTest {
    private static SSLContext context;
    @BeforeClass public static void localCertificate() throws Exception {
        Path dir=Files.createTempDirectory("probe-test");
        Path file=dir.resolve("test.p12");
        String password="disposable-test";
        try {
            Process process=new ProcessBuilder(System.getProperty("java.home")+"/bin/keytool","-genkeypair",
                "-alias","local","-keyalg","RSA","-keysize","2048","-keystore",file.toString(),
                "-storetype","PKCS12","-storepass",password,"-dname","CN=fixture.test",
                "-ext","SAN=DNS:fixture.test","-validity","1","-noprompt").redirectErrorStream(true).start();
            assertTrue(process.waitFor(25,TimeUnit.SECONDS));assertEquals(0,process.exitValue());
            KeyStore keys=KeyStore.getInstance("PKCS12");
            try(InputStream in=Files.newInputStream(file)){keys.load(in,password.toCharArray());}
            KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            km.init(keys,password.toCharArray());
            TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tm.init(keys);
            context=SSLContext.getInstance("TLS");
            context.init(km.getKeyManagers(),tm.getTrustManagers(),null);
        } finally {Files.deleteIfExists(file);Files.deleteIfExists(dir);}
    }
    private static String request(Socket s)throws Exception{
        BufferedReader r=new BufferedReader(new InputStreamReader(s.getInputStream(),StandardCharsets.US_ASCII));
        String line=r.readLine();
        while(true){String next=r.readLine();if(next==null)throw new EOFException();if(next.isEmpty())break;}
        return line;
    }
    private JSONObject check(String domain,int status,String reply)throws Exception{
        try(ServerSocket fixture=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"));Socket client=new Socket(Proxy.NO_PROXY)){
            fixture.setSoTimeout(5000);
            FutureTask<Void> server=new FutureTask<>(()->{
                try(Socket socket=fixture.accept()){
                    socket.setSoTimeout(5000);
                    assertEquals("CONNECT "+domain+":443 HTTP/1.1",request(socket));
                    socket.getOutputStream().write("HTTP/1.1 200 OK\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    try(SSLSocket tls=(SSLSocket)context.getSocketFactory().createSocket(socket,"localhost",socket.getPort(),true)){
                        tls.setUseClientMode(false);
                        tls.startHandshake();
                        assertEquals("GET / HTTP/1.1",request(tls));
                        String response="HTTP/1.1 "+status+" Test\r\nContent-Length: "+reply.length()+"\r\n\r\n"+reply;
                        tls.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
                        tls.getOutputStream().flush();
                    }catch(IOException exc){if("fixture.test".equals(domain))throw exc;}
                }return null;
            });
            Thread t=new Thread(server);t.setDaemon(true);t.start();
            JSONObject cfg=new JSONObject().put("host","127.0.0.1").put("port",fixture.getLocalPort()).put("type","http");
            JSONObject result=Diagnostics.probe(cfg,"http",false,client,domain,true,context.getSocketFactory());
            server.get(8,TimeUnit.SECONDS);
            return result;
        }
    }
    @Test public void validatedIp()throws Exception{
        JSONObject result=check("fixture.test",200,"8.8.8.8");
        assertTrue(result.getBoolean("ok"));assertEquals("8.8.8.8",result.getString("ip"));
    }
    @Test public void wrongHostname()throws Exception{
        JSONObject result=check("other.test",200,"8.8.8.8");
        assertFalse(result.has("ip"));assertEquals("TLS",result.getString("failed_stage"));
    }
    @Test public void badStatus()throws Exception{
        JSONObject result=check("fixture.test",500,"8.8.8.8");
        assertFalse(result.has("ip"));assertEquals("HTTPS",result.getString("failed_stage"));
    }
    @Test public void malformedBody()throws Exception{
        JSONObject result=check("fixture.test",200,"not an address");
        assertFalse(result.has("ip"));assertEquals("IP",result.getString("failed_stage"));
    }
}