package io.vmosbridge.host;
import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.*;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
final class Config {
    private static final String ALIAS="vmos-mcp-config-v1";
    static JSONObject load(Context c) throws Exception {
        File bootstrap=new File(c.getFilesDir(),"bootstrap.json");
        if(bootstrap.isFile()) {
            try {
                if(bootstrap.length()>16384) throw new IOException("Configuration too large");
                JSONObject j=new JSONObject(new String(read(bootstrap),StandardCharsets.UTF_8));
                validate(j);
                store(c,j);
            } finally {bootstrap.delete();}
        }
        File f=new File(c.getFilesDir(),"config.enc");
        if(!f.isFile())throw new IOException("No configuration");
        JSONObject enc=new JSONObject(new String(read(f),StandardCharsets.UTF_8));
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(enc.getString("iv"),Base64.NO_WRAP)));
        JSONObject j=new JSONObject(new String(cipher.doFinal(Base64.decode(enc.getString("data"),Base64.NO_WRAP)),StandardCharsets.UTF_8));
        validate(j);return j;
    }
    static void store(Context c, JSONObject j)throws Exception {
        validate(j);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());
        JSONObject enc=new JSONObject().put("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).put("data",Base64.encodeToString(cipher.doFinal(j.toString().getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP));
        File target=new File(c.getFilesDir(),"config.enc"), tmp=new File(c.getFilesDir(),"config.tmp");
        try(FileOutputStream out=new FileOutputStream(tmp)){out.write(enc.toString().getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
        if(!tmp.renameTo(target))throw new IOException("Config commit failed");
    }
    private static void validate(JSONObject j)throws Exception {
        if(!j.getString("tunnel_id").matches("tunnel_[A-Za-z0-9_-]{10,128}"))throw new IOException("Invalid tunnel ID");
        String k=j.getString("api_key");if(k.length()<12||k.length()>512||k.contains("\n"))throw new IOException("Invalid runtime key");
    }
    private static javax.crypto.SecretKey key()throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (javax.crypto.SecretKey)ks.getKey(ALIAS,null);
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    private static byte[] read(File f)throws IOException{try(FileInputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return out.toByteArray();}}
}
