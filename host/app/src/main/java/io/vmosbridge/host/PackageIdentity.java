package io.vmosbridge.host;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import org.json.JSONArray;
import org.json.JSONObject;
import java.security.MessageDigest;
import java.util.TreeSet;

/** Reports public signing fingerprints for the two VMOS apps only. */
final class PackageIdentity {
    static final String HOST="io.vmosbridge.host", NETWORK="io.vmosbridge.proxy";
    static boolean allowed(String name) { return HOST.equals(name) || NETWORK.equals(name); }

    static String fingerprint(byte[] certificate) throws Exception {
        if (certificate == null || certificate.length == 0) throw new IllegalArgumentException("empty certificate");
        StringBuilder hex=new StringBuilder(64);
        for (byte b:MessageDigest.getInstance("SHA-256").digest(certificate)) {
            hex.append(Character.forDigit((b >>> 4) & 15,16)).append(Character.forDigit(b & 15,16));
        }
        return hex.toString();
    }

    static JSONObject read(Context context,String name) throws Exception {
        if (!allowed(name)) throw new IllegalArgumentException("Unsupported package");
        JSONObject record=new JSONObject().put("package",name);
        final PackageInfo info;
        try {
            info=context.getPackageManager().getPackageInfo(name,PackageManager.GET_SIGNING_CERTIFICATES);
        } catch (PackageManager.NameNotFoundException notVisible) {
            return record.put("state","not_installed_or_not_visible");
        }
        TreeSet<String> hashes=new TreeSet<>();
        Signature[] signers=info.signingInfo==null?null:info.signingInfo.getApkContentsSigners();
        if (signers!=null) for (Signature s:signers) hashes.add(fingerprint(s.toByteArray()));
        return record.put("state",hashes.isEmpty()?"signer_unavailable":"verified_by_android")
            .put("version_name",info.versionName).put("version_code",info.getLongVersionCode())
            .put("current_signer_sha256",new JSONArray(hashes));
    }

    static JSONObject all(Context context) throws Exception {
        return new JSONObject().put("source_build",context.getString(R.string.vmos_source_build))
            .put("packages",new JSONArray().put(read(context,HOST)).put(read(context,NETWORK)));
    }
}
