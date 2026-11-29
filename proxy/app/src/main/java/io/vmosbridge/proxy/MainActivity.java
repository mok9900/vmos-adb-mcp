package io.vmosbridge.proxy;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.VpnService;
import android.os.*;
import android.widget.*;
import android.view.*;
import android.text.InputType;
import org.json.*;
import java.util.*;

public final class MainActivity extends Activity {
 private EditText host,port,user,password;private Spinner type;
 private TextView state,count;
 private final Set<String> chosen=new HashSet<>();
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final Runnable refresh=new Runnable(){public void run(){state.setText(getSharedPreferences("state",0).getString("status","연결 중지됨"));count.setText("프록시 적용 대상: "+chosen.size()+"개");handler.postDelayed(this,1000);}};
 @Override public void onCreate(Bundle b){
  super.onCreate(b);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
  ScrollView scroll=new ScrollView(this);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(28,28,28,40);l.setFocusableInTouchMode(true);scroll.addView(l);
  label(l,"VMOS 프록시 관리자",26);state=label(l,"연결 중지됨",18);
  label(l,"MCP 호스트는 항상 직접 연결됩니다. 선택한 앱만 프록시를 사용합니다.",15);
  label(l,"보호 대상: VMOS MCP 호스트 · 진단 앱 · 프록시 관리자",14);
  type=new Spinner(this);type.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"SOCKS5","HTTP CONNECT"}));l.addView(type);
  host=field(l,"프록시 주소 (IP 또는 도메인)",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
  port=field(l,"포트",InputType.TYPE_CLASS_NUMBER);
  user=field(l,"사용자 이름 (선택)",InputType.TYPE_CLASS_TEXT);
  password=field(l,"비밀번호 (선택)",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
  count=label(l,"프록시 적용 대상: 0개",16);
  button(l,"프록시 적용 앱 선택",this::choose);
  button(l,"설정 저장",()->save(false));
  button(l,"저장하고 연결",()->save(true));
  button(l,"연결 중지",()->stopService(new Intent(this,ProxyService.class)));
  label(l,"OWLPROXY에서 발급받은 서버 주소·포트·인증 정보를 입력하세요. 원래 OwlProxy 앱은 연결을 끈 상태로 사용하세요. 연결 중에는 선택 목록을 바꾸려면 먼저 중지한 뒤 다시 연결하세요.",14);
  label(l,"HTTP CONNECT는 TCP만 지원합니다. UDP·IPv6 지원은 제한되며 실제 IP 및 DNS 경로는 연결 후 확인해야 합니다.",14);
  setContentView(scroll);l.requestFocus();
  try{JSONObject c=Config.load(this);if(c!=null){type.setSelection(c.getString("type").equals("http")?1:0);host.setText(c.getString("host"));port.setText(""+c.getInt("port"));user.setText(c.optString("user"));password.setText(c.optString("password"));JSONArray a=c.getJSONArray("apps");for(int i=0;i<a.length();i++)if(!Config.excluded(a.getString(i)))chosen.add(a.getString(i));}}catch(Exception e){state.setText("저장 정보 읽기 실패");}
 }
 private TextView label(LinearLayout l,String text,int size){TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setPadding(0,12,0,12);l.addView(v);return v;}
 private EditText field(LinearLayout l,String hint,int input){EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);e.setInputType(input);l.addView(e);return e;}
 private void button(LinearLayout l,String title,Runnable r){Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setOnClickListener(v->r.run());l.addView(b);}
 private void choose(){
  PackageManager pm=getPackageManager();List<ApplicationInfo> apps=new ArrayList<>(pm.getInstalledApplications(0));apps.removeIf(a->Config.excluded(a.packageName)||pm.getLaunchIntentForPackage(a.packageName)==null);
  apps.sort(Comparator.comparing(a->pm.getApplicationLabel(a).toString(),String.CASE_INSENSITIVE_ORDER));
  String[] labels=new String[apps.size()];boolean[] checked=new boolean[apps.size()];
  for(int i=0;i<apps.size();i++){ApplicationInfo a=apps.get(i);labels[i]=pm.getApplicationLabel(a)+"\n"+a.packageName;checked[i]=chosen.contains(a.packageName);}
  new AlertDialog.Builder(this).setTitle("프록시를 사용할 앱").setMultiChoiceItems(labels,checked,(d,i,v)->checked[i]=v).setNegativeButton("취소",null).setPositiveButton("적용",(d,w)->{chosen.clear();for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(apps.get(i).packageName);}).show();
 }
 private void save(boolean connect){
  try{JSONObject j=new JSONObject().put("type",type.getSelectedItemPosition()==0?"socks5":"http").put("host",host.getText().toString().trim()).put("port",Integer.parseInt(port.getText().toString().trim())).put("user",user.getText().toString()).put("password",password.getText().toString()).put("apps",new JSONArray(chosen));Config.save(this,j);
   if(connect){Intent permission=VpnService.prepare(this);if(permission!=null)startActivityForResult(permission,81);else startForegroundService(new Intent(this,ProxyService.class));}else Toast.makeText(this,"저장 완료",Toast.LENGTH_SHORT).show();
  }catch(Exception e){Toast.makeText(this,"서버 주소, 포트, 인증 정보 및 적용 앱을 확인하세요.",Toast.LENGTH_LONG).show();}
 }
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==81&&result==RESULT_OK)startForegroundService(new Intent(this,ProxyService.class));}
 @Override protected void onResume(){super.onResume();handler.removeCallbacks(refresh);handler.post(refresh);}
 @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
}
