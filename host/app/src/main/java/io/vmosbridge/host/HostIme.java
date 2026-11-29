package io.vmosbridge.host;
import android.inputmethodservice.InputMethodService;
import android.view.inputmethod.*;
import android.view.View;
import android.widget.*;
import android.text.InputType;
import android.os.*;
import java.util.concurrent.*;

public final class HostIme extends InputMethodService {
    private static volatile HostIme active;
    @Override public void onStartInput(EditorInfo info,boolean restarting){super.onStartInput(info,restarting);active=this;}
    @Override public void onFinishInput(){if(active==this)active=null;super.onFinishInput();}
    @Override public void onDestroy(){if(active==this)active=null;super.onDestroy();}
    @Override public View onCreateInputView(){
        LinearLayout l=new LinearLayout(this);l.setOrientation(1);
        TextView t=new TextView(this);t.setText("VMOS MCP 한글 입력 · 원격 입력 전용");l.addView(t);
        Button b=new Button(this);b.setText("기본 키보드로 전환");b.setOnClickListener(v->getSystemService(InputMethodManager.class).showInputMethodPicker());l.addView(b);return l;
    }
    static void commit(String value)throws Exception{
        HostIme ime=active;if(ime==null)throw new IllegalStateException("Select MCP keyboard and focus a text field");
        FutureTask<Boolean> f=new FutureTask<>(()->{
            if(active!=ime)return false;
            EditorInfo e=ime.getCurrentInputEditorInfo();InputConnection ic=ime.getCurrentInputConnection();
            if(e==null||ic==null||e.inputType==0)return false;
            int cls=e.inputType&InputType.TYPE_MASK_CLASS, v=e.inputType&InputType.TYPE_MASK_VARIATION;
            if((cls==InputType.TYPE_CLASS_TEXT&&(v==InputType.TYPE_TEXT_VARIATION_PASSWORD||v==InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD||v==InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))||(cls==InputType.TYPE_CLASS_NUMBER&&v==InputType.TYPE_NUMBER_VARIATION_PASSWORD))return false;
            return ic.commitText(value,1);
        });
        new Handler(Looper.getMainLooper()).post(f);
        try{if(!f.get(5,TimeUnit.SECONDS))throw new IllegalStateException("No editable non-password field");}catch(TimeoutException e){f.cancel(false);throw e;}
    }
}
