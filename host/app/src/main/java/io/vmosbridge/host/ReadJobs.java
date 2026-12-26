package io.vmosbridge.host;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * One owner, one app process. Only replay-safe local observations are admitted.
 * A queued read survives a process death. A lost result can be recomputed, never
 * a tap, install, proxy change, network request, or a one-time IP share.
 */
final class ReadJobs extends SQLiteOpenHelper {
    interface Reader { JSONObject read(String recipe) throws Exception; }
    private static final Set<String> ALLOWED=Set.of("health","identity","route_summary");
    private static final ExecutorService executor=Executors.newSingleThreadExecutor();
    private static ReadJobs instance;
    private boolean draining;
    static synchronized ReadJobs get(Context context){
        if(instance==null)instance=new ReadJobs(context.getApplicationContext());
        return instance;
    }
    private ReadJobs(Context context){super(context,"read-jobs.db",null,1);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE jobs (id TEXT PRIMARY KEY, req TEXT UNIQUE NOT NULL, recipe TEXT NOT NULL,"+
            " created INTEGER NOT NULL,state TEXT NOT NULL,attempt INTEGER NOT NULL DEFAULT 0, result TEXT)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int from,int to){
        throw new IllegalStateException("Unsupported journal version");
    }
    @Override public void onOpen(SQLiteDatabase db){
        super.onOpen(db);
        // Only on a fresh process opening its singleton. Bound recovery attempts.
        db.execSQL("UPDATE jobs SET state=CASE WHEN attempt<2 THEN 'queued' ELSE 'interrupted' END WHERE state='running'");
        clean(db);
    }
    private static void clean(SQLiteDatabase db){
        long now=System.currentTimeMillis();
        db.delete("jobs","created<? OR created>?",new String[]{Long.toString(now-86400000L),Long.toString(now+60000)});
    }
    static JSONObject error(String reason)throws Exception{
        return new JSONObject().put("ok",false).put("error",reason);
    }
    synchronized void resume(Reader reader){
        getWritableDatabase();
        if(!draining){
            draining=true;
            executor.execute(()->drain(reader));
        }
    }
    synchronized JSONObject submit(String req,String recipe,Reader reader)throws Exception{
        if(!req.matches("[a-zA-Z0-9_-]{12,64}")||!ALLOWED.contains(recipe))return error("INVALID_READ_JOB");
        SQLiteDatabase db=getWritableDatabase();
        clean(db);
        try(Cursor c=db.rawQuery("SELECT id,recipe FROM jobs WHERE req=?",new String[]{req})){
            if(c.moveToFirst()){
                if(!recipe.equals(c.getString(1)))return error("KEY_CONFLICT");
                resume(reader);
                return inspect(c.getString(0),false).put("duplicate",true);
            }
        }
        try(Cursor c=db.rawQuery("SELECT COUNT(*),SUM(state IN ('running','queued')) FROM jobs",null)){
            if(c.moveToFirst()&&(c.getInt(0)>=500||c.getInt(1)>=12))return error("QUEUE_LIMIT");
        }
        String id=UUID.randomUUID().toString();
        db.execSQL("INSERT INTO jobs(id,req,recipe,created,state) VALUES(?,?,?,?,'queued')",
            new Object[]{id,req,recipe,System.currentTimeMillis()});
        resume(reader);
        return inspect(id,false).put("duplicate",false);
    }
    synchronized JSONObject inspect(String id,boolean cancel)throws Exception{
        if(!id.matches("[a-f0-9-]{36}"))return error("INVALID_JOB");
        SQLiteDatabase db=getWritableDatabase();
        clean(db);
        if(cancel)db.execSQL("UPDATE jobs SET state='cancelled',result=NULL WHERE id=? AND state IN ('queued','running')",
                new Object[]{id});
        try(Cursor c=db.rawQuery("SELECT state,recipe,created,attempt,result FROM jobs WHERE id=?",new String[]{id})){
            if(!c.moveToFirst())return error("NOT_FOUND");
            JSONObject out=new JSONObject().put("ok",true).put("job",id).put("phase",c.getString(0))
                .put("recipe",c.getString(1)).put("created_ms",c.getLong(2)).put("attempts",c.getInt(3));
            if(!c.isNull(4))out.put("result",new JSONObject(c.getString(4)));
            if(cancel)out.put("cancelled","cancelled".equals(c.getString(0)));
            return out;
        }
    }
    private void drain(Reader reader){
        try{
            while(true){
                String id,recipe;
                synchronized(this){
                    SQLiteDatabase db=getWritableDatabase();
                    try(Cursor c=db.rawQuery("SELECT id,recipe FROM jobs WHERE state='queued' ORDER BY rowid LIMIT 1",null)){
                        if(!c.moveToFirst()){draining=false;return;}
                        id=c.getString(0);recipe=c.getString(1);
                    }
                    db.execSQL("UPDATE jobs SET state='running',attempt=attempt+1 WHERE id=?",new Object[]{id});
                }
                JSONObject data;
                String phase;
                try{
                    data=reader.read(recipe);
                    phase=data.optBoolean("ok")?"completed":"failed";
                }catch(Exception failure){
                    phase="failed";
                    data=error(failure instanceof SecurityException?"IPC_DENIED":"READ_FAILED");
                }
                synchronized(this){
                    getWritableDatabase().execSQL("UPDATE jobs SET state=?, result=? WHERE id=? AND state='running'",
                        new Object[]{phase,data.toString(),id});
                }
            }
        }catch(Exception failure){
            synchronized(this){
                draining=false;
                try{getWritableDatabase().execSQL("UPDATE jobs SET state='interrupted' WHERE state='running'");}
                catch(Exception ignored){}
            }
        }
    }
}