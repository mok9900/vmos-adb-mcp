package io.vmosbridge.host;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Local, owner-visible, bounded diagnostic console. No command history on disk. */
public final class DiagnosticActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy=new AtomicBoolean();
    private int token;
    private Spinner commands,source,level;
    private TextView status,output;
    private EditText term,host,port;
    private Button watch;
    private boolean watching;

    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        Design design=new Design(this);
        LinearLayout root=design.root();
        design.text(root,"기기 진단",26,Design.INK,true);
        design.text(root,"이 화면을 벗어나면 조회를 멈추고 결과를 지웁니다.",13,Design.MUTED,false);
        LinearLayout shell=design.card(root);
        design.text(shell,"ADB Shell",17,Design.INK,true);
        commands=spinner(shell,DeviceReads.LOCAL_COMMANDS);
        design.button(shell,"진단 명령 실행",true,()->{
            String command=(String)commands.getSelectedItem();
            start(command,()->DeviceReads.read(LocalAdb.get(this),command),false);
        });
        LinearLayout log=design.card(root);
        design.text(log,"Logcat",17,Design.INK,true);
        source=spinner(log,new String[]{"VMOS Connect","VMOS Network"});
        level=spinner(log,new String[]{"오류 이상","경고 이상","정보 이상"});
        term=design.field(log,"검색어","최근 100행 안에서 찾기",InputType.TYPE_CLASS_TEXT);
        term.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});
        design.button(log,"로그 조회",false,()->logs(false));
        watch=design.button(log,"3초마다 새로고침",false,()->{if(watching)stop();else logs(true);});
        LinearLayout tcp=design.card(root);
        design.text(tcp,"TCP 연결",17,Design.INK,true);
        design.text(tcp,"관리 경로에서 허가된 서버 하나를 확인합니다.",13,Design.MUTED,false);
        host=design.field(tcp,"주소","서버 이름 또는 IPv4",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        port=design.field(tcp,"포트","443",InputType.TYPE_CLASS_NUMBER);
        design.button(tcp,"연결 확인",false,()->{
            String destination=host.getText().toString().trim();
            int n;
            try{n=Integer.parseInt(port.getText().toString());}
            catch(NumberFormatException ex){port.setError("포트를 입력하세요.");return;}
            if(n<1||n>65535){port.setError("1~65535 사이의 값이 필요합니다.");return;}
            if(!destination.matches("[A-Za-z0-9.-]{1,253}")){host.setError("서버 주소를 확인하세요.");return;}
            start("TCP",()->{
                TcpDiagnostics.Result result=TcpDiagnostics.probe(destination,n);
                return (result.ok()?"TCP 연결 성공":"TCP 연결 실패")+" · "+result.status()+"\n프록시 인증과 앱 경로는 별도 검사입니다.";
            },false);
        });
        LinearLayout result=design.card(root);
        status=design.text(result,"조회 결과",16,Design.INK,true);
        output=design.text(result,"실행할 항목을 선택하세요.",13,Design.MUTED,false);
        output.setTextIsSelectable(true);
        output.setSaveEnabled(false);
        design.button(result,"조회 중지 및 결과 지우기",false,this::stop);
    }
    private Spinner spinner(LinearLayout parent,String[] items){
        Spinner s=new Spinner(this);
        s.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,items));
        parent.addView(s);
        return s;
    }
    private void logs(boolean continuous){
        String filter=term.getText().toString();
        String app=source.getSelectedItemPosition()==0?"connect":"network";
        String priority=new String[]{"E","W","I"}[level.getSelectedItemPosition()];
        start("Logcat",()->DeviceReads.logs(LocalAdb.get(this),app,priority,100,filter),continuous);
    }
    private void start(String label,Callable<String> task,boolean continuous){
        if(!busy.compareAndSet(false,true)){
            Toast.makeText(this,"이전 조회가 끝난 뒤 다시 시도하세요.",Toast.LENGTH_SHORT).show();return;
        }
        int current=++token;
        ui.removeCallbacksAndMessages(null);
        watching=continuous;
        watch.setText(watching?"새로고침 중지":"3초마다 새로고침");
        status.setText(label+" · 확인 중");
        output.setText("");
        status.post(()->status.requestRectangleOnScreen(new android.graphics.Rect(0,0,status.getWidth(),status.getHeight()+120)));
        long began=SystemClock.elapsedRealtime();
        worker.execute(()->{
            String data;
            boolean success;
            try{data=task.call();success=true;}
            catch(Exception error){data="연결과 접근 권한을 확인하세요. ("+error.getClass().getSimpleName()+")";success=false;}
            String body=data.isEmpty()?"일치하는 결과가 없습니다.":data;
            boolean ok=success;
            long elapsed=SystemClock.elapsedRealtime()-began;
            ui.post(()->{
                busy.set(false);
                if(current!=token||isFinishing()||isDestroyed())return;
                status.setText(label+" · "+elapsed+" ms"+(ok?"":" · 조회 실패"));
                output.setText(body);
                if(watching&&ok)ui.postDelayed(repeat,3000);
                else if(watching){watching=false;watch.setText("3초마다 새로고침");}
            });
        });
    }
    private void stop(){
        token++;watching=false;
        ui.removeCallbacks(repeat);
        watch.setText("3초마다 새로고침");
        status.setText("조회 중지됨");output.setText("");
    }
    private final Runnable repeat=()->{if(watching)logs(true);};
    @Override protected void onPause(){stop();super.onPause();}
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}