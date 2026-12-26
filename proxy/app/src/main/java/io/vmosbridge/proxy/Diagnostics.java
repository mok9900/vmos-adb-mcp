package io.vmosbridge.proxy;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.*;
import org.json.*;
import java.util.Base64;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
final class Diagnostics {
 private static final AtomicBoolean busy = new AtomicBoolean();
 private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
     Thread t=new Thread(r,"proxy-check"); t.setDaemon(true); return t;
 });
 private static final String IP_SERVICE="api.ipify.org";
 static JSONObject test(JSONObject cfg,String type)throws Exception{
  if(!type.equals(cfg.getString("type")))return fault("PROFILE_PROTOCOL_MISMATCH");
  return limited(cfg,type,false);
 }
 static JSONObject compare(JSONObject cfg)throws Exception{
  return limited(cfg,cfg.getString("type"),true);
 }
 private static JSONObject fault(String reason)throws Exception{
  return new JSONObject().put("ok",false).put("failed_stage","CHECK").put("error",reason);
 }
 private static JSONObject limited(JSONObject cfg,String type,boolean compare)throws Exception{
  if(!busy.compareAndSet(false,true))return fault("PROBE_BUSY");
  Socket baseline=new Socket(Proxy.NO_PROXY), tunnel=new Socket(Proxy.NO_PROXY);
  Future<JSONObject> job=worker.submit(()->{
   try(Socket a=baseline;Socket b=tunnel){
    if(!compare)return probe(cfg,type,false,b,"example.com",false);
    JSONObject direct=probe(cfg,type,true,a,IP_SERVICE,true);
    if(b.isClosed())return fault("DEADLINE");
    JSONObject via=probe(cfg,type,false,b,IP_SERVICE,true);
    boolean ok=direct.optBoolean("ok")&&via.optBoolean("ok");
    return new JSONObject().put("ok",ok).put("baseline",direct).put("explicit_proxy",via)
       .put("comparison",!ok?"incomplete":direct.getString("ip").equals(via.getString("ip"))?"same_exit":"different_exit")
       .put("target_app_verified",false);
   } finally {busy.set(false);}
  });
  try{return job.get(compare?25:15,TimeUnit.SECONDS);}
  catch(TimeoutException e){return fault("DEADLINE");}
  finally {baseline.close();tunnel.close();}
 }
 private static JSONObject probe(JSONObject cfg,String type,boolean direct,Socket s,String target,boolean ip)throws Exception{
  return probe(cfg,type,direct,s,target,ip,(SSLSocketFactory)SSLSocketFactory.getDefault());
 }
 // Test seam for a loopback TLS fixture. All production callers use the system trust store above.
 static JSONObject probe(JSONObject cfg,String type,boolean direct,Socket s,String target,boolean ip,SSLSocketFactory factory)throws Exception{
  JSONObject r=new JSONObject().put("ok",false).put("protocol",direct?"direct":type).put("auth_status","not_reached");
  String stage="DNS";long start=TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
  try{
   InetAddress address=null;
   for(InetAddress candidate:InetAddress.getAllByName(direct?target:cfg.getString("host"))){
     if(candidate instanceof Inet4Address){address=candidate;break;}
   }
   if(address==null)throw new UnknownHostException();
   r.put("dns",true);
   stage="TCP";s.connect(new InetSocketAddress(address,direct?443:cfg.getInt("port")),5000);s.setSoTimeout(5000);r.put("tcp",true);
   if(!direct){
   DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();
   String u=cfg.optString("user"),pw=cfg.optString("password");
   stage="PROTOCOL";
   if(type.equals("socks5")){
    out.write(u.isEmpty()?new byte[]{5,1,0}:new byte[]{5,1,2});out.flush();
    if(in.readUnsignedByte()!=5)throw new IOException();int method=in.readUnsignedByte();r.put("protocol_detected",true);
    stage="AUTH";r.put("auth_status","unverified");
    if(method==2&&!u.isEmpty()){
     byte[] ub=u.getBytes(StandardCharsets.UTF_8),pb=pw.getBytes(StandardCharsets.UTF_8);
     if(ub.length>255||pb.length>255)throw new IllegalArgumentException();
     out.write(1);out.write(ub.length);out.write(ub);out.write(pb.length);out.write(pb);out.flush();
     if(in.readUnsignedByte()!=1)throw new IOException();
     if(in.readUnsignedByte()!=0){r.put("auth_status","rejected");throw new IOException();}
     r.put("auth_status","credentials_verified");
    }else if(method==0&&u.isEmpty())r.put("auth_status","not_requested");
    else{if(method==255)r.put("auth_status","no_acceptable_method");throw new IOException();}
    r.put("auth",true);stage="CONNECT";
    byte[] host=target.getBytes(StandardCharsets.US_ASCII);out.write(new byte[]{5,1,0,3,(byte)host.length});out.write(host);out.write(new byte[]{1,(byte)187});out.flush();
    if(in.readUnsignedByte()!=5)throw new IOException();int code=in.readUnsignedByte();r.put("socks_reply",code);if(code!=0)throw new IOException();if(in.readUnsignedByte()!=0)throw new IOException();int at=in.readUnsignedByte();int n=at==1?4:at==4?16:at==3?in.readUnsignedByte():-1;if(n<0)throw new IOException();in.readFully(new byte[n+2]);
   }else if(type.equals("http")){
    String auth=u.isEmpty()?"":"Proxy-Authorization: Basic "+Base64.getEncoder().encodeToString((u+":"+pw).getBytes(StandardCharsets.UTF_8))+"\r\n";
    out.write(("CONNECT "+target+":443 HTTP/1.1\r\nHost: "+target+":443\r\n"+auth+"\r\n").getBytes(StandardCharsets.UTF_8));out.flush();
    int code=ProbeHttp.read(in).code;
    r.put("http_status",code).put("protocol_detected",true).put("auth_status","unverified");
    stage=code==407?"AUTH":"CONNECT";
    if(code==407)r.put("auth_status",u.isEmpty()?"required":"rejected_or_unsupported");
    if(code!=200)throw new IOException();
    r.put("auth",true).put("auth_status",u.isEmpty()?"not_required_for_connect":"credentials_sent_connect_accepted");
   }else throw new IllegalArgumentException();
   r.put("connect",true);
   }
   stage="TLS";
   SSLSocket ssl=(SSLSocket)factory.createSocket(s,target,443,true);
   SSLParameters params=ssl.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");ssl.setSSLParameters(params);ssl.setSoTimeout(5000);ssl.startHandshake();r.put("tls",true);
   stage="HTTPS";
   try(SSLSocket channel=ssl){
    String request=(ip?"GET /":"HEAD /")+" HTTP/1.1\r\nHost: "+target+"\r\nConnection: close\r\nCache-Control: no-cache\r\nAccept-Encoding: identity\r\n\r\n";
    channel.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));channel.getOutputStream().flush();
    DataInputStream response=new DataInputStream(channel.getInputStream());
    ProbeHttp.Header head=ProbeHttp.read(response);
    r.put("https_status",head.code);
    if(head.code!=200)throw new IOException("Unexpected status");
    if(ip){stage="IP";r.put("ip",ProbeHttp.ipv4(response,head));}
   }
   r.put("https",true).put("ok",true);
  }catch(Exception e){r.put("failed_stage",stage).put("error",e.getClass().getSimpleName());}
  return r.put("elapsed_ms",TimeUnit.NANOSECONDS.toMillis(System.nanoTime())-start).put("scope",direct?"network_app_baseline":"saved_proxy_socket");
 }
}