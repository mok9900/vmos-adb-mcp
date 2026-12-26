package io.vmosbridge.proxy;
import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.security.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;
import java.util.*;

final class Config {
 static final String HOST="io.vmosbridge.host";
 static final String DIAG="io.vmosbridge.nativeapp";
 static final String SELF="io.vmosbridge.proxy";
 static boolean excluded(String pkg){return Set.of(HOST,DIAG,SELF).contains(pkg);}
 static final String KEY="vmos-proxy-v1";
 static javax.crypto.SecretKey key()throws Exception{
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  if(ks.containsAlias(KEY))return (javax.crypto.SecretKey)ks.getKey(KEY,null);
  KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
  g.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());return g.generateKey();
 }
 static synchronized void save(Context c,JSONObject j)throws Exception{
  validate(j);Cipher x=Cipher.getInstance("AES/GCM/NoPadding");x.init(Cipher.ENCRYPT_MODE,key());
  JSONObject enc=new JSONObject().put("iv",Base64.encodeToString(x.getIV(),2)).put("data",Base64.encodeToString(x.doFinal(j.toString().getBytes(StandardCharsets.UTF_8)),2));
  if(!c.getSharedPreferences("secure",0).edit().putString("config",enc.toString()).commit())throw new java.io.IOException("Save failed");
  IpShare.invalidate();
 }
 static synchronized JSONObject load(Context c)throws Exception{
  String raw=c.getSharedPreferences("secure",0).getString("config",null);if(raw==null)return null;
  JSONObject e=new JSONObject(raw);Cipher x=Cipher.getInstance("AES/GCM/NoPadding");x.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(e.getString("iv"),2)));
  JSONObject j=new JSONObject(new String(x.doFinal(Base64.decode(e.getString("data"),2)),StandardCharsets.UTF_8));validate(j);return j;
 }
 static void validate(JSONObject j)throws Exception{
  if(!Set.of("socks5","http").contains(j.getString("type")))throw new IllegalArgumentException();
  String h=j.getString("host");if(!h.matches("[A-Za-z0-9][A-Za-z0-9.-]{0,252}")||h.endsWith("."))throw new IllegalArgumentException();
  int port=j.getInt("port");if(port<1||port>65535)throw new IllegalArgumentException();
  String u=j.optString("user"), pw=j.optString("password");
  if(u.getBytes(StandardCharsets.UTF_8).length>255||pw.getBytes(StandardCharsets.UTF_8).length>255||u.isEmpty()&&!pw.isEmpty())throw new IllegalArgumentException();
  JSONArray a=j.getJSONArray("apps");if(a.length()>500)throw new IllegalArgumentException();
  for(int i=0;i<a.length();i++){String pkg=a.getString(i);if(excluded(pkg)||!pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))throw new IllegalArgumentException();}
 }
 static String encode(String s){StringBuilder b=new StringBuilder();for(byte v:s.getBytes(StandardCharsets.UTF_8)){int n=v&255;if(n>=65&&n<=90||n>=97&&n<=122||n>=48&&n<=57||n==45||n==46||n==95||n==126)b.append((char)n);else b.append(String.format(Locale.ROOT,"%%%02X",n));}return b.toString();}
}
