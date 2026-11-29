package io.vmosbridge.proxy;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.*;
import android.os.*;
import java.net.*;
import java.util.*;
import org.json.*;
import com.github.shadowsocks.bg.Tun2proxy;

public final class ProxyService extends VpnService {
 private volatile boolean stopping;
 private volatile ParcelFileDescriptor tun;
 private Thread worker;
 private static final String CHANNEL="proxy";
 private void state(String code){getSharedPreferences("state",0).edit().putString("status",code).apply();getSystemService(NotificationManager.class).notify(71,note(code));android.util.Log.i("VmosProxy",code);}
 private Notification note(String s){
  PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle("VMOS 프록시 관리자").setContentText(s).setContentIntent(open).setOngoing(true).build();
 }
 @Override public void onCreate(){super.onCreate();getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"프록시 연결",NotificationManager.IMPORTANCE_LOW));}
 @Override public synchronized int onStartCommand(Intent i,int flags,int id){
  startForeground(71,note("연결 준비 중"));
  if(worker!=null&&worker.isAlive())return START_NOT_STICKY;
  stopping=false;worker=new Thread(this::run,"proxy-engine");worker.start();return START_NOT_STICKY;
 }
 private void run(){
  try{
   JSONObject cfg=Config.load(this);if(cfg==null)throw new IllegalArgumentException();
   // The VPN app itself and MCP packages must never share a selected UID.
   PackageManager pm=getPackageManager();Set<Integer> protectedUids=new HashSet<>();
   for(String p:Set.of(Config.SELF,Config.HOST,Config.DIAG)){try{protectedUids.add(pm.getApplicationInfo(p,0).uid);}catch(PackageManager.NameNotFoundException ignored){}}
   JSONArray apps=cfg.getJSONArray("apps");
   Builder b=new Builder().setSession("VMOS 앱별 프록시").setMtu(1500).addAddress("10.77.0.2",32).addRoute("0.0.0.0",0).addDnsServer("8.8.8.8").setBlocking(true);
   int count=0;for(int k=0;k<apps.length();k++){String pkg=apps.getString(k);if(Config.excluded(pkg))continue;try{if(protectedUids.contains(pm.getApplicationInfo(pkg,0).uid))continue;b.addAllowedApplication(pkg);count++;}catch(PackageManager.NameNotFoundException ignored){}}
   if(count==0)throw new IllegalArgumentException("No eligible app");
   // Resolve upstream on the unselected service's network before starting the TUN.
   String ip=null;for(InetAddress a:InetAddress.getAllByName(cfg.getString("host")))if(a instanceof Inet4Address){ip=a.getHostAddress();break;}
   if(ip==null)throw new java.io.IOException("IPv4 upstream required");
   String auth=cfg.optString("user").isEmpty()?"":Config.encode(cfg.optString("user"))+":"+Config.encode(cfg.optString("password"))+"@";
   String url=cfg.getString("type")+"://"+auth+ip+":"+cfg.getInt("port");
   if(stopping)return;
   tun=b.establish();if(tun==null)throw new IllegalStateException("VPN permission unavailable");
   if(stopping)return;
   state("VPN 적용 중 · 실제 프록시 통신 확인 필요");
   // No IPv6 family is enabled: Android blocks IPv6 rather than bypassing it.
   int rc=Tun2proxy.run("tun2proxy --tun-fd "+tun.getFd()+" --close-fd-on-drop false --proxy "+url+" --dns virtual --verbosity off --mtu 1500",(char)1500);
   if(!stopping)state("프록시 엔진 종료 · 코드 "+rc);
  }catch(Throwable e){if(!stopping)state("연결 오류 · "+e.getClass().getSimpleName());}
  finally{closeTun();if(!stopping)stopSelf();}
 }
 private synchronized void closeTun(){ParcelFileDescriptor fd=tun;tun=null;if(fd!=null)try{fd.close();}catch(Exception ignored){}}
 @Override public void onRevoke(){stopSelf();super.onRevoke();}
 @Override public void onDestroy(){stopping=true;try{Tun2proxy.stop();}catch(Throwable ignored){}closeTun();getSharedPreferences("state",0).edit().putString("status","연결 중지됨").apply();stopForeground(true);super.onDestroy();}
}
