package io.vmosbridge.host;
import android.content.*;
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){if(Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())&&c.getSharedPreferences("host",0).getBoolean("enabled",false))c.startForegroundService(new Intent(c,HostService.class));}
}
