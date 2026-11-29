package io.vmosbridge.host;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import android.text.InputType;
import java.io.File;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    private static final int INK=0xff172338, MUTED=0xff52647a, BLUE=0xff1759c2, BG=0xffeff3f8;
    private LinearLayout root;
    private TextView badge, guide, details, configState;
    private Button startButton, stopButton, settingsButton;
    private SharedPreferences prefs;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Runnable refreshTask=new Runnable(){public void run(){refresh();timer.postDelayed(this,1000);}};

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("host",0);
        getWindow().setStatusBarColor(INK);
        getWindow().setNavigationBarColor(BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(18),dp(18),dp(18),dp(24));root.setFocusableInTouchMode(true);scroll.addView(root);
        label(root,"VMOS MCP 호스트",26,INK,true);
        label(root,"이 클라우드폰을 ChatGPT에서 직접 제어합니다.",14,MUTED,false);
        LinearLayout card=card(root);
        label(card,"현재 연결 상태",14,MUTED,true);
        badge=label(card,"상태 확인 중",21,INK,true);
        guide=label(card,"잠시 후 연결 상태가 표시됩니다.",14,INK,false);
        details=label(card,"",12,MUTED,false);
        startButton=button(card,"연결 시작 / 다시 연결",true,()->start());
        stopButton=button(card,"연결 중지",false,()->{
            prefs.edit().putBoolean("enabled",false).putString("status","STOPPED").apply();
            stopService(new Intent(this,HostService.class));refresh();
        });
        LinearLayout help=card(root);
        label(help,"사용 방법",18,INK,true);
        label(help,"① 연결 정보가 저장되어 있다면 연결 시작을 누르세요.\n② 연결 상태가 준비 완료로 바뀌면 ChatGPT에서 VMOS 플러그인을 사용하세요.\n③ 연결이 끊기면 자동으로 재시도합니다. 앱 화면을 닫아도 서비스는 실행될 수 있습니다.",14,INK,false);
        configState=label(help,"",13,MUTED,false);
        settingsButton=button(help,"고급 설정 열기",false,this::openSettings);
        button(help,"한글 입력기 설정",false,()->startActivity(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)));
        label(help,"한글 입력: VMOS MCP 한글 입력기를 활성화하고 선택한 뒤 원하는 입력란을 터치하세요. 사용 후 기존 키보드로 전환할 수 있습니다.",13,MUTED,false);
        button(help,"입력 테스트",false,()->{
            EditText e=new EditText(this);e.setHint("여기에 테스트 문자를 입력하세요");e.setInputType(InputType.TYPE_CLASS_TEXT);e.setSingleLine(true);
            new AlertDialog.Builder(this).setTitle("입력 테스트").setView(e).setNegativeButton("닫기",null).show();
        });
        setContentView(scroll);root.requestFocus();refresh();
        if(new File(getFilesDir(),"bootstrap.json").exists()||(prefs.getBoolean("enabled",false)&&new File(getFilesDir(),"config.enc").isFile()))start();
    }
    private void openSettings(){
        ScrollView scroll=new ScrollView(this);
        LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(20),dp(12),dp(20),dp(12));
        form.setFocusableInTouchMode(true);scroll.addView(form);
        label(form,"기존 연결 정보가 저장되어 있다면 다시 입력하지 않아도 됩니다. 변경할 때만 두 항목을 입력하세요.",14,MUTED,false);
        label(form,"OpenAI 터널 ID",14,INK,true);
        EditText id=new EditText(this);id.setSingleLine(true);id.setHint("tunnel_…");id.setTextSize(15);form.addView(id);
        label(form,"터널 실행용 API 키",14,INK,true);
        EditText key=new EditText(this);key.setSingleLine(true);key.setHint("API 키 입력");key.setTextSize(15);key.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);form.addView(key);
        TextView error=label(form,"",13,0xffad4c12,false);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("고급 설정").setView(scroll).setNegativeButton("닫기",null).setPositiveButton("저장하고 연결",null).create();
        dialog.setOnShowListener(v->{
            form.requestFocus();
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
                try{
                    if(id.getText().toString().trim().isEmpty()||key.getText().toString().trim().isEmpty()){
                        error.setText("터널 ID와 API 키를 모두 입력하세요. 기존 설정을 유지하려면 닫기를 누르세요.");return;
                    }
                    Config.store(this,new JSONObject().put("tunnel_id",id.getText().toString().trim()).put("api_key",key.getText().toString().trim()));
                    key.setText("");id.setText("");dialog.dismiss();restart();
                }catch(Exception e){error.setText("저장 실패: 터널 ID와 API 키를 확인하세요.");}
            });
        });
        dialog.show();
        android.util.Log.i("VmosHost","SETTINGS_DIALOG_OPEN");
    }
    @Override protected void onResume(){super.onResume();timer.removeCallbacks(refreshTask);timer.post(refreshTask);}
    @Override protected void onPause(){timer.removeCallbacks(refreshTask);super.onPause();}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private LinearLayout card(LinearLayout parent){LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(dp(16),dp(16),dp(16),dp(16));l.setBackground(rounded(Color.WHITE,16));LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(14);parent.addView(l,p);return l;}
    private TextView label(LinearLayout l,String value,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setLineSpacing(dp(3),1);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);l.addView(t,p);return t;}
    private Button button(LinearLayout l,String title,boolean primary,Runnable r){Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextSize(15);b.setTextColor(primary?Color.WHITE:INK);b.setBackgroundTintList(ColorStateList.valueOf(primary?BLUE:0xffe7edf5));b.setMinHeight(dp(48));b.setOnClickListener(v->r.run());l.addView(b,new LinearLayout.LayoutParams(-1,-2));return b;}
    private void refresh(){
        boolean configured=new File(getFilesDir(),"config.enc").isFile()||new File(getFilesDir(),"bootstrap.json").isFile();
        boolean enabled=prefs.getBoolean("enabled",false);
        String code=prefs.getString("status","STOPPED");
        if(!enabled&&!code.startsWith("CONFIG_FAILED"))code="STOPPED";
        long stamp=prefs.getLong("status_time",0);
        boolean stale=enabled&&stamp>0&&System.currentTimeMillis()-stamp>90000;
        update(badge,HostStatus.title(code,configured));
        badge.setTextColor(code.equals("NATIVE_TUNNEL_READY")&&!stale?0xff167344:code.startsWith("HOST_RETRY")||code.startsWith("CONFIG_FAILED")?0xffad4c12:INK);
        update(guide,HostStatus.guide(code,configured)+(stale?"\n최근 상태 갱신이 없습니다. 연결 시작을 눌러 확인하세요.":""));
        update(details,"진단 코드: "+code);
        update(configState,configured?"연결 정보: 저장됨 · API 키는 표시하지 않습니다.":"연결 정보: 없음 · 고급 설정에서 등록하세요.");
        startButton.setEnabled(configured);stopButton.setEnabled(enabled);
    }
    private static void update(TextView v,String value){if(!value.contentEquals(v.getText()))v.setText(value);}
    private void start(){prefs.edit().putBoolean("enabled",true).putString("status","STARTING").putLong("status_time",System.currentTimeMillis()).apply();startForegroundService(new Intent(this,HostService.class));refresh();}
    private void restart(){stopService(new Intent(this,HostService.class));timer.postDelayed(this::start,600);}
}
