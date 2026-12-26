package io.vmosbridge.host;

import android.content.Context;
import android.os.SystemClock;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import org.json.JSONObject;

final class DeviceReads {
    static final String[] LOCAL_COMMANDS={"id","uptime","wm size","df /data","free","ip route",
        "getprop ro.build.version.release","getprop ro.product.model","getprop ro.build.version.sdk"};
    static boolean allowed(String command){
        return Set.of(LOCAL_COMMANDS).contains(command) ||
            Set.of("df","ip addr","pm list packages","dumpsys connectivity").contains(command);
    }
    static String read(LocalAdb adb,String command)throws Exception{
        if(!allowed(command))throw new IllegalArgumentException("Unsupported diagnostic");
        return LogSanitizer.sanitize(new String(adb.readService("shell:"+command,65536),StandardCharsets.UTF_8).trim());
    }
    static String logs(LocalAdb adb,String source,String level,int count,String term)throws Exception{
        if(!Set.of("connect","network","errors").contains(source)||
           !Set.of("I","W","E").contains(level)||term.length()>64||
           ("errors".equals(source)&&!"E".equals(level)))throw new IllegalArgumentException();
        String filters="errors".equals(source)?"'*:E'":
            ("connect".equals(source)?"VmosHost":"VmosProxy")+":"+level+" '*:S'";
        String command="shell:logcat -d -t "+Math.min(200,Math.max(1,count))+" "+filters;
        String sanitized=LogSanitizer.sanitize(new String(adb.readService(command,65536),StandardCharsets.UTF_8));
        if(term.isEmpty())return sanitized.trim();
        StringBuilder selected=new StringBuilder();
        for(String s:sanitized.split("\\r?\\n")){
            if(s.toLowerCase(Locale.ROOT).contains(term.toLowerCase(Locale.ROOT)))selected.append(s).append('\n');
        }
        return selected.toString().trim();
    }
    static JSONObject health(Context c)throws Exception{
        var prefs=c.getSharedPreferences("host",0);
        boolean enabled=prefs.getBoolean("enabled",false);
        long heartbeat=prefs.getLong("status_time",0);
        long age=System.currentTimeMillis()-heartbeat;
        boolean fresh=heartbeat>0&&age>=0&&age<=90000;
        String raw=prefs.getString("status","STOPPED");
        String state=!enabled?"disabled":!fresh?"stale":
            "NATIVE_TUNNEL_READY".equals(raw)?"ready":raw.contains("RETRY")?"retrying":"not_ready";
        long adbAt=LocalAdb.lastReadElapsed;
        long since=SystemClock.elapsedRealtime()-adbAt;
        return new JSONObject().put("ok",true).put("scope","local_observations")
            .put("source_build",c.getString(R.string.vmos_source_build))
            .put("tunnel",state).put("heartbeat_age_ms",heartbeat>0&&age>=0?age:JSONObject.NULL)
            .put("adb_last_read_ms",adbAt>0&&since>=0?since:JSONObject.NULL)
            .put("adb",adbAt>0&&since>=0&&since<=30000?"recent_read":"unknown")
            .put("retry_count",prefs.getInt("retry_count",0));
    }
}