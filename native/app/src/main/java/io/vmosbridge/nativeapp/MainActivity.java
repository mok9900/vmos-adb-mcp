package io.vmosbridge.nativeapp;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.provider.Settings;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.widget.*;
import android.text.InputType;
import android.util.Log;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView status;
    private EditText pairPort, code, connectPort;
    private NsdManager nsd;
    private NsdManager.DiscoveryListener pairDiscovery, connectDiscovery;
    private volatile boolean resolving;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24,24,24,24);
        TextView title = new TextView(this);
        title.setText("VMOS Native MCP / Local ADB"); title.setTextSize(22);
        layout.addView(title);
        status = new TextView(this); status.setText("Local ADB not paired");
        layout.addView(status);
        pairPort = field(layout, "Pairing port", false);
        code = field(layout, "Six-digit pairing code", true);
        connectPort = field(layout, "ADB connection port", false);
        button(layout, "Open developer options", () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)));
        button(layout, "Discover local ports", this::discover);
        button(layout, "Pair this device", () -> {
            final String p = pairPort.getText().toString(), c = code.getText().toString();
            execute(() -> {
                if (!c.matches("[0-9]{6}")) throw new IllegalArgumentException("Enter the current pairing code");
                if (!LocalAdb.get(this).pairLocal(port(p),c)) throw new IllegalStateException("Pairing rejected");
                runOnUiThread(() -> code.setText(""));
                show("PAIR_OK — connect using the ADB connection port");
            });
        });
        button(layout, "Connect and test self ADB", () -> {
            final String p = connectPort.getText().toString();
            execute(() -> {
                LocalAdb adb = LocalAdb.get(this);
                if (!adb.connectLocal(port(p))) throw new IllegalStateException("Connection rejected");
                String result = new String(adb.readService("shell:id",4096), StandardCharsets.UTF_8);
                if (!result.contains("uid=")) throw new IllegalStateException("ADB shell did not return identity");
                show("SELF_ADB_OK: " + result.trim());
            });
        });
        button(layout, "Stop and disconnect", () -> execute(() -> { LocalAdb.get(this).disconnect(); show("Disconnected"); }));
        ScrollView scroll = new ScrollView(this); scroll.addView(layout); setContentView(scroll);
        nsd = (NsdManager)getSystemService(NSD_SERVICE);
        discover();
        Log.i("VmosNative","UI_READY");
    }
    private EditText field(LinearLayout l,String hint,boolean secret) {
        EditText e=new EditText(this); e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | (secret?InputType.TYPE_NUMBER_VARIATION_PASSWORD:0));
        l.addView(e);return e;
    }
    private void button(LinearLayout l,String label,Runnable r) {
        Button b=new Button(this);b.setText(label);b.setOnClickListener(v->r.run());l.addView(b);
    }
    private static int port(String p) {
        int n=Integer.parseInt(p);if(n<1||n>65535)throw new IllegalArgumentException("Invalid port");return n;
    }
    interface Job {void run() throws Exception;}
    private void execute(Job job) {
        worker.submit(()->{try{job.run();}catch(Exception e){show("FAILED: "+e.getClass().getSimpleName());}});
    }
    private void show(String s) {
        runOnUiThread(()->status.setText(s));
        Log.i("VmosNative",s);
    }
    private boolean local(InetAddress address) {
        if(address==null)return false;
        if(address.isLoopbackAddress())return true;
        try {return NetworkInterface.getByInetAddress(address)!=null;}catch(Exception e){return false;}
    }
    private NsdManager.DiscoveryListener listener(boolean pairing) {
        return new NsdManager.DiscoveryListener() {
            public void onDiscoveryStarted(String type) {}
            public void onDiscoveryStopped(String type) {}
            public void onStartDiscoveryFailed(String type,int error) { Log.i("VmosNative","DISCOVERY_START_FAILED "+error); }
            public void onStopDiscoveryFailed(String type,int error) {}
            public void onServiceLost(NsdServiceInfo info) {}
            public void onServiceFound(NsdServiceInfo info) {
                if(resolving)return;resolving=true;
                try {nsd.resolveService(info,new NsdManager.ResolveListener(){
                    public void onResolveFailed(NsdServiceInfo i,int error){resolving=false;}
                    public void onServiceResolved(NsdServiceInfo i){
                        resolving=false;
                        if(local(i.getHost()))runOnUiThread(()->{
                            (pairing?pairPort:connectPort).setText(Integer.toString(i.getPort()));
                            Log.i("VmosNative",pairing?"LOCAL_PAIR_PORT_FOUND":"LOCAL_CONNECT_PORT_FOUND");
                        });
                    }
                });}catch(Exception e){resolving=false;}
            }
        };
    }
    private void discover() {
        if(nsd==null)return;
        stopDiscovery();
        pairDiscovery=listener(true);connectDiscovery=listener(false);
        try {nsd.discoverServices("_adb-tls-pairing._tcp.",NsdManager.PROTOCOL_DNS_SD,pairDiscovery);}catch(Exception ignored){}
        try {nsd.discoverServices("_adb-tls-connect._tcp.",NsdManager.PROTOCOL_DNS_SD,connectDiscovery);}catch(Exception ignored){}
    }
    private void stopDiscovery() {
        if(nsd==null)return;
        try{if(pairDiscovery!=null)nsd.stopServiceDiscovery(pairDiscovery);}catch(Exception ignored){}
        try{if(connectDiscovery!=null)nsd.stopServiceDiscovery(connectDiscovery);}catch(Exception ignored){}
    }
    @Override protected void onDestroy(){stopDiscovery();worker.shutdownNow();super.onDestroy();}
}
