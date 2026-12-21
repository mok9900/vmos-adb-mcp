package io.vmosbridge.proxy;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.*;
import org.json.*;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
final class Diagnostics {
 static JSONObject test(JSONObject cfg,String type)throws Exception{
  JSONObject r=new JSONObject().put("ok",false).put("protocol",type).put("auth_status","not_reached");
  String stage="DNS";long start=TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
  try(Socket s=new Socket()){
   InetAddress address=InetAddress.getByName(cfg.getString("host"));r.put("dns",true);
   stage="TCP";s.connect(new InetSocketAddress(address,cfg.getInt("port")),5000);s.setSoTimeout(5000);r.put("tcp",true);
   DataInputStream in=new DataInputStream(s.getInputStream());OutputStream out=s.getOutputStream();
   String u=cfg.optString("user"),pw=cfg.optString("password"),target="example.com";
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
    ByteArrayOutputStream header=new ByteArrayOutputStream();int b;while(header.size()<16384&&(b=in.read())!=-1){header.write(b);if(header.toString("US-ASCII").endsWith("\r\n\r\n"))break;}
    String head=header.toString("US-ASCII");if(!head.endsWith("\r\n\r\n"))throw new IOException();
    String line=head.split("\r\n")[0];if(!line.matches("HTTP/1\\.[01] [0-9]{3}.*"))throw new IOException();int code=Integer.parseInt(line.substring(9,12));r.put("http_status",code).put("protocol_detected",true).put("auth_status","unverified");
    stage=code==407?"AUTH":"CONNECT";
    if(code==407)r.put("auth_status",u.isEmpty()?"required":"rejected_or_unsupported");
    if(code!=200)throw new IOException();
    r.put("auth",true).put("auth_status",u.isEmpty()?"not_required_for_connect":"credentials_sent_connect_accepted");
   }else throw new IllegalArgumentException();
   r.put("connect",true);stage="TLS";
   SSLSocket ssl=(SSLSocket)((SSLSocketFactory)SSLSocketFactory.getDefault()).createSocket(s,target,443,true);
   SSLParameters params=ssl.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");ssl.setSSLParameters(params);ssl.setSoTimeout(5000);ssl.startHandshake();r.put("tls",true);
   stage="HTTPS";ssl.getOutputStream().write(("HEAD / HTTP/1.1\r\nHost: "+target+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));ssl.getOutputStream().flush();
   String response=new BufferedReader(new InputStreamReader(ssl.getInputStream(),StandardCharsets.US_ASCII)).readLine();if(response==null||!response.startsWith("HTTP/"))throw new IOException();ssl.close();r.put("https",true).put("ok",true);
  }catch(Exception e){r.put("failed_stage",stage).put("error",e.getClass().getSimpleName());}
  return r.put("elapsed_ms",TimeUnit.NANOSECONDS.toMillis(System.nanoTime())-start).put("scope","direct proxy handshake; not per-app VPN verification");
 }
}