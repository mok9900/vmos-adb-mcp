package io.vmosbridge.host;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;
public class PackageIdentityTest {
 @Test public void restrictedToExactlyTwoVmosApps() {
   assertTrue(PackageIdentity.allowed("io.vmosbridge.host"));
   assertTrue(PackageIdentity.allowed("io.vmosbridge.proxy"));
   assertFalse(PackageIdentity.allowed("com.android.chrome"));
   assertFalse(PackageIdentity.allowed("io.vmosbridge.proxy.extra"));
   assertFalse(PackageIdentity.allowed(null));
 }
 @Test public void outputsCanonicalFullSha256() throws Exception {
   assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
       PackageIdentity.fingerprint("abc".getBytes(StandardCharsets.US_ASCII)));
 }
 @Test(expected=IllegalArgumentException.class) public void noHashForMissingSigner() throws Exception {
   PackageIdentity.fingerprint(new byte[0]);
 }
}
