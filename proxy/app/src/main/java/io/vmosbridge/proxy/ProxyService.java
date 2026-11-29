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
 private static volatile ProxyService instance;
 private volatile boolean destroyed, cancelRun, engineEntered;
 private volatile boolean active;
 private volatile ParcelFileDescriptor tun;
 private Thread worker;
 private final Handler main=new Handler(Looper.getMainLooper());
 private static final String CHANNEL="proxy";
 private boolean restart;
 static boolean isRunning(){ProxyService x=instance;return x!=null&&x.active&&!x.destroyed;}
 static void request(Context c,boolean start){
  c.getSharedPreferences("state",0).edit().putBoolean("desired",start).apply();
  new Handler(Looper.getMainLooper()).post(()->{
   ProxyService x=instance;
   if(start||x!=null)c.startForegroundService(new Intent(c,ProxyService.class).setAction(start?"APPLY":"STOP"));
  });
 }
 private void state(String code){getSharedPreferences("state",0).edit().putString("status",code).apply();getSystemService(NotificationManager.class).notify(71,note(code));android.util.Log.i("VmosProxy",code);}
 private Notification note(String s){
  PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
  return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload).setContentTitle("VMOS 프록시 관리자").setContentText(s).setContentIntent(open).setOngoing(true).build();
 }
 @Override public void onCreate(){super.onCreate();instance=this;getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"프록시 연결",NotificationManager.IMPORTANCE_LOW));}
 @Override public int onStartCommand(Intent i,int flags,int id){
  startForeground(71,note("연결 준비 중"));
  restart=i!=null&&!"STOP".equals(i.getAction())&&getSharedPreferences("state",0).getBoolean("desired",false);
  if(worker!=null){cancelRun=true;main.removeCallbacks(cancelEngine);main.post(cancelEngine);}
  else if(restart)begin();else stopSelf();
  return START_NOT_STICKY;
 }
 private final Runnable cancelEngine=new Runnable(){public void run(){
  if(destroyed||worker==null||!cancelRun)return;
  if(engineEntered)try{Tun2proxy.stop();}catch(Throwable ignored){}
  main.postDelayed(this,350);
 }};
 private void begin(){
  restart=false;cancelRun=false;active=false;state("연결 준비 중");
  worker=new Thread(this::run,"proxy-engine");worker.start();
 }
 private void run(){
  String terminal="연결 중지됨";
  try{
   JSONObject cfg=Config.load(this);if(cfg==null||VpnService.prepare(this)!=null)throw new IllegalStateException("VPN permission required");
   PackageManager pm=getPackageManager();Set<Integer> protectedUids=new HashSet<>();
   for(String p:Set.of(Config.SELF,Config.HOST,Config.DIAG)){try{protectedUids.add(pm.getApplicationInfo(p,0).uid);}catch(PackageManager.NameNotFoundException ignored){}}
   JSONArray apps=cfg.getJSONArray("apps"), applied=new JSONArray();
   Builder b=new Builder().setSession("VMOS 앱별 프록시").setMtu(1500).addAddress("10.77.0.2",32).addRoute("0.0.0.0",0).addDnsServer("8.8.8.8").setBlocking(true);
   for(int k=0;k<apps.length();k++){String pkg=apps.getString(k);if(Config.excluded(pkg))continue;try{int uid=pm.getApplicationInfo(pkg,0).uid;String[] same=pm.getPackagesForUid(uid);if(protectedUids.contains(uid)||same==null||same.length!=1||!pkg.equals(same[0]))continue;b.addAllowedApplication(pkg);applied.put(pkg);}catch(PackageManager.NameNotFoundException ignored){}}
   if(applied.length()==0)throw new IllegalArgumentException("No eligible app");
   String ip=null;for(InetAddress a:InetAddress.getAllByName(cfg.getString("host")))if(a instanceof Inet4Address){ip=a.getHostAddress();break;}
   if(ip==null)throw new java.io.IOException("IPv4 upstream required");
   String auth=cfg.optString("user").isEmpty()?"":Config.encode(cfg.optString("user"))+":"+Config.encode(cfg.optString("password"))+"@";
   String url=cfg.getString("type")+"://"+auth+ip+":"+cfg.getInt("port");
   if(cancelRun||destroyed)return;
   tun=b.establish();if(tun==null)throw new IllegalStateException("VPN permission unavailable");
   if(cancelRun||destroyed)return;
   getSharedPreferences("state",0).edit().putString("active_apps",applied.toString()).apply();
   active=true;state("VPN 적용 중 · 프록시 통신 별도 확인 필요");
   engineEntered=true;
   if(!cancelRun&&!destroyed){int rc=Tun2proxy.run("tun2proxy --tun-fd "+tun.getFd()+" --close-fd-on-drop false --proxy "+url+" --dns virtual --verbosity off --mtu 1500",(char)1500);terminal="프록시 엔진 종료 · 코드 "+rc;}
  }catch(Throwable e){terminal="연결 오류 · "+e.getClass().getSimpleName();}
  finally{
   engineEntered=false;active=false;closeTun();
   getSharedPreferences("state",0).edit().putString("active_apps","[]").apply();
   final String result=terminal;
   main.post(()->{worker=null;main.removeCallbacks(cancelEngine);if(destroyed)return;if(restart){begin();}else{getSharedPreferences("state",0).edit().putBoolean("desired",false).apply();state(cancelRun?"연결 중지됨":result);stopSelf();}});
  }
 }
 private synchronized void closeTun(){ParcelFileDescriptor fd=tun;tun=null;if(fd!=null)try{fd.close();}catch(Exception ignored){}}
 @Override public void onRevoke(){getSharedPreferences("state",0).edit().putBoolean("desired",false).apply();stopSelf();super.onRevoke();}
 @Override public void onDestroy(){destroyed=true;cancelRun=true;active=false;main.removeCallbacks(cancelEngine);try{Tun2proxy.stop();}catch(Throwable ignored){}closeTun();getSharedPreferences("state",0).edit().putString("active_apps","[]").putBoolean("desired",false).apply();if(instance==this)instance=null;stopForeground(true);super.onDestroy();}
}
