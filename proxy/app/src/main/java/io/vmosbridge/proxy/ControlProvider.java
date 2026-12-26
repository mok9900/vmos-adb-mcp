package io.vmosbridge.proxy;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.net.Uri;
import android.net.VpnService;
import android.os.*;
import org.json.*;
import java.util.*;

/** Only the installed MCP host UID may call this endpoint. No credentials leave this process. */
public final class ControlProvider extends ContentProvider {
 @Override public boolean onCreate(){return true;}
 private void authorize(){
  getContext().enforceCallingPermission("io.vmosbridge.proxy.permission.CONTROL","Signed VMOS Connect required");
  int uid=Binder.getCallingUid();
  String[] packages=getContext().getPackageManager().getPackagesForUid(uid);
  if(!Config.HOST.equals(getCallingPackage())||packages==null||packages.length!=1||!Config.HOST.equals(packages[0]))throw new SecurityException("MCP host only");
 }
 @Override public Bundle call(String method,String ignored,Bundle extras){
  authorize();
  long token=Binder.clearCallingIdentity();
  try{
   Bundle out=new Bundle(), args=extras==null?Bundle.EMPTY:extras;
   JSONObject result;
   if("external_ip".equals(method))result=IpShare.take(getContext());
   else if("diagnose".equals(method)){
    JSONObject cfg=Config.load(getContext());
    result=cfg==null?error("CONFIGURE_PROXY_IN_APP_FIRST"):Diagnostics.test(cfg,args.getString("type",cfg.getString("type")));
   }else result=handle(method,args);
   out.putString("json",result.toString());return out;
  }
  catch(Exception e){Bundle out=new Bundle();out.putString("json",error(e instanceof IllegalArgumentException?"INVALID_ARGUMENT":"CONTROL_FAILED").toString());return out;}
  finally{Binder.restoreCallingIdentity(token);}
 }
 private static JSONObject error(String code){try{return new JSONObject().put("ok",false).put("error",code);}catch(Exception e){throw new IllegalStateException(e);}}
 private boolean eligible(String pkg){
  if(pkg==null||Config.excluded(pkg)||!pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))return false;
  PackageManager pm=getContext().getPackageManager();
  try{ApplicationInfo a=pm.getApplicationInfo(pkg,0);if(pm.getLaunchIntentForPackage(pkg)==null)return false;String[] same=pm.getPackagesForUid(a.uid);if(same==null||same.length!=1||!pkg.equals(same[0]))return false;
   for(String p:Set.of(Config.HOST,Config.DIAG,Config.SELF)){try{if(pm.getApplicationInfo(p,0).uid==a.uid)return false;}catch(PackageManager.NameNotFoundException ignored){}}
   return true;
  }catch(PackageManager.NameNotFoundException e){return false;}
 }
 private JSONObject status(JSONObject cfg)throws Exception{
  Context c=getContext();var prefs=c.getSharedPreferences("state",0);
  boolean live=ProxyService.isRunning();
  return new JSONObject().put("ok",true).put("configured",cfg!=null).put("vpn_permission_granted",VpnService.prepare(c)==null)
    .put("selected",cfg==null?new JSONArray():cfg.getJSONArray("apps"))
    .put("active_apps",live?new JSONArray(prefs.getString("active_apps","[]")):new JSONArray())
    .put("desired_enabled",prefs.getBoolean("desired",false)).put("running",live)
    .put("generation",IpShare.generation()).put("tun_established",live)
    .put("target_app_verified",false)
    .put("effective_scope",!live?"off":ProxyService.isWholeApplied()?"local_whole_profile_ipv4":"selected_apps")
    .put("scope",ProxyService.isWholeProfileBusy()?"local_whole_profile_ipv4":"selected_apps")
    .put("status",live?prefs.getString("status","starting"):prefs.getString("status","stopped"))
    .put("protected",new JSONArray(Arrays.asList(Config.HOST,Config.DIAG,Config.SELF)));
 }
 private synchronized JSONObject handle(String method,Bundle b)throws Exception{
  Context c=getContext();JSONObject cfg=Config.load(c);
  if(method.equals("status"))return status(cfg);

  if(method.equals("apps")){
   JSONObject state=status(cfg);Set<String> selected=new HashSet<>(),active=new HashSet<>();
   JSONArray sel=state.getJSONArray("selected"),act=state.getJSONArray("active_apps");
   for(int i=0;i<sel.length();i++)selected.add(sel.getString(i));for(int i=0;i<act.length();i++)active.add(act.getString(i));
   JSONArray list=new JSONArray();PackageManager pm=c.getPackageManager();
   for(ApplicationInfo a:pm.getInstalledApplications(0)){
    if(!Config.excluded(a.packageName)&&!eligible(a.packageName))continue;
    list.put(new JSONObject().put("package",a.packageName).put("label",pm.getApplicationLabel(a)).put("protected",Config.excluded(a.packageName)).put("selected",selected.contains(a.packageName)).put("active",ProxyService.isWholeApplied()&&!Config.excluded(a.packageName)?JSONObject.NULL:active.contains(a.packageName))
      .put("route_evidence","unverified"));
   }return state.put("apps",list);
  }
  if(!method.equals("set_app")&&!method.equals("set_enabled"))return error("UNKNOWN_ACTION");
  if(!b.containsKey("enabled"))return error("ENABLED_REQUIRED");
  boolean enable=b.getBoolean("enabled");
  if(ProxyService.isWholeProfileBusy()&&(method.equals("set_app")||enable))
   return error("LOCAL_WHOLE_PROFILE_ACTIVE");
  if(method.equals("set_app")&&!eligible(b.getString("package")))return error("APP_NOT_ELIGIBLE_OR_PROTECTED");
  if(cfg==null)return error("CONFIGURE_PROXY_IN_APP_FIRST");
  if(method.equals("set_app")){
   String pkg=b.getString("package");if(!eligible(pkg))return error("APP_NOT_ELIGIBLE_OR_PROTECTED");
   LinkedHashSet<String> selected=new LinkedHashSet<>();JSONArray a=cfg.getJSONArray("apps");for(int i=0;i<a.length();i++)selected.add(a.getString(i));
   boolean changed=enable?selected.add(pkg):selected.remove(pkg);
   boolean desired=c.getSharedPreferences("state",0).getBoolean("desired",false);
   // Adding an app requests routing now; removing the last app stops the VPN.
   boolean start=!selected.isEmpty()&&(enable||desired||ProxyService.isRunning());
   if(start&&VpnService.prepare(c)!=null)return status(cfg).put("ok",false).put("error","VPN_USER_APPROVAL_REQUIRED");
   if(changed){cfg.put("apps",new JSONArray(selected));Config.save(c,cfg);}
   ProxyService.request(c,start);return status(cfg).put("accepted",true).put("pending",true);
  }
  if(enable&&cfg.getJSONArray("apps").length()==0)return error("SELECT_APPS_FIRST");
  if(enable&&VpnService.prepare(c)!=null)return status(cfg).put("ok",false).put("error","VPN_USER_APPROVAL_REQUIRED");
  ProxyService.request(c,enable);return status(cfg).put("accepted",true).put("pending",true);
 }
 @Override public Cursor query(Uri u,String[] p,String s,String[] a,String sort){throw new UnsupportedOperationException();}
 @Override public String getType(Uri u){return null;}
 @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
 @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
 @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
