package io.vmosbridge.host;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Disposable Android fixture for the candidate's own local server; no tunnel or ADB session. */
public final class ConnectCandidateMcpProbe extends Instrumentation {
    private String proxyMode;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        proxyMode=args==null?null:args.getString("proxy_status");
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        McpServer server = null;
        try {
            server = new McpServer(getTargetContext(), 5555);
            server.start(3500, false);
            URL url = new URL(server.url());
            if (!"127.0.0.1".equals(url.getHost())) throw new AssertionError("not_loopback");
            if("allow".equals(proxyMode)||"deny".equals(proxyMode)){
                verifyProvider(url,result);
                finish(Activity.RESULT_OK,result);
                return;
            }
            JSONArray tools = rpc(url,"tools/list",new JSONObject()).getJSONArray("tools");
            verifyReadJobs(url,tools);
            int names = 0;
            for (int i = 0; i < tools.length(); i++) {
                JSONObject tool=tools.getJSONObject(i);
                if ("package_identity".equals(tool.getString("name"))) {
                    names++;
                    JSONObject schema=tool.getJSONObject("inputSchema");
                    if (schema.getBoolean("additionalProperties") ||
                        schema.getJSONObject("properties").length()!=0) throw new AssertionError("schema");
                }
            }
            if (names!=1) throw new AssertionError("discovery");
            JSONObject args = new JSONObject().put("name","package_identity").put("arguments",new JSONObject());
            JSONObject toolResult=rpc(url,"tools/call",args);
            if (toolResult.optBoolean("isError")) throw new AssertionError("call_failed");
            JSONObject report=new JSONObject(toolResult.getJSONArray("content").getJSONObject(0).getString("text"));
            JSONArray rows=report.getJSONArray("packages");
            Set<String> packages=new HashSet<>();
            Set<String> signers=new HashSet<>();
            for (int i=0;i<rows.length();i++) {
                JSONObject row=rows.getJSONObject(i);
                if (!"verified_by_android".equals(row.getString("state"))) throw new AssertionError("state");
                packages.add(row.getString("package"));
                JSONArray digests=row.getJSONArray("current_signer_sha256");
                if (digests.length()!=1 || !digests.getString(0).matches("[a-f0-9]{64}"))
                    throw new AssertionError("public_fingerprint");
                signers.add(digests.getString(0));
            }
            if (rows.length()!=2 || signers.size()!=2 ||
                !packages.equals(Set.of("io.vmosbridge.host","io.vmosbridge.proxy")))
                throw new AssertionError("package_allowlist");
            verifyCancellation();
            int localPort;
            try(ServerSocket listener=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))) {
                listener.setSoTimeout(3500);
                localPort=listener.getLocalPort();
                JSONObject connected=tcp(url,localPort);
                if(!connected.getBoolean("ok") || !"tcp".equals(connected.getString("stage")) ||
                   !"tcp_connected".equals(connected.getString("status"))) throw new AssertionError("tcp_connected");
                try(Socket peer=listener.accept()) {
                    if(!peer.getInetAddress().isLoopbackAddress()) throw new AssertionError("tcp_non_fixture_source");
                }
            }
            JSONObject closed=tcp(url,localPort);
            if(closed.getBoolean("ok") || !"connect_failed".equals(closed.getString("status")) ||
               closed.optString("error").isEmpty()) throw new AssertionError("tcp_closed");
            result.putString("stream","\nCONNECT_LOCAL_MCP_PACKAGE_IDENTITY_DISCOVERY_AND_CALL_PASS\nCONNECT_LOCAL_MCP_TCP_OPEN_AND_CLOSED_PASS\nCONNECT_LIVE_CATALOG_AND_READ_JOBS_PASS\n");
        } catch(Throwable failure) {
            // Do not log the URL, secret path, response body, or stack from the local server.
            result.putString("stream","\nCONNECT_LOCAL_MCP_PACKAGE_IDENTITY_FIXTURE_FAILED "+failure.getClass().getSimpleName()+"\n");
            finish(Activity.RESULT_CANCELED,result);
            return;
        } finally {
            if (server!=null) server.stop();
        }
        finish(Activity.RESULT_OK,result);
    }

    private static JSONObject data(URL url,String name,JSONObject args)throws Exception{
        JSONObject r=rpc(url,"tools/call",new JSONObject().put("name",name).put("arguments",args));
        JSONObject d=r.getJSONObject("structuredContent");
        if(r.optBoolean("isError")==d.getBoolean("ok"))throw new AssertionError("result_envelope");
        return d;
    }
    private static void verifyReadJobs(URL url,JSONArray tools)throws Exception{
        JSONObject cap=data(url,"capabilities_read",new JSONObject());
        Set<String> names=new HashSet<>();
        for(int i=0;i<tools.length();i++){
            String n=tools.getJSONObject(i).getString("name");
            if(!names.add(n)||!n.equals(cap.getJSONArray("tools").getString(i)))throw new AssertionError("catalog");
        }
        if(cap.getInt("count")!=names.size() || !names.containsAll(Set.of("job_read","job_submit","job_cancel",
                "session_health","capabilities_read","proxy_get_external_ip","logcat_search")))throw new AssertionError("catalog_size");
        JSONObject health=data(url,"session_health",new JSONObject());
        if(!health.has("heartbeat_age_ms")||!health.has("adb")||health.has("api_key"))throw new AssertionError("health");
        JSONObject request=new JSONObject().put("recipe","health").put("key","read_fixture_001");
        JSONObject a=data(url,"job_submit",request);
        JSONObject b=data(url,"job_submit",request);
        if(a.getBoolean("duplicate")||!b.getBoolean("duplicate")||!a.getString("job").equals(b.getString("job")))
            throw new AssertionError("job_replay");
        JSONObject key=new JSONObject().put("job",a.getString("job"));
        JSONObject observation=null;
        for(int i=0;i<15;i++){
            observation=data(url,"job_read",key);
            if("completed".equals(observation.getString("phase")))break;
            Thread.sleep(75);
        }
        if(observation.getInt("attempts")!=1||!observation.getJSONObject("result").has("tunnel"))throw new AssertionError("job_result");
        if(data(url,"job_cancel",key).getBoolean("cancelled"))throw new AssertionError("terminal_cancel");
        if(!"KEY_CONFLICT".equals(data(url,"job_submit",request.put("recipe","identity")).optString("error")))
            throw new AssertionError("job_conflict");
        if(!"INVALID_READ_JOB".equals(data(url,"job_submit",request.put("recipe","tap")).optString("error")))
            throw new AssertionError("job_recipe");
    }

    private void verifyCancellation()throws Exception{
        ReadJobs db=ReadJobs.get(getTargetContext());
        java.util.concurrent.CountDownLatch started=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch gate=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch barrier=new java.util.concurrent.CountDownLatch(1);
        ReadJobs.Reader slow=recipe->{
            if("identity".equals(recipe)){started.countDown();gate.await(4,java.util.concurrent.TimeUnit.SECONDS);}
            else barrier.countDown();
            return new JSONObject().put("ok",true);
        };
        String id=db.submit("slow_fixture_010","identity",slow).getString("job");
        if(!started.await(2,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("slow_job_start");
        try{
            String queued=db.submit("wait_fixture_011","identity",slow).getString("job");
            if(!db.inspect(queued,true).getBoolean("cancelled")||!db.inspect(id,true).getBoolean("cancelled"))
                throw new AssertionError("cancel");
            db.submit("barrier_fixture_012","health",slow);
        }finally{gate.countDown();}
        if(!barrier.await(2,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("barrier");
        JSONObject finalState=db.inspect(id,false);
        if(!"cancelled".equals(finalState.getString("phase"))||finalState.has("result"))
            throw new AssertionError("late_result");
    }

    private void verifyProvider(URL url,Bundle result) throws Exception {
        final boolean expected = "allow".equals(proxyMode);
        JSONObject previous=data(url,"job_submit",new JSONObject().put("key","read_fixture_001").put("recipe","health"));
        if(!previous.getBoolean("duplicate")||previous.getInt("attempts")!=1||
            !"completed".equals(previous.getString("phase")))
            throw new AssertionError("read_job_did_not_survive_process_change");
        final android.content.pm.PackageManager pm=getTargetContext().getPackageManager();
        final boolean same = pm.checkSignatures("io.vmosbridge.host","io.vmosbridge.proxy")
             == android.content.pm.PackageManager.SIGNATURE_MATCH;
        if(same!=expected)throw new AssertionError("wrong_fixture_signers");
        JSONObject params=new JSONObject().put("name","proxy_status").put("arguments",new JSONObject());
        JSONObject response=rpc(url,"tools/call",params);
        if(expected){
            if(response.optBoolean("isError"))throw new AssertionError("authorized_status_failed");
            JSONObject status=new JSONObject(response.getJSONArray("content").getJSONObject(0).getString("text"));
            if(!status.getBoolean("ok")||status.getBoolean("configured")||status.getBoolean("running")||
               status.getBoolean("desired_enabled")||!"selected_apps".equals(status.getString("scope")))
                throw new AssertionError("unexpected_status");
            for(String key:new String[]{"host","port","user","password","credentials"}){
                if(status.has(key))throw new AssertionError("secret_field");
            }
            if(!"off".equals(status.getString("effective_scope"))||status.getBoolean("target_app_verified"))
                throw new AssertionError("unverified_route");
            if(!"LOCAL_IP_SHARE_REQUIRED".equals(data(url,"proxy_get_external_ip",new JSONObject()).optString("error")))
                throw new AssertionError("ip_disclosure");
            result.putString("stream","\nCONNECT_IP_SHARE_DEFAULT_DENY_PASS\nCONNECT_READ_JOB_PERSISTS_AFTER_UPGRADE_PASS\nCONNECT_LOCAL_MCP_PROXY_STATUS_MATCHING_SIGNER_PASS\n");
        }else{
            if(!response.optBoolean("isError")||
               !"Tool failed: SecurityException".equals(response.getJSONArray("content").getJSONObject(0).getString("text")))
                throw new AssertionError("wrong_signer_not_denied");
            result.putString("stream","\nCONNECT_LOCAL_MCP_PROXY_STATUS_DIFFERENT_SIGNER_DENIED_PASS\n");
        }
    }

    private static JSONObject tcp(URL url,int port) throws Exception {
        JSONObject args=new JSONObject().put("host","127.0.0.1").put("port",port);
        JSONObject call=rpc(url,"tools/call",new JSONObject().put("name","tcp_test").put("arguments",args));
        if(call.optBoolean("isError"))throw new AssertionError("tcp_tool_error");
        return new JSONObject(call.getJSONArray("content").getJSONObject(0).getString("text"));
    }

    private static JSONObject rpc(URL url,String method,JSONObject params) throws Exception {
        HttpURLConnection c=(HttpURLConnection)url.openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(3500);
        c.setReadTimeout(3500);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type","application/json");
        byte[] request=new JSONObject().put("jsonrpc","2.0").put("id",1)
            .put("method",method).put("params",params).toString().getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(request.length);
        try {
            try (java.io.OutputStream out=c.getOutputStream()) {out.write(request);}
            try(java.io.InputStream in=c.getInputStream()){
                java.io.ByteArrayOutputStream response=new java.io.ByteArrayOutputStream();
                byte[] buf=new byte[2048];
                for(int n;(n=in.read(buf))!=-1;){
                    if(response.size()+n>65536)throw new AssertionError("response_size");
                    response.write(buf,0,n);
                }
                return new JSONObject(response.toString("UTF-8")).getJSONObject("result");
            }
        } finally {c.disconnect();}
    }
}
