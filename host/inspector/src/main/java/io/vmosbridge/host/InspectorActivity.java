package io.vmosbridge.host;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import android.widget.ScrollView;
import android.widget.TextView;

public final class InspectorActivity extends Activity {
    private static final int EXPORT_SIGNERS = 47;
    private String exportJson;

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
        try {
            details=PackageIdentity.all(this).toString(2);
            exportJson=details;
        }
        catch(Exception e) { details="서명 정보를 확인할 수 없습니다: "+e.getClass().getSimpleName(); }
        view.setText("VMOS 공개 서명 정보\n이 도구는 연결이나 설정을 바꾸지 않습니다.\n\n"+details);
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        Button save=new Button(this);
        save.setText("공개 서명 JSON 저장");
        save.setEnabled(exportJson!=null);
        save.setOnClickListener(button -> {
            Intent create=new Intent(Intent.ACTION_CREATE_DOCUMENT);
            create.addCategory(Intent.CATEGORY_OPENABLE);
            create.setType("application/json");
            create.putExtra(Intent.EXTRA_TITLE, "VMOS-public-signatures.json");
            try { startActivityForResult(create, EXPORT_SIGNERS); }
            catch (android.content.ActivityNotFoundException ex) {
                Toast.makeText(this, "파일 저장 앱이 없습니다. 화면 내용을 복사할 수 있습니다.", Toast.LENGTH_LONG).show();
            }
        });
        content.addView(save);
        content.addView(view);
        scroll.addView(content);
        setContentView(scroll);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if(request!=EXPORT_SIGNERS || result!=RESULT_OK || data==null || data.getData()==null || exportJson==null) return;
        try(OutputStream stream=getContentResolver().openOutputStream(data.getData(), "wt")) {
            if(stream==null) throw new IOException("Cannot open destination");
            stream.write((exportJson+"\n").getBytes(StandardCharsets.UTF_8));
        } catch(IOException | SecurityException error) {
            Toast.makeText(this, "저장하지 못했습니다. 앱 설정이나 연결은 변경하지 않았습니다.", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "공개 서명 정보를 저장했습니다.", Toast.LENGTH_SHORT).show();
    }
}
