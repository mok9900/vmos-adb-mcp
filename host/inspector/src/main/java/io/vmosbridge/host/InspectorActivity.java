package io.vmosbridge.host;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;

public final class InspectorActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);
        TextView view=new TextView(this);
        int padding=Math.round(20*getResources().getDisplayMetrics().density);
        view.setPadding(padding,padding,padding,padding);
        view.setTextSize(15);
        view.setTextIsSelectable(true);
        if(android.os.Build.VERSION.SDK_INT>=30) scroll.setOnApplyWindowInsetsListener((widget,insets)->{
            android.graphics.Insets safe=insets.getInsets(android.view.WindowInsets.Type.systemBars());
            widget.setPadding(safe.left,safe.top,safe.right,safe.bottom);return insets;
        });
        String details;
        try { details=PackageIdentity.all(this).toString(2); }
        catch(Exception e) { details="서명 정보를 확인할 수 없습니다: "+e.getClass().getSimpleName(); }
        view.setText("VMOS 공개 서명 정보\n이 도구는 연결이나 설정을 바꾸지 않습니다.\n\n"+details);
        scroll.addView(view);
        setContentView(scroll);
    }
}
