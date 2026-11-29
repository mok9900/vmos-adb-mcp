package io.vmosbridge.host;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.MessageDigest;
import java.util.Set;
import java.util.concurrent.*;
import android.util.Base64;
import android.util.Log;

/** Loopback-only authenticated CONNECT relay. Uses Android DNS; TLS is end-to-end. */
final class OpenAiProxy implements Closeable {
    private final ServerSocket server;
    private final ExecutorService pool=Executors.newCachedThreadPool();
    private final Semaphore slots=new Semaphore(16);
    private final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
    private final String secret, expected;
    private volatile boolean closed;
    OpenAiProxy()throws IOException{
        byte[] b=new byte[24];new SecureRandom().nextBytes(b);
        secret=Base64.encodeToString(b,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);
        expected="Basic "+Base64.encodeToString(("vmos:"+secret).getBytes(StandardCharsets.US_ASCII),Base64.NO_WRAP);
        server=new ServerSocket(0,16,InetAddress.getByName("127.0.0.1"));
        pool.execute(()->{while(!closed){try{
            Socket s=server.accept();
            if(!slots.tryAcquire()){s.close();continue;}
            sockets.add(s);pool.execute(()->handle(s));
        }catch(IOException e){if(!closed)Log.i("VmosHost","PROXY_ACCEPT_ERROR");break;}}});
    }
    String url(){return "http://vmos:"+secret+"@127.0.0.1:"+server.getLocalPort();}
    private static String line(InputStream in)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int i=0;i<8192;i++){int b=in.read();if(b<0)throw new EOFException();if(b==10)return out.toString("US-ASCII").trim();if(b!=13)out.write(b);}
        throw new IOException("Header too long");
    }
    private static void reply(Socket s,String status)throws IOException{
        s.getOutputStream().write(("HTTP/1.1 "+status+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));s.getOutputStream().flush();
    }
    private void handle(Socket local){
        Socket remote=null;
        try{
            local.setSoTimeout(10000);
            InputStream in=local.getInputStream();
            String[] req=line(in).split(" ");
            String auth="";
            for(int i=0;i<64;i++){String h=line(in);if(h.isEmpty())break;if(h.regionMatches(true,0,"Proxy-Authorization:",0,20))auth=h.substring(20).trim();}
            if(!MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),auth.getBytes(StandardCharsets.US_ASCII))){reply(local,"407 Proxy Authentication Required");return;}
            if(req.length!=3||!req[0].equals("CONNECT")||!Set.of("api.openai.com:443","mtls.api.openai.com:443").contains(req[1].toLowerCase(java.util.Locale.ROOT))){reply(local,"403 Forbidden");return;}
            String host=req[1].substring(0,req[1].lastIndexOf(':'));
            InetAddress[] addresses;
            try{addresses=InetAddress.getAllByName(host);}catch(UnknownHostException e){Log.i("VmosHost","PROXY_ANDROID_DNS_FAILED");reply(local,"502 Bad Gateway");return;}
            Log.i("VmosHost","PROXY_ANDROID_DNS_OK");
            for(InetAddress address:addresses){
                if(address.isAnyLocalAddress()||address.isLoopbackAddress()||address.isLinkLocalAddress()||address.isSiteLocalAddress()||address.isMulticastAddress())continue;
                Socket candidate=new Socket();
                try{candidate.connect(new InetSocketAddress(address,443),6000);remote=candidate;break;}catch(IOException e){candidate.close();}
            }
            if(remote==null){Log.i("VmosHost","PROXY_ANDROID_TCP_FAILED");reply(local,"502 Bad Gateway");return;}
            sockets.add(remote);
            local.setSoTimeout(180000);remote.setSoTimeout(180000);
            reply(local,"200 Connection Established");
            Log.i("VmosHost","PROXY_ANDROID_TCP_OK");
            final Socket target=remote;
            Future<?> back=pool.submit(()->pump(target,local));
            pump(local,target);
            try{back.get(5,TimeUnit.SECONDS);}catch(Exception ignored){back.cancel(true);}
        }catch(IOException e){if(!closed)Log.i("VmosHost","PROXY_IO_"+e.getClass().getSimpleName());}
        finally{closeSocket(local);if(remote!=null)closeSocket(remote);slots.release();}
    }
    private void pump(Socket from,Socket to){try{
        byte[] buf=new byte[16384];InputStream in=from.getInputStream();OutputStream out=to.getOutputStream();int n;
        while((n=in.read(buf))!=-1){out.write(buf,0,n);out.flush();}
        to.shutdownOutput();
    }catch(IOException ignored){closeSocket(from);closeSocket(to);}}
    private void closeSocket(Socket s){sockets.remove(s);try{s.close();}catch(IOException ignored){}}
    @Override public void close(){closed=true;try{server.close();}catch(IOException ignored){}for(Socket s:sockets)closeSocket(s);pool.shutdownNow();}
}
