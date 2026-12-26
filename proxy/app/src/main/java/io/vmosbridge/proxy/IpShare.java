package io.vmosbridge.proxy;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONObject;

/** Ephemeral opt-in read, only through ControlProvider's signed caller check. */
final class IpShare {
    private static long generation;
    private static Receipt ready;
    static synchronized void invalidate() {
        generation++;
        ready=null;
    }
    static synchronized long generation(){return generation;}
    static Network network(Context c){
        return c.getSystemService(ConnectivityManager.class).getActiveNetwork();
    }
    static final class Receipt {
        final Network network;
        final long generation;
        final long created=SystemClock.elapsedRealtime();
        final JSONObject result;
        Receipt(Network network,long generation,JSONObject result) {
            this.network=network;
            this.generation=generation;
            this.result=result;
        }
        long remaining(){return 30000-(SystemClock.elapsedRealtime()-created);}
        boolean usable(Context c){
            return result.optBoolean("ok") && network!=null && network.equals(IpShare.network(c))
                && generation==IpShare.generation() && remaining()>0 && remaining()<=30000;
        }
    }
    static synchronized boolean grant(Context c,Receipt receipt){
        if(!receipt.usable(c))return false;
        ready=receipt;
        new Handler(Looper.getMainLooper()).postDelayed(()->{
            synchronized(IpShare.class){if(ready==receipt)ready=null;}
        },receipt.remaining());
        return true;
    }
    static synchronized JSONObject take(Context c)throws Exception{
        Receipt receipt=ready;
        ready=null;
        if(receipt==null || !receipt.usable(c))
            return new JSONObject().put("ok",false).put("error","LOCAL_IP_SHARE_REQUIRED");
        return new JSONObject(receipt.result.toString()).put("age_ms",30000-receipt.remaining())
                .put("generation",receipt.generation);
    }
}