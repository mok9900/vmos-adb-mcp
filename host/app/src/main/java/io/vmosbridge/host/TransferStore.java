package io.vmosbridge.host;
import android.content.Context;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

final class TransferStore {
    static final int CHUNK=96*1024;static final long MAX=64L*1024*1024;
    static final String SHARED="/sdcard/Download/VMOS-MCP";
    private final File dir;
    private final Context context;
    TransferStore(Context c)throws IOException{context=c.getApplicationContext();dir=new File(c.getFilesDir(),"transfers");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Transfer folder unavailable");}
    private File file(String name)throws IOException{if(!name.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}")||name.contains(".."))throw new IllegalArgumentException("Invalid filename");return new File(dir,name);}
    private static String quote(String s){return "'"+s.replace("'","'\"'\"'")+"'";}
    private static String shell(LocalAdb a,String c)throws Exception{return new String(a.readService("shell:"+c,65536),java.nio.charset.StandardCharsets.UTF_8).trim();}
    static String digest(File f)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(f)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}StringBuilder s=new StringBuilder();for(byte b:d.digest())s.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return s.toString();}
    private static void require(File f)throws IOException{if(!f.isFile()||f.length()>MAX)throw new IOException("Missing or oversized file");}
    JSONObject push(String name,String encoded,long offset)throws Exception{
        File f=file(name);if(encoded.length()>4*((CHUNK+2)/3)||offset<0||offset>MAX)throw new IllegalArgumentException("Invalid chunk");
        byte[] b=Base64.decode(encoded,Base64.DEFAULT);if(b.length==0||b.length>CHUNK||offset+b.length>MAX)throw new IllegalArgumentException("Invalid chunk size");
        if(offset==0){if(!f.createNewFile())throw new IOException("File already exists");}
        else if(!f.isFile()||f.length()!=offset)throw new IOException("Offset mismatch");
        try(RandomAccessFile r=new RandomAccessFile(f,"rw")){r.seek(offset);try{r.write(b);r.getFD().sync();}catch(IOException e){r.setLength(offset);throw e;}}
        return new JSONObject().put("name",name).put("next_offset",f.length());
    }
    JSONObject pull(String name,long offset,int length)throws Exception{
        File f=file(name);require(f);if(offset<0||offset>f.length()||length<1||length>CHUNK)throw new IllegalArgumentException("Invalid range");
        byte[] b=new byte[(int)Math.min(length,f.length()-offset)];try(RandomAccessFile r=new RandomAccessFile(f,"r")){r.seek(offset);r.readFully(b);}
        return new JSONObject().put("name",name).put("size",f.length()).put("next_offset",offset+b.length).put("eof",offset+b.length==f.length()).put("data_b64",Base64.encodeToString(b,Base64.NO_WRAP));
    }
    JSONArray list()throws Exception{JSONArray out=new JSONArray();File[] files=dir.listFiles();if(files!=null)for(File f:files){if(f.isFile()&&!f.getName().startsWith(".")&&out.length()<500)out.put(new JSONObject().put("name",f.getName()).put("size",f.length()));}return out;}
    String hash(String name)throws Exception{File f=file(name);require(f);return digest(f);}
    String publish(LocalAdb adb,String name)throws Exception{
        File f=file(name);require(f);String stage="/data/local/tmp/vmos-transfer-"+UUID.randomUUID();String target=SHARED+"/"+name;
        try{adb.sendFile(f,stage);if(!shell(adb,"sha256sum "+quote(stage)).startsWith(digest(f)+" "))throw new IOException("Stage hash mismatch");
            shell(adb,"mkdir -p "+quote(SHARED)+" && test ! -L "+quote(SHARED)+" && (set -C; cat "+quote(stage)+" > "+quote(target)+")");
            if(!shell(adb,"sha256sum "+quote(target)).startsWith(digest(f)+" "))throw new IOException("Publish hash mismatch");return target;
        }finally{try{shell(adb,"rm -f "+quote(stage));}catch(Exception ignored){}}
    }
    JSONObject importFile(LocalAdb adb,String name)throws Exception{
        File f=file(name);if(f.exists())throw new IOException("File already exists");String remote=SHARED+"/"+name;
        shell(adb,"test ! -L "+quote(SHARED)+" && test ! -L "+quote(remote)+" && test -f "+quote(remote));
        File tmp=File.createTempFile(".import-",".part",dir);
        try{adb.receiveFile(remote,tmp,MAX);String hash=digest(tmp);if(!shell(adb,"sha256sum "+quote(remote)).startsWith(hash+" "))throw new IOException("Import hash mismatch");if(!tmp.renameTo(f))throw new IOException("Import commit failed");return new JSONObject().put("name",name).put("size",f.length()).put("sha256",hash);}finally{tmp.delete();}
    }
    String install(LocalAdb adb,String name,String expected,boolean confirm)throws Exception{
        if(!confirm||!name.toLowerCase(Locale.ROOT).endsWith(".apk")||!expected.matches("[a-fA-F0-9]{64}"))throw new IllegalArgumentException("Explicit confirmation and SHA-256 required");
        File f=file(name);require(f);if(!digest(f).equalsIgnoreCase(expected))throw new IOException("APK hash mismatch");
        android.content.pm.PackageInfo pkg=context.getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(),0);
        if(pkg==null||pkg.packageName.equals(context.getPackageName()))throw new IOException("Invalid APK or active host replacement forbidden");
        String stage="/data/local/tmp/vmos-apk-"+UUID.randomUUID()+".apk";
        try{adb.sendFile(f,stage);if(!shell(adb,"sha256sum "+quote(stage)).startsWith(expected.toLowerCase(Locale.ROOT)+" "))throw new IOException("Stage hash mismatch");return shell(adb,"pm install "+quote(stage));}
        finally{try{shell(adb,"rm -f "+quote(stage));}catch(Exception ignored){}}
    }
}
