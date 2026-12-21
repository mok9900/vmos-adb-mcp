package io.vmosbridge.host;

import android.app.*;
import android.content.*;
import android.os.*;
import java.lang.Process;
import android.util.Log;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class HostService extends Service {
    private static final String TAG="VmosHost";
    private final AtomicBoolean running=new AtomicBoolean(false);
    private volatile Process tunnel;
    private volatile McpServer mcp;
    private volatile OpenAiProxy proxy;
    private Thread thread;
    private PowerManager.WakeLock wake;
    private volatile String lastStatus="STARTING";
    private volatile boolean reconnectRequested;
    private volatile String networkDiagnostic="";

    @Override public void onCreate(){
        super.onCreate();
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("mcp_host","기기 연결 상태",NotificationManager.IMPORTANCE_LOW));
        PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);
        wake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"VMOS:MCPHost");wake.setReferenceCounted(false);
    }
    @Override public int onStartCommand(Intent i,int f,int id){
        startForeground(41,notification(lastStatus));
        if(running.compareAndSet(false,true)){
            status("STARTING");
            wake.acquire();
            thread=new Thread(this::loop,"vmos-mcp-supervisor");thread.start();
        }
        else if(i!=null&&"RECONNECT".equals(i.getAction())){reconnectRequested=true;status("STARTING");}
        else status(lastStatus);
        return START_STICKY;
    }
    private Notification notification(String message){
        PendingIntent pi=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,"mcp_host").setContentTitle("VMOS Connect").setContentText(HostStatus.title(message,true)).setStyle(new Notification.BigTextStyle().bigText(HostStatus.guide(message,true))).setSmallIcon(android.R.drawable.stat_sys_upload).setOngoing(true).setContentIntent(pi).build();
    }
    private void status(String value){
        lastStatus=value;
        getSharedPreferences("host",0).edit().putString("status",value).putLong("status_time",System.currentTimeMillis()).apply();
        if(value.equals("NATIVE_TUNNEL_READY"))getSharedPreferences("host",0).edit().putLong("last_connected_at",System.currentTimeMillis()).putInt("retry_count",0).apply();
        Log.i(TAG,value);
        getSystemService(NotificationManager.class).notify(41,notification(value));
    }
    private void loop(){
        long delay=2;
        while(running.get()){
            reconnectRequested=false;networkDiagnostic="";
            String stage="CONFIG";
            try{
                JSONObject cfg;
                try{cfg=Config.load(this);status("CONFIG_ENCRYPTED");}catch(Exception e){status("CONFIG_FAILED_"+e.getClass().getSimpleName());getSharedPreferences("host",0).edit().putBoolean("enabled",false).apply();running.set(false);stopSelf();return;}
                stage="ADB";
                LocalAdb adb=LocalAdb.get(this);
                if(!adb.isConnected()&&!adb.connectLocal(5555))throw new IOException("Local ADB failed");
                String ident=new String(adb.readService("shell:id",4096),StandardCharsets.UTF_8);
                if(!ident.contains("uid="))throw new IOException("Local shell failed");
                status("LOCAL_ADB_READY");
                stage="MCP_BIND";
                mcp=new McpServer(this,5555);mcp.start(10000,false);
                status("LOCAL_MCP_LISTENING");
                if(new File(getFilesDir(),"extended-test-enabled").isFile())try(FileOutputStream out=new FileOutputStream(new File(getFilesDir(),"extended-test-endpoint"))){out.write(mcp.url().getBytes(StandardCharsets.UTF_8));}
                stage="MCP_INFO";
                JSONObject info=rpc(mcp.url(),"device_info");
                if(info.getJSONObject("result").optBoolean("isError"))throw new IOException("Local MCP failed");
                status("LOCAL_MCP_DEVICE_INFO_PASS");
                stage="MCP_SCREENSHOT";
                JSONObject shot=rpc(mcp.url(),"screenshot");
                if(shot.getJSONObject("result").optBoolean("isError")||!"image".equals(shot.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("type")))throw new IOException("Local screenshot failed");
                status("LOCAL_MCP_SCREENSHOT_PASS");
                stage="BINARY";
                File bin=new File(getApplicationInfo().nativeLibraryDir,"libtunnel_client.so");
                if(!bin.isFile())throw new IOException("Missing bundled binary");
                Process help=new ProcessBuilder(bin.getAbsolutePath(),"help").redirectErrorStream(true).start();
                Thread helpDrain=drain(help,false);
                if(!help.waitFor(15,TimeUnit.SECONDS)||help.exitValue()!=0){help.destroyForcibly();throw new IOException("Native executable failed");}
                status("NATIVE_BINARY_IN_APP_PASS");
                stage="TUNNEL";
                int healthPort;try(ServerSocket sock=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){healthPort=sock.getLocalPort();}
                proxy=new OpenAiProxy();
                ProcessBuilder pb=new ProcessBuilder(bin.getAbsolutePath(),"run","--health.listen-addr","127.0.0.1:"+healthPort);
                pb.directory(getFilesDir());pb.redirectErrorStream(true);
                var env=pb.environment();
                env.put("HOME",getFilesDir().getAbsolutePath());
                env.put("TMPDIR",getCacheDir().getAbsolutePath());
                env.put("SSL_CERT_DIR","/system/etc/security/cacerts");
                env.put("CONTROL_PLANE_API_KEY",cfg.getString("api_key"));
                env.put("CONTROL_PLANE_TUNNEL_ID",cfg.getString("tunnel_id"));
                env.put("MCP_SERVER_URL",mcp.url());
                env.put("CONTROL_PLANE_HTTP_PROXY",proxy.url());
                tunnel=pb.start();drain(tunnel,true);
                status("TUNNEL_PROCESS_STARTED");
                boolean ready=false;long began=SystemClock.elapsedRealtime();
                while(running.get()&&!reconnectRequested&&tunnel!=null&&tunnel.isAlive()){
                    boolean healthy=ready(healthPort)&&controlPlaneHealthy(healthPort);
                    if(healthy&&!ready){ready=true;delay=2;status("NATIVE_TUNNEL_READY");}
                    if(!healthy&&ready){ready=false;began=SystemClock.elapsedRealtime();status("TUNNEL_NETWORK_RETRY");}
                    if(!healthy&&SystemClock.elapsedRealtime()-began>20000&&lastStatus.equals("TUNNEL_PROCESS_STARTED"))status("TUNNEL_NETWORK_RETRY");
                    if(!healthy&&SystemClock.elapsedRealtime()-began>90000)throw new IOException("Tunnel readiness timeout");
                    if(healthy)getSharedPreferences("host",0).edit().putLong("status_time",System.currentTimeMillis()).apply();
                    Thread.sleep(2500);
                }
                if(running.get()&&!reconnectRequested)status("TUNNEL_PROCESS_EXITED");
            }catch(InterruptedException e){break;}
            catch(Exception e){status("HOST_RETRY_"+stage+"_"+e.getClass().getSimpleName()); String diag=stage+" "+HostFailureDiagnostic.select(stage,diagnostic(e),networkDiagnostic);getSharedPreferences("host",0).edit().putString("diagnostic",diag).putInt("retry_count",getSharedPreferences("host",0).getInt("retry_count",0)+1).apply();Log.i(TAG,"HOST_DIAGNOSTIC "+diag); try{LocalAdb.get(this).disconnect();}catch(Exception ignored){}}
            finally{cleanup();}
            if(running.get()&&!reconnectRequested)try{for(long t=0;t<delay*4&&running.get()&&!reconnectRequested;t++)Thread.sleep(250);delay=Math.min(60,delay*2);}catch(InterruptedException e){break;}
        }
        cleanup();
    }
    private static JSONObject rpc(String url,String tool)throws Exception{
        HttpURLConnection h=(HttpURLConnection)new URL(url).openConnection(Proxy.NO_PROXY);
        h.setConnectTimeout(5000);h.setReadTimeout(30000);h.setRequestMethod("POST");h.setDoOutput(true);h.setRequestProperty("Content-Type","application/json; charset=utf-8");h.setRequestProperty("Accept","application/json, text/event-stream");h.setRequestProperty("Connection","close");
        byte[] body=new JSONObject().put("jsonrpc","2.0").put("id",1).put("method","tools/call").put("params",new JSONObject().put("name",tool).put("arguments",new JSONObject())).toString().getBytes(StandardCharsets.UTF_8);
        h.setFixedLengthStreamingMode(body.length);try(OutputStream out=h.getOutputStream()){out.write(body);}
        int code=h.getResponseCode();if(code!=200){h.disconnect();throw new IOException("HTTP_STATUS_"+code);}
        try(InputStream in=h.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>16000000)throw new IOException("Response too big");out.write(b,0,n);}return new JSONObject(out.toString("UTF-8"));}finally{h.disconnect();}
    }
    private static String diagnostic(Exception e){
        String msg=e.getMessage();
        if(msg==null)return e.getClass().getSimpleName();
        if(msg.matches("HTTP_STATUS_[0-9]{3}"))return msg;
        String lower=msg.toLowerCase(java.util.Locale.ROOT);
        if(lower.contains("permission denied"))return "PERMISSION_DENIED";
        if(lower.contains("connection refused"))return "CONNECTION_REFUSED";
        if(lower.contains("cleartext"))return "CLEARTEXT_BLOCKED";
        if(lower.contains("address already in use"))return "ADDRESS_IN_USE";
        if(lower.contains("tunnel readiness"))return "TUNNEL_NOT_READY";
        if(lower.contains("timeout")||lower.contains("timed out"))return "TIMEOUT";
        if(lower.contains("local mcp failed"))return "MCP_TOOL_ERROR";
        if(lower.contains("local screenshot failed"))return "SCREENSHOT_TOOL_ERROR";
        if(lower.contains("native executable"))return "BINARY_EXEC_FAILED";
        StackTraceElement[] st=e.getStackTrace();return e.getClass().getSimpleName()+(st.length>0?" at "+st[0].getClassName()+"."+st[0].getMethodName()+":"+st[0].getLineNumber():"");
    }
    private boolean controlPlaneHealthy(int port){
        try{
            HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:"+port+"/health/control-plane").openConnection(Proxy.NO_PROXY);
            c.setConnectTimeout(1000);c.setReadTimeout(1500);
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[2048];int n;while((n=in.read(b))!=-1){if(out.size()+n>65536)return false;out.write(b,0,n);}
                JSONObject j=new JSONObject(out.toString("UTF-8"));
                return "ok".equals(j.optString("status"))&&!"backoff".equals(j.optString("state"));
            }finally{c.disconnect();}
        }catch(Exception e){return false;}
    }
    private boolean ready(int port){try{HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:"+port+"/readyz").openConnection(Proxy.NO_PROXY);c.setConnectTimeout(1000);c.setReadTimeout(1000);try{return c.getResponseCode()==200;}finally{c.disconnect();}}catch(Exception e){return false;}}
    private Thread drain(Process p,boolean classify){
        Thread t=new Thread(()->{try(BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream(),StandardCharsets.UTF_8))){String line;boolean dns=false,tls=false,auth=false;while((line=r.readLine())!=null){if(!classify)continue;String lower=line.toLowerCase(java.util.Locale.ROOT);
            if(!dns&&(lower.contains("no such host")||lower.contains("lookup")&&lower.contains("failed")||lower.contains("dns")&&lower.contains("error"))){dns=true;networkDiagnostic="DNS";getSharedPreferences("host",0).edit().putString("diagnostic","DNS").apply();Log.i(TAG,"TUNNEL_DNS_ERROR");}
            if(!tls&&(lower.contains("x509")||lower.contains("certificate signed by unknown authority"))){tls=true;networkDiagnostic="TLS";getSharedPreferences("host",0).edit().putString("diagnostic","TLS").apply();Log.i(TAG,"TUNNEL_TLS_ERROR");}
            if(!auth&&(lower.contains("unauthorized")||lower.contains("status=401")||lower.contains("status=403"))){auth=true;networkDiagnostic="AUTH";getSharedPreferences("host",0).edit().putString("diagnostic","AUTH").apply();Log.i(TAG,"TUNNEL_AUTH_ERROR");}
        }}catch(IOException ignored){}},"vmos-tunnel-drain");t.setDaemon(true);t.start();return t;
    }
    private synchronized void cleanup(){Process p=tunnel;tunnel=null;if(p!=null){p.destroy();try{if(!p.waitFor(2,TimeUnit.SECONDS))p.destroyForcibly();}catch(InterruptedException e){p.destroyForcibly();}}McpServer m=mcp;mcp=null;if(m!=null)m.stop();OpenAiProxy x=proxy;proxy=null;if(x!=null)x.close();}
    @Override public void onDestroy(){running.set(false);if(thread!=null)thread.interrupt();cleanup();if(wake!=null&&wake.isHeld())wake.release();super.onDestroy();}
    @Override public IBinder onBind(Intent i){return null;}
}
