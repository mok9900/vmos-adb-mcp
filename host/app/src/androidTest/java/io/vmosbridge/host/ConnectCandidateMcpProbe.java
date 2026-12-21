package io.vmosbridge.host;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Disposable Android fixture for the candidate's own local server; no tunnel or ADB session. */
public final class ConnectCandidateMcpProbe extends Instrumentation {
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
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
            JSONArray tools = rpc(url,"tools/list",new JSONObject()).getJSONArray("tools");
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
            result.putString("stream","\nCONNECT_LOCAL_MCP_PACKAGE_IDENTITY_DISCOVERY_AND_CALL_PASS\n");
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
