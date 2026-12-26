package io.vmosbridge.host;
import org.junit.Test;
import static org.junit.Assert.*;

public final class DeviceReadsTest {
    @Test public void onlyFixedCommandsAreAdmitted(){
        for(String value:DeviceReads.LOCAL_COMMANDS)assertTrue(DeviceReads.allowed(value));
        for(String bad:new String[]{"getprop","getprop arbitrary","id --help","ip route add","uptime\n",
                "df;id","ip addr flush","reboot","pm list packages -u",""})assertFalse(DeviceReads.allowed(bad));
    }
}