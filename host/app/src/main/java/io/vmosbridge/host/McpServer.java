package io.vmosbridge.host;

import android.content.Context;
import android.util.Base64;
import android.util.Log;
import fi.iki.elonen.NanoHTTPD;
import org.json.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.io.*;

final class McpServer extends NanoHTTPD {
    private final Context context;
    private final String path;
    private final int adbPort;
    private final Object lock=new Object();
    private static final String SCREEN_UI="ui://vmos/screenshot.html";
    private static final String SCREEN_MIME="text/html;profile=mcp-app";
    private static final String IME="io.vmosbridge.host/.HostIme";

    McpServer(Context context,int adbPort)throws IOException {
        super("127.0.0.1",0);
        this.context=context.getApplicationContext(); this.adbPort=adbPort;
        try { ReadJobs.get(this.context).resume(this::readRecipe); }
        catch (RuntimeException unavailable) { Log.w("VmosHost","READ_JOURNAL_UNAVAILABLE"); }
        byte[] secret=new byte[32];new SecureRandom().nextBytes(secret);
        this.path="/"+Base64.encodeToString(secret,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING)+"/mcp";
    }
    String url(){return "http://127.0.0.1:"+getListeningPort()+path;}

    @Override public Response serve(IHTTPSession s) {
        if(!path.equals(s.getUri()))return newFixedLengthResponse(Response.Status.NOT_FOUND,MIME_PLAINTEXT,"Not found");
        String origin=s.getHeaders().get("origin");
        if(origin!=null&&!origin.equals("http://127.0.0.1:"+getListeningPort()))
            return newFixedLengthResponse(Response.Status.FORBIDDEN,MIME_PLAINTEXT,"Invalid origin");
        if(s.getMethod()!=Method.POST)return newFixedLengthResponse(Response.Status.METHOD_NOT_ALLOWED,MIME_PLAINTEXT,"POST required");
        try {
            String len=s.getHeaders().get("content-length");
            if(len==null||Long.parseLong(len)>262144)return newFixedLengthResponse(Response.Status.BAD_REQUEST,MIME_PLAINTEXT,"Invalid request size");
            int length=Integer.parseInt(len);
            if(length<=0)return newFixedLengthResponse(Response.Status.BAD_REQUEST,MIME_PLAINTEXT,"Empty body");
            byte[] data=new byte[length];new DataInputStream(s.getInputStream()).readFully(data);
            JSONObject req=new JSONObject(new String(data,StandardCharsets.UTF_8));
            if(!req.has("id"))return newFixedLengthResponse(Response.Status.ACCEPTED,MIME_PLAINTEXT,"");
            Object id=req.get("id");
            try{
                String method=req.getString("method");
                JSONObject p=req.optJSONObject("params");if(p==null)p=new JSONObject();
                JSONObject result;
                switch(method){
                    case "initialize":
                        String ver=p.optString("protocolVersion","2025-03-26");
                        if(!Set.of("2025-03-26","2025-06-18","2025-11-25").contains(ver))ver="2025-06-18";
                        result=new JSONObject().put("protocolVersion",ver).put("capabilities",new JSONObject().put("tools",new JSONObject()).put("resources",new JSONObject())).put("serverInfo",new JSONObject().put("name","VMOS Native MCP").put("version","0.7.0"));break;
                    case "ping":result=new JSONObject();break;
                    case "tools/list":result=new JSONObject().put("tools",tools());break;
                    case "resources/list":result=new JSONObject().put("resources",new JSONArray().put(screenResource()));break;
                    case "resources/templates/list":result=new JSONObject().put("resourceTemplates",new JSONArray());break;
                    case "resources/read":
                        if(!SCREEN_UI.equals(p.optString("uri")))return json(new JSONObject().put("jsonrpc","2.0").put("id",id).put("error",new JSONObject().put("code",-32002).put("message","Resource not found")));
                        result=new JSONObject().put("contents",new JSONArray().put(screenResource().put("text",screenHtml())));break;
                    case "tools/call":
                        JSONObject args=p.optJSONObject("arguments");if(args==null)args=new JSONObject();
                        try{result=call(p.getString("name"),args);}catch(Exception e){Log.i("VmosHost","MCP_TOOL_ERROR_"+e.getClass().getSimpleName()+" at "+(e.getStackTrace().length>0?e.getStackTrace()[0].getMethodName()+":"+e.getStackTrace()[0].getLineNumber():"unknown"));result=new JSONObject().put("isError",true).put("content",new JSONArray().put(new JSONObject().put("type","text").put("text","Tool failed: "+e.getClass().getSimpleName())));}break;
                    default:return json(new JSONObject().put("jsonrpc","2.0").put("id",id).put("error",new JSONObject().put("code",-32601).put("message","Method not found")));
                }
                return json(new JSONObject().put("jsonrpc","2.0").put("id",id).put("result",result));
            }catch(Exception e){return json(new JSONObject().put("jsonrpc","2.0").put("id",id).put("error",new JSONObject().put("code",-32602).put("message","Invalid request")));}
        }catch(Exception e){Log.i("VmosHost","MCP_REQUEST_ERROR_"+e.getClass().getSimpleName());return newFixedLengthResponse(Response.Status.BAD_REQUEST,MIME_PLAINTEXT,"Invalid JSON");}
    }
    private Response json(JSONObject obj){Response r=newFixedLengthResponse(Response.Status.OK,"application/json",obj.toString());r.addHeader("Cache-Control","no-store");return r;}
    private static JSONObject tool(String name,String description,String... props)throws JSONException{
        JSONObject schema=new JSONObject().put("type","object").put("additionalProperties",false), properties=new JSONObject();JSONArray required=new JSONArray();
        for(int i=0;i<props.length;i+=2){properties.put(props[i],new JSONObject().put("type",props[i+1]));if(!Set.of("duration_ms","offset","length").contains(props[i]))required.put(props[i]);}
        schema.put("properties",properties).put("required",required);
        return new JSONObject().put("name",name).put("description",description).put("inputSchema",schema);
    }
    private JSONArray tools()throws JSONException{
        return new JSONArray()
            .put(tool("device_info","Read this VMOS Android device information."))
            .put(tool("capabilities_read","List tools declared by this running Connect server and its build. Client visibility can differ."))
            .put(tool("session_health","Read tunnel heartbeat and age of last successful ADB read; never reconnects."))
            .put(tool("job_submit","Queue one local read. recipe is health, identity or route_summary. Use an opaque 12-64 character key, reused only for the same request.","key","string","recipe","string"))
            .put(tool("job_read","Read phase and local result by read job UUID. Results retained up to 24 hours.","job","string"))
            .put(tool("job_cancel","Cancel a queued read or discard a running result. Terminal jobs are unchanged.","job","string"))
            .put(tool("package_identity","Read version and public signing fingerprints for VMOS Connect and VMOS Network only; no ADB or user data."))
            .put(screenTool())
            .put(tool("tap","Tap screen coordinates.","x","integer","y","integer"))
            .put(tool("swipe","Swipe screen coordinates with duration in ms.","x1","integer","y1","integer","x2","integer","y2","integer","duration_ms","integer"))
            .put(tool("input_text","Type ASCII or Unicode (Korean) into a focused field; Unicode requires the MCP keyboard.","value","string"))
            .put(tool("navigation","Send HOME, BACK, ENTER, APP_SWITCH or ESCAPE.","key","string"))
            .put(tool("list_apps","List third-party app package names."))
            .put(tool("launch_app","Launch an installed app by package name.","package","string"))
            .put(tool("ui_dump","Read current Android UI hierarchy."))
            .put(tool("reconnect","Check local Android ADB; open it only if disconnected. Does not restart the tunnel."))
            .put(tool("keyboard_status","Inspect current keyboard selection."))
            .put(tool("keyboard_select","Enable MCP keyboard or restore previous keyboard, only with user approval.","mode","string","confirm","boolean"))
            .put(tool("list_files","List private transfer staging files."))
            .put(tool("push_file","Upload base64 chunk up to 96 KiB, sequential offset, no overwrite.","name","string","data_b64","string","offset","integer"))
            .put(tool("pull_file","Read base64 chunk from staged file.","name","string","offset","integer","length","integer"))
            .put(tool("file_sha256","Read staged file SHA-256.","name","string"))
            .put(tool("publish_file","Copy a staged file to Download/VMOS-MCP without overwriting.","name","string"))
            .put(tool("import_file","Copy a file from Download/VMOS-MCP into staging.","name","string"))
            .put(tool("install_apk","Install a user-approved staged APK after SHA-256 verification.","name","string","sha256","string","confirm","boolean"))
            .put(tool("adb_shell","Run an approved exact diagnostic such as id, uptime, wm size, df /data, free or ip route. No shell expressions.","command","string","confirm","boolean"))
            .put(tool("logcat","Read recent Android error logs.","lines","integer"))
            .put(tool("logcat_search","Search sanitized VMOS app logs by literal term. source connect or network. level I, W or E. Up to 200 recent lines.","source","string","level","string","lines","integer","term","string"))
            .put(tool("proxy_get_external_ip","Consume the owner's one-time IP share from Network within 30 seconds. Compares a baseline and saved proxy socket only. Does not initiate traffic."))
            .put(tool("tcp_test","Test TCP connection from the protected host app.","host","string","port","integer"))
            .put(tool("socks5_test","Test saved proxy profile using SOCKS5 without returning credentials."))
            .put(tool("http_proxy_test","Test saved proxy profile using HTTP CONNECT without returning credentials."))
            .put(tool("proxy_diagnose","Test saved proxy DNS, TCP, protocol and HTTPS connectivity."))
            .put(tool("proxy_status","Read proxy manager status, selected and currently routed apps. Never returns credentials."))
            .put(tool("proxy_list_apps","List installed eligible apps and their proxy selection and routing status."))
            .put(tool("proxy_set_app","Enable or disable proxy routing for one installed package using the saved proxy profile. May require Android VPN approval. Protected MCP apps cannot be selected.","package","string","enabled","boolean"))
            .put(tool("proxy_set_enabled","Start or stop proxy routing for the saved app selection. Does not bypass Android VPN approval.","enabled","boolean"));
    }
    private JSONObject readRecipe(String recipe)throws Exception{
        switch(recipe){
            case "health":return DeviceReads.health(context);
            case "identity":return PackageIdentity.all(context).put("ok",true);
            case "route_summary":{
                JSONObject response=proxyControl("proxy_status",new JSONObject());
                if(response.optBoolean("isError"))return ReadJobs.error("STATUS_UNAVAILABLE");
                JSONObject status=response.getJSONObject("structuredContent");
                return new JSONObject().put("ok",true).put("configured",status.getBoolean("configured"))
                    .put("tun_established",status.getBoolean("tun_established"))
                    .put("effective_scope",status.getString("effective_scope"))
                    .put("target_app_verified",false).put("generation",status.getLong("generation"));
            }
            default:throw new IllegalArgumentException();
        }
    }
    private JSONObject capabilities()throws Exception{
        JSONArray all=tools(), names=new JSONArray();
        for(int k=0;k<all.length();k++)names.put(all.getJSONObject(k).getString("name"));
        return new JSONObject().put("ok",true).put("tools",names).put("count",names.length())
            .put("source_build",context.getString(R.string.vmos_source_build))
            .put("scope","server_declarations").put("client_visibility","unknown");
    }
    private JSONObject call(String name,JSONObject a)throws Exception{
        switch(name){
            case "package_identity":return text(PackageIdentity.all(context).toString());
            case "capabilities_read":return structured(capabilities());
            case "session_health":return structured(DeviceReads.health(context));
            case "job_submit":return structured(ReadJobs.get(context).submit(a.getString("key"),a.getString("recipe"),this::readRecipe));
            case "job_read":
            case "job_cancel":return structured(ReadJobs.get(context).inspect(a.getString("job"),name.equals("job_cancel")));
            case "proxy_diagnose":
            case "http_proxy_test":
            case "socks5_test":
            case "proxy_status":
            case "proxy_get_external_ip":return proxyControl(name,a);
        }
            if(name.equals("tcp_test")){
                TcpDiagnostics.Result result=TcpDiagnostics.probe(a.getString("host"),a.getInt("port"));
                JSONObject data=new JSONObject().put("ok",result.ok()).put("stage","tcp")
                    .put("status",result.status()).put("elapsed_ms",result.elapsedMs());
                if(!result.ok())data.put("error",result.error());
                return text(data.toString());
            }
        synchronized(lock){
            if(name.startsWith("proxy_"))return proxyControl(name,a);
            LocalAdb adb=LocalAdb.get(context);
            switch(name){
                case "adb_shell":{
                    String cmd=a.getString("command");
                    if(!Boolean.TRUE.equals(a.opt("confirm")))throw new IllegalArgumentException("Confirmation required");
                    return text(DeviceReads.read(adb,cmd));
                }
                case "logcat":return text(DeviceReads.logs(adb,"errors","E",a.getInt("lines"),""));
                case "logcat_search":return text(DeviceReads.logs(adb,a.getString("source"),a.getString("level"),a.getInt("lines"),a.getString("term")));
                case "reconnect":return text(AdbSessionCheck.check(adb::isConnected,
                    ()->adb.connectLocal(adbPort),()->shell(adb,"id",4096)));
                case "device_info":return text(new JSONObject().put("state","device").put("android",shell(adb,"getprop ro.build.version.release",4096)).put("model",shell(adb,"getprop ro.product.model",4096)).put("display",shell(adb,"wm size",4096)).toString());
                case "screenshot":{
                    byte[] png=Base64.decode(shell(adb,"screencap -p | base64",12582912),Base64.DEFAULT);
                    if(png.length<8||png[0]!=(byte)0x89||png[1]!=0x50||png[2]!=0x4e||png[3]!=0x47)throw new IOException("Invalid PNG");
                    android.graphics.BitmapFactory.Options opts=new android.graphics.BitmapFactory.Options();opts.inJustDecodeBounds=true;
                    android.graphics.BitmapFactory.decodeByteArray(png,0,png.length,opts);
                    if(opts.outWidth<1||opts.outHeight<1)throw new IOException("Invalid PNG dimensions");
                    String filename="VMOS-"+new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",Locale.ROOT).format(new Date())+".png";
                    String encoded=Base64.encodeToString(png,Base64.NO_WRAP);
                    JSONObject info=new JSONObject().put("filename",filename).put("mime_type","image/png").put("width",opts.outWidth).put("height",opts.outHeight).put("size_bytes",png.length);
                    return new JSONObject().put("content",new JSONArray().put(new JSONObject().put("type","image").put("mimeType","image/png").put("data",encoded)))
                        .put("structuredContent",info)
                        .put("_meta",new JSONObject().put("capture_png",encoded));
                }
                case "tap":return text(run(adb,"input tap "+coord(a,"x")+" "+coord(a,"y")));
                case "swipe":{int d=a.optInt("duration_ms",350);if(d<50||d>5000)throw new IllegalArgumentException();return text(run(adb,"input swipe "+coord(a,"x1")+" "+coord(a,"y1")+" "+coord(a,"x2")+" "+coord(a,"y2")+" "+d));}
                case "input_text":{String v=a.getString("value");if(v.isEmpty()||v.length()>300||v.chars().anyMatch(c->c<32))throw new IllegalArgumentException();if(v.matches("[ -~]+")&&!v.contains("%s"))return text(run(adb,"input text "+quote(v.replace(" ","%s"))));HostIme.commit(v);return text("OK");}
                case "navigation":{String k=a.getString("key");if(!Set.of("HOME","BACK","ENTER","APP_SWITCH","ESCAPE").contains(k))throw new IllegalArgumentException();return text(run(adb,"input keyevent KEYCODE_"+k));}
                case "list_apps":return text(shell(adb,"pm list packages -3",262144));
                case "launch_app":{String p=a.getString("package");if(!p.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+"))throw new IllegalArgumentException();return text(run(adb,"monkey -p "+quote(p)+" -c android.intent.category.LAUNCHER 1"));}
                case "ui_dump":return text(shell(adb,"uiautomator dump /data/local/tmp/vmos_host_ui.xml >/dev/null && cat /data/local/tmp/vmos_host_ui.xml; rm -f /data/local/tmp/vmos_host_ui.xml",262144));
                case "keyboard_status":return text(new JSONObject().put("selected",shell(adb,"settings get secure default_input_method",4096)).put("mcp_keyboard",IME).toString());
                case "keyboard_select":{
                    if(!a.optBoolean("confirm"))throw new IllegalArgumentException("Confirmation required");
                    var prefs=context.getSharedPreferences("host",0);String mode=a.getString("mode");
                    if(mode.equals("enable")){String old=shell(adb,"settings get secure default_input_method",4096);if(!old.equals(IME))prefs.edit().putString("previous_ime",old).apply();run(adb,"ime enable "+quote(IME));return text(run(adb,"ime set "+quote(IME)));}
                    if(mode.equals("restore")){String old=prefs.getString("previous_ime","");if(!old.matches("[A-Za-z0-9_.$]+/[A-Za-z0-9_.$]+")||old.equals(IME))throw new IllegalStateException("No saved keyboard");return text(run(adb,"ime set "+quote(old)));}
                    throw new IllegalArgumentException();
                }
                case "list_files":return text(new TransferStore(context).list().toString());
                case "push_file":return text(new TransferStore(context).push(a.getString("name"),a.getString("data_b64"),a.optLong("offset",0)).toString());
                case "pull_file":return text(new TransferStore(context).pull(a.getString("name"),a.optLong("offset",0),a.optInt("length",65536)).toString());
                case "file_sha256":return text(new TransferStore(context).hash(a.getString("name")));
                case "publish_file":return text(new TransferStore(context).publish(adb,a.getString("name")));
                case "import_file":return text(new TransferStore(context).importFile(adb,a.getString("name")).toString());
                case "install_apk":return text(new TransferStore(context).install(adb,a.getString("name"),a.getString("sha256"),a.optBoolean("confirm")));
                default:throw new IllegalArgumentException();
            }
        }
    }
    private JSONObject screenResource()throws JSONException{
        return new JSONObject().put("uri",SCREEN_UI).put("name","VMOS screen viewer").put("mimeType",SCREEN_MIME)
            .put("_meta",new JSONObject().put("ui",new JSONObject().put("prefersBorder",true)
                .put("csp",new JSONObject().put("connectDomains",new JSONArray()).put("resourceDomains",new JSONArray())))
                .put("openai/widgetDescription","Shows an actual device screenshot and lets the user save the original PNG."));
    }
    private String screenHtml()throws IOException{
        try(InputStream in=context.getAssets().open("screenshot.html");ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>131072)throw new IOException("UI resource too large");out.write(b,0,n);}
            return out.toString("UTF-8");
        }
    }
    private static JSONObject screenTool()throws JSONException{
        JSONObject properties=new JSONObject().put("filename",new JSONObject().put("type","string")).put("mime_type",new JSONObject().put("type","string"))
            .put("width",new JSONObject().put("type","integer")).put("height",new JSONObject().put("type","integer")).put("size_bytes",new JSONObject().put("type","integer"));
        return tool("screenshot","Capture and display the current authorized Android screen as an original PNG with a save/download control. Use when the user asks to see or receive a screenshot.")
            .put("title","VMOS 화면 캡처")
            .put("annotations",new JSONObject().put("readOnlyHint",true).put("destructiveHint",false).put("openWorldHint",false))
            .put("outputSchema",new JSONObject().put("type","object").put("properties",properties).put("required",new JSONArray(Arrays.asList("filename","mime_type","width","height","size_bytes"))).put("additionalProperties",false))
            .put("_meta",new JSONObject().put("ui",new JSONObject().put("resourceUri",SCREEN_UI)).put("openai/outputTemplate",SCREEN_UI)
                .put("openai/toolInvocation/invoking","기기 화면 캡처 중").put("openai/toolInvocation/invoked","화면 캡처 완료"));
    }
    private JSONObject proxyControl(String name,JSONObject args)throws Exception{
        String method;android.os.Bundle b=new android.os.Bundle();
        switch(name){
            case "socks5_test":method="diagnose";b.putString("type","socks5");break;
            case "http_proxy_test":method="diagnose";b.putString("type","http");break;
            case "proxy_diagnose":method="diagnose";break;
            case "proxy_status":method="status";break;
            case "proxy_get_external_ip":method="external_ip";break;
            case "proxy_list_apps":method="apps";break;
            case "proxy_set_app":method="set_app";b.putString("package",args.getString("package"));b.putBoolean("enabled",args.getBoolean("enabled"));break;
            case "proxy_set_enabled":method="set_enabled";b.putBoolean("enabled",args.getBoolean("enabled"));break;
            default:throw new IllegalArgumentException();
        }
        android.os.Bundle reply=context.getContentResolver().call(android.net.Uri.parse("content://io.vmosbridge.proxy.control"),method,null,b);
        if(reply==null||reply.getString("json")==null)throw new IOException("Proxy manager unavailable");
        JSONObject out=new JSONObject(reply.getString("json"));
        return structured(out);
    }
    private static JSONObject structured(JSONObject out)throws JSONException{
        JSONObject result=text(out.toString()).put("structuredContent",out);if(!out.optBoolean("ok"))result.put("isError",true);return result;
    }
    private static String shell(LocalAdb adb,String cmd,int max)throws Exception{return new String(adb.readService("shell:"+cmd,max),StandardCharsets.UTF_8).trim();}
    private static String run(LocalAdb adb,String cmd)throws Exception{String v=shell(adb,cmd+"; echo __VMOS_EXIT__$?",65536);if(!v.endsWith("__VMOS_EXIT__0"))throw new IOException("Android command failed");return v.substring(0,v.lastIndexOf("__VMOS_EXIT__")).trim()+"\nOK";}
    private static int coord(JSONObject a,String key)throws JSONException{int n=a.getInt(key);if(n<0||n>10000)throw new IllegalArgumentException();return n;}
    private static String quote(String v){return "'"+v.replace("'","'\"'\"'")+"'";}
    private static JSONObject text(String s)throws JSONException{return new JSONObject().put("content",new JSONArray().put(new JSONObject().put("type","text").put("text",s)));}
}
