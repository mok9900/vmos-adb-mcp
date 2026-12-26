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
    private Design design;
    private TextView phase, lastConnection;
    private TextView badge, guide, details, configState;
    private Button startButton, stopButton, settingsButton, networkStatusButton;
    private SharedPreferences prefs;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Runnable refreshTask=new Runnable(){public void run(){refresh();timer.postDelayed(this,1000);}};

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("host",0);
        design=new Design(this);root=design.root();
        design.text(root,"VMOS Connect",27,Design.INK,true);
        design.text(root,"클라우드 기기 연결 관리",14,Design.MUTED,false);
        LinearLayout overview=design.card(root);
        design.text(overview,"연결 상태",13,Design.MUTED,true);
        badge=design.text(overview,"상태 확인 중",24,Design.INK,true);
        guide=design.text(overview,"연결 상태를 확인합니다.",14,Design.MUTED,false);
        phase=design.text(overview,"",12,Design.MUTED,false);
        lastConnection=design.text(overview,"",12,Design.MUTED,false);
        startButton=design.button(overview,"연결",true,()->requestConnection(true));
        stopButton=design.button(overview,"연결 중지",false,()->{
            prefs.edit().putBoolean("enabled",false).putString("status","STOPPED").apply();
            stopService(new Intent(this,HostService.class));refresh();
        });
        LinearLayout settings=design.card(root);
        design.text(settings,"연결 관리",17,Design.INK,true);
        configState=design.text(settings,"",13,Design.MUTED,false);
        settingsButton=design.button(settings,"연결 설정",false,this::openSettings);
        design.button(settings,"기술 정보",false,this::openDiagnostics);
        design.button(settings,"앱 서명 확인",false,this::openPackageIdentity);
        networkStatusButton=design.button(settings,"Network 상태",false,this::openNetworkStatus);
        LinearLayout extras=design.card(root);
        design.text(extras,"입력 및 기기",17,Design.INK,true);
        design.button(extras,"기기 진단 · ADB / Logcat / TCP",false,()->startActivity(new Intent(this,DiagnosticActivity.class)));
        design.button(extras,"한글 입력기 설정",false,()->startActivity(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)));
        design.button(extras,"입력 테스트",false,()->{
            EditText e=new EditText(this);e.setHint("테스트 문구 입력");e.setInputType(InputType.TYPE_CLASS_TEXT);e.setSingleLine(true);
            new AlertDialog.Builder(this).setTitle("입력 테스트").setView(e).setNegativeButton("닫기",null).show();
        });
        design.text(root,"백그라운드 연결은 알림에서 확인할 수 있습니다.",12,Design.MUTED,false);
        details=new TextView(this);
        refresh();
        if(new File(getFilesDir(),"bootstrap.json").exists()||(prefs.getBoolean("enabled",false)&&new File(getFilesDir(),"config.enc").isFile()))requestConnection(false);
    }
    private String getPackageVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException ignored) { return "확인 불가"; }
    }

    private void openNetworkStatus(){
        if(!networkStatusButton.isEnabled())return;
        networkStatusButton.setEnabled(false);
        new Thread(()->{
            String message;
            try{
                getPackageManager().getPackageInfo("io.vmosbridge.proxy",0);
                Bundle b=getContentResolver().call(android.net.Uri.parse("content://io.vmosbridge.proxy.control"),
                        "status",null,Bundle.EMPTY);
                if(b==null||b.getString("json")==null)throw new IllegalStateException();
                JSONObject status=new JSONObject(b.getString("json"));
                if(!status.getBoolean("ok"))throw new IllegalStateException();
                String scope="local_whole_profile_ipv4".equals(status.getString("scope"))
                    ?"이 프로필 전체 IPv4 (관리 앱 제외)":"선택 앱";
                message="프록시 설정: "+(status.getBoolean("configured")?"저장됨":"미설정")
                    +"\nVPN 권한: "+(status.getBoolean("vpn_permission_granted")?"승인됨":"미승인")
                    +"\n실행 상태: "+(status.getBoolean("running")?"실행 중"
                        :status.optBoolean("desired_enabled")?"연결 요청 중":"중지됨")
                    +"\n적용 범위: "+scope
                    +"\n\n이 화면은 현재 상태만 읽습니다. 실제 데이터 전송 성공을 뜻하지 않습니다.";
            }catch(android.content.pm.PackageManager.NameNotFoundException e){
                message="VMOS Network 앱을 찾지 못했습니다.";
            }catch(SecurityException e){
                message="VMOS Network의 권한이 거부되어 상태를 읽을 수 없습니다. 두 앱의 서명과 설치 상태를 확인하세요.";
            }catch(Exception e){
                message="VMOS Network가 현재 상태를 반환하지 않았습니다.";
            }
            final String details=message;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                networkStatusButton.setEnabled(true);
                new AlertDialog.Builder(this).setTitle("Network 상태").setMessage(details)
                    .setPositiveButton("닫기",null).show();
            });
        },"vmos-network-status").start();
    }

    private void openPackageIdentity(){
        String details;
        try {details=PackageIdentity.all(this).toString(2);}
        catch (Exception error) {details="서명 정보를 읽을 수 없습니다: "+error.getClass().getSimpleName();}
        new AlertDialog.Builder(this).setTitle("앱 공개 서명 정보").setMessage(details).setPositiveButton("닫기",null).show();
    }
    private String displayedStatus(boolean enabled){
        String code=prefs.getString("status","STOPPED");
        return !enabled&&!code.startsWith("CONFIG_FAILED") ? "STOPPED" : code;
    }
    private boolean heartbeatStale(boolean enabled,String code){
        if(!enabled)return false;
        long stamp=prefs.getLong("status_time",0);
        if(stamp==0)return code.equals("NATIVE_TUNNEL_READY");
        long age=System.currentTimeMillis()-stamp;
        return age<0||age>90000;
    }
    private void openDiagnostics(){
        boolean enabled=prefs.getBoolean("enabled",false);
        String code=displayedStatus(enabled);
        String last=prefs.getString("diagnostic","-");
        boolean stale=heartbeatStale(enabled,code);
        String display=stale ? "현재 연결 미확인 (마지막 상태: "+code+")" : code;
        long stamp=prefs.getLong("status_time",0);
        String checked=stamp>0?android.text.format.DateFormat.format("MM.dd HH:mm:ss",stamp).toString():"확인 기록 없음";
        new AlertDialog.Builder(this).setTitle("기술 정보").setMessage("서비스: OpenAI Tunnel / MCP\n상태: "+display+"\n마지막 상태 확인: "+checked+"\n최근 진단: "+last+"\n재시도 횟수: "+prefs.getInt("retry_count",0)+"\n버전: "+getPackageVersion()+"\n소스 빌드: "+getString(R.string.vmos_source_build)+"\n인증 정보는 표시하지 않습니다.").setPositiveButton("닫기",null).show();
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
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("연결 설정").setView(scroll).setNegativeButton("닫기",null).setPositiveButton("저장하고 연결",null).create();
        dialog.setOnShowListener(v->{
            form.requestFocus();
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
                try{
                    if(id.getText().toString().trim().isEmpty()||key.getText().toString().trim().isEmpty()){
                        error.setText("터널 ID와 API 키를 모두 입력하세요. 기존 설정을 유지하려면 닫기를 누르세요.");return;
                    }
                    Config.store(this,new JSONObject().put("tunnel_id",id.getText().toString().trim()).put("api_key",key.getText().toString().trim()));
                    key.setText("");id.setText("");dialog.dismiss();requestConnection(true);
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
        String code=displayedStatus(enabled);
        boolean stale=heartbeatStale(enabled,code);
        update(badge,stale?"상태 확인 필요":HostStatus.title(code,configured));
        badge.setTextColor(code.equals("NATIVE_TUNNEL_READY")&&!stale?Design.GREEN:stale||code.startsWith("HOST_RETRY")||code.startsWith("CONFIG_FAILED")?Design.AMBER:Design.INK);
        update(guide,stale?"최근 연결 상태를 확인하지 못했습니다. 다시 연결을 눌러 주세요.":HostStatus.guide(code,configured));
        update(phase,stale?"이전 연결 상태만 저장되어 있습니다.":enabled?HostStatus.phase(code):"");
        long last=prefs.getLong("last_connected_at",0);
        update(lastConnection,last>0?"최근 연결  "+android.text.format.DateFormat.format("MM.dd HH:mm",last):"최근 연결 기록 없음");
        update(configState,configured?"연결 정보 저장됨":"연결 설정이 필요합니다.");
        update(startButton,enabled?"다시 연결":"연결");
        startButton.setEnabled(configured);stopButton.setEnabled(enabled);
    }
    private static void update(TextView v,String value){if(!value.contentEquals(v.getText()))v.setText(value);}
    private void requestConnection(boolean reconnect){
        prefs.edit().putBoolean("enabled",true).apply();
        startForegroundService(new Intent(this,HostService.class).setAction(reconnect?"RECONNECT":"ENSURE"));
        refresh();
    }
}
