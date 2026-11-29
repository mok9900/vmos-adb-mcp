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
 private String lastSavedApps="";
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final Runnable refresh=new Runnable(){public void run(){update(state,getSharedPreferences("state",0).getString("status","연결 중지됨"));refreshSelection();update(count,"프록시 적용 대상: "+chosen.size()+"개");handler.postDelayed(this,1000);}};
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
  button(l,"프록시 정보 한 번에 입력",this::quickInput);
  button(l,"프록시 적용 앱 선택",this::choose);
  button(l,"설정 저장",()->save(false));
  button(l,"저장하고 연결",()->save(true));
  button(l,"연결 중지",()->ProxyService.request(this,false));
  label(l,"임의의 프록시 업체에서 받은 서버 주소·포트·인증 정보를 입력하세요. 다른 VPN 앱이 연결되어 있다면 먼저 연결을 종료하세요. ChatGPT 플러그인에서도 앱별 적용을 변경할 수 있습니다. 변경 시 VPN이 재구성되어 연결이 잠시 끊길 수 있습니다.",14);
  label(l,"HTTP CONNECT는 TCP만 지원합니다. UDP·IPv6 지원은 제한되며 실제 IP 및 DNS 경로는 연결 후 확인해야 합니다.",14);
  setContentView(scroll);l.requestFocus();
  try{JSONObject c=Config.load(this);if(c!=null){type.setSelection(c.getString("type").equals("http")?1:0);host.setText(c.getString("host"));port.setText(""+c.getInt("port"));user.setText(c.optString("user"));password.setText(c.optString("password"));JSONArray a=c.getJSONArray("apps");lastSavedApps=a.toString();for(int i=0;i<a.length();i++)if(!Config.excluded(a.getString(i)))chosen.add(a.getString(i));}}catch(Exception e){state.setText("저장 정보 읽기 실패");}
 }
 private void refreshSelection(){
  try{JSONObject c=Config.load(this);if(c==null)return;JSONArray a=c.getJSONArray("apps");String snapshot=a.toString();if(!snapshot.equals(lastSavedApps)){lastSavedApps=snapshot;chosen.clear();for(int i=0;i<a.length();i++)if(!Config.excluded(a.getString(i)))chosen.add(a.getString(i));}}catch(Exception ignored){}
 }
 private static void update(TextView v,String value){if(!value.contentEquals(v.getText()))v.setText(value);}
 private TextView label(LinearLayout l,String text,int size){TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setPadding(0,12,0,12);l.addView(v);return v;}
 private EditText field(LinearLayout l,String hint,int input){EditText e=new EditText(this);e.setHint(hint);e.setSingleLine(true);e.setInputType(input);l.addView(e);return e;}
 private void button(LinearLayout l,String title,Runnable r){Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setOnClickListener(v->r.run());l.addView(b);}
 private void quickInput(){
  EditText e=new EditText(this);e.setHint("IP:PORT 또는 IP:PORT:ID:PW");e.setSingleLine(true);e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
  AlertDialog d=new AlertDialog.Builder(this).setTitle("프록시 정보 붙여넣기").setMessage("선택한 프로토콜에 맞는 주소를 입력하세요. IPv4/도메인:포트 또는 주소:포트:사용자:비밀번호 형식을 지원합니다.").setView(e).setNegativeButton("취소",null).setPositiveButton("적용",null).create();
  d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
   try{String[] a=e.getText().toString().trim().split(":",4);if(a.length!=2&&a.length!=4)throw new IllegalArgumentException();int n=Integer.parseInt(a[1]);if(n<1||n>65535||!a[0].matches("[A-Za-z0-9][A-Za-z0-9.-]{0,252}"))throw new IllegalArgumentException();host.setText(a[0]);port.setText(a[1]);user.setText(a.length==4?a[2]:"");password.setText(a.length==4?a[3]:"");e.setText("");d.dismiss();}catch(Exception ex){e.setError("주소 및 포트 형식을 확인하세요.");}
  }));d.show();
 }
 private void choose(){
  PackageManager pm=getPackageManager();List<ApplicationInfo> apps=new ArrayList<>(pm.getInstalledApplications(0));apps.removeIf(a->{String[] same=pm.getPackagesForUid(a.uid);return Config.excluded(a.packageName)||pm.getLaunchIntentForPackage(a.packageName)==null||same==null||same.length!=1||!a.packageName.equals(same[0]);});
  apps.sort(Comparator.comparing(a->pm.getApplicationLabel(a).toString(),String.CASE_INSENSITIVE_ORDER));
  String[] labels=new String[apps.size()];boolean[] checked=new boolean[apps.size()];
  for(int i=0;i<apps.size();i++){ApplicationInfo a=apps.get(i);labels[i]=pm.getApplicationLabel(a)+"\n"+a.packageName;checked[i]=chosen.contains(a.packageName);}
  new AlertDialog.Builder(this).setTitle("프록시를 사용할 앱").setMultiChoiceItems(labels,checked,(d,i,v)->checked[i]=v).setNegativeButton("취소",null).setPositiveButton("적용",(d,w)->{chosen.clear();for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(apps.get(i).packageName);}).show();
 }
 private void save(boolean connect){
  try{JSONObject j=new JSONObject().put("type",type.getSelectedItemPosition()==0?"socks5":"http").put("host",host.getText().toString().trim()).put("port",Integer.parseInt(port.getText().toString().trim())).put("user",user.getText().toString()).put("password",password.getText().toString()).put("apps",new JSONArray(chosen));Config.save(this,j);
   if(connect&&chosen.isEmpty()){Toast.makeText(this,"적용할 앱을 선택하세요.",Toast.LENGTH_SHORT).show();return;}if(connect){Intent permission=VpnService.prepare(this);if(permission!=null)startActivityForResult(permission,81);else ProxyService.request(this,true);}else Toast.makeText(this,"저장 완료",Toast.LENGTH_SHORT).show();
  }catch(Exception e){Toast.makeText(this,"서버 주소, 포트, 인증 정보 및 적용 앱을 확인하세요.",Toast.LENGTH_LONG).show();}
 }
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request==81&&result==RESULT_OK)ProxyService.request(this,true);}
 @Override protected void onResume(){super.onResume();handler.removeCallbacks(refresh);handler.post(refresh);}
 @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
}
