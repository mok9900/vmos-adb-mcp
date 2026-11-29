package io.vmosbridge.host;
import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.widget.*;
import android.text.InputType;
import java.io.File;
import org.json.JSONObject;
public final class MainActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(24,24,24,24);
        TextView title=new TextView(this);title.setText("VMOS MCP Host");title.setTextSize(24);l.addView(title);
        TextView info=new TextView(this);info.setText("Native local ADB + private OpenAI Tunnel. No public ADB port.");l.addView(info);
        EditText id=new EditText(this);id.setHint("Tunnel ID");l.addView(id);
        EditText key=new EditText(this);key.setHint("Runtime API key");key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);l.addView(key);
        Button save=new Button(this);save.setText("Save credentials and start");l.addView(save);
        save.setOnClickListener(v->{try{Config.store(this,new JSONObject().put("tunnel_id",id.getText().toString().trim()).put("api_key",key.getText().toString().trim()));key.setText("");start();info.setText("Starting private MCP");}catch(Exception e){info.setText("Invalid configuration");}});
        Button start=new Button(this);start.setText("Start existing configuration");l.addView(start);start.setOnClickListener(v->start());
        Button stop=new Button(this);stop.setText("Stop private MCP");l.addView(stop);stop.setOnClickListener(v->{getSharedPreferences("host",0).edit().putBoolean("enabled",false).apply();stopService(new Intent(this,HostService.class));info.setText("Stopped");});
        setContentView(l);
        if(new File(getFilesDir(),"bootstrap.json").exists())start();
    }
    private void start(){getSharedPreferences("host",0).edit().putBoolean("enabled",true).apply();startForegroundService(new Intent(this,HostService.class));}
}
