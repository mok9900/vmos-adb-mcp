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
 private TextView state,count,activeCount;
 private Design design;
 private final Set<String> chosen=new HashSet<>();
 private String lastSavedApps="";
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final Runnable refresh=new Runnable(){public void run(){refreshStatus();refreshSelection();update(count,"선택된 앱  "+chosen.size()+"개");handler.postDelayed(this,1000);}};
 @Override public void onCreate(Bundle b){
  super.onCreate(b);design=new Design(this);LinearLayout root=design.root();
  design.text(root,"VMOS Network",27,Design.INK,true);
  design.text(root,"프록시 및 적용 범위",14,Design.MUTED,false);
  String build=getString(R.string.vmos_source_build);
  String version;
  try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
  catch(PackageManager.NameNotFoundException missing){version="";}
  design.text(root,version+"   ·   "+build.substring(0,Math.min(build.length(),10)),12,Design.MUTED,false);
  LinearLayout summary=design.card(root);
  design.text(summary,"프록시 상태",13,Design.MUTED,true);
  state=design.text(summary,"연결 중지됨",23,Design.INK,true);
  activeCount=design.text(summary,"현재 적용  0개",13,Design.MUTED,false);
  design.button(summary,"저장하고 연결",true,()->save(true));
  design.button(summary,"연결 중지",false,()->ProxyService.request(this,false));
  design.button(summary,"이 프로필 전체 IPv4 프록시 연결",false,this::confirmWholeProfile);
  design.button(summary,"저장된 프록시 연결 검사",false,()->ProbeDialog.run(this,false));
  design.button(summary,"외부 IPv4 비교",false,()->ProbeDialog.consent(this));
  LinearLayout l=design.card(root);
  design.text(l,"서버 설정",17,Design.INK,true);
  design.text(l,"프록시 유형",13,Design.INK,true);
  type=new Spinner(this);type.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"SOCKS5","HTTP CONNECT"}));type.setMinimumHeight(design.dp(46));l.addView(type);
  host=design.field(l,"서버 주소","IP 또는 도메인",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
  port=design.field(l,"포트","1080",InputType.TYPE_CLASS_NUMBER);
  user=design.field(l,"사용자 이름 (선택)","사용자 이름",InputType.TYPE_CLASS_TEXT);
  password=design.field(l,"비밀번호 (선택)","비밀번호",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
  design.button(l,"프록시 정보 한 번에 입력",false,this::quickInput);
  LinearLayout apps=design.card(root);
  design.text(apps,"적용 앱",17,Design.INK,true);
  count=design.text(apps,"선택된 앱  0개",15,Design.INK,true);
  design.text(apps,"선택 앱 모드에서만 이 목록이 적용됩니다. 기기 관리 앱은 보호 대상입니다.",13,Design.MUTED,false);
  design.button(apps,"적용 앱 선택",false,this::choose);
  design.button(apps,"설정 저장",false,()->save(false));
  design.button(apps,"연결 도움말",false,()->new AlertDialog.Builder(this).setTitle("연결 도움말").setMessage("외부 프록시 서버 정보를 입력하고 적용 앱을 선택하세요. 최초 연결 시 Android VPN 승인이 필요합니다. 다른 VPN과 동시에 사용할 수 없습니다. 앱별 설정 변경 시 네트워크가 잠시 끊길 수 있습니다. HTTP CONNECT는 TCP용이며 UDP·IPv6 지원에 제한이 있습니다. VPN 적용 상태는 외부 IP 검증 결과와 다를 수 있습니다.").setPositiveButton("닫기",null).show());
  try{JSONObject c=Config.load(this);if(c!=null){type.setSelection(c.getString("type").equals("http")?1:0);host.setText(c.getString("host"));port.setText(""+c.getInt("port"));user.setText(c.optString("user"));password.setText(c.optString("password"));JSONArray a=c.getJSONArray("apps");lastSavedApps=a.toString();for(int i=0;i<a.length();i++)if(!Config.excluded(a.getString(i)))chosen.add(a.getString(i));}}catch(Exception e){state.setText("저장 정보 읽기 실패");}
 }
 private void refreshStatus(){
  var pref=getSharedPreferences("state",0);String s=pref.getString("status","연결 중지됨");boolean live=ProxyService.isRunning();int n=0;
  try{if(live)n=new JSONArray(pref.getString("active_apps","[]")).length();}catch(Exception ignored){}
  if(!live&&s.contains("적용 중"))s="현재 연결 미확인";
  update(state,s);state.setTextColor(live?Design.BLUE:s.contains("오류")||s.contains("종료")?Design.AMBER:Design.INK);
  update(activeCount,live&&ProxyService.isWholeApplied()?"프로필 전체 IPv4 · 관리 앱 제외 · 경로 미검증":"현재 적용  "+n+"개"+(live?" · 외부 IP 확인 필요":""));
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
  new AlertDialog.Builder(this).setTitle("적용 앱 선택").setMultiChoiceItems(labels,checked,(d,i,v)->checked[i]=v).setNegativeButton("취소",null).setPositiveButton("적용",(d,w)->{chosen.clear();for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(apps.get(i).packageName);}).show();
 }
 private void confirmWholeProfile(){
  if(ProxyService.isRunning()||ProxyService.isWholeProfileBusy()){
   Toast.makeText(this,"현재 프록시를 중지한 뒤 적용 범위를 변경하세요.",Toast.LENGTH_SHORT).show();return;
  }
  new AlertDialog.Builder(this).setTitle("프로필 전체 IPv4 연결")
   .setMessage("저장된 프록시를 이 Android 프로필의 앱에 적용합니다. VMOS 관리 앱과 같은 UID의 앱은 제외합니다. IPv6 프록시는 지원하지 않습니다. 이번 연결에만 적용됩니다.")
   .setNegativeButton("취소",null).setPositiveButton("확인", (dialog,which)->{
    try{
     if(Config.load(this)==null){Toast.makeText(this,"프록시 설정을 먼저 저장하세요.",Toast.LENGTH_SHORT).show();return;}
     Intent permission=VpnService.prepare(this);
     if(permission!=null)startActivityForResult(permission,82);else ProxyService.requestWholeOnce(this);
    }catch(Exception e){Toast.makeText(this,"저장된 프록시를 읽지 못했습니다.",Toast.LENGTH_SHORT).show();}
   }).show();
 }
 private void save(boolean connect){
  if(connect&&ProxyService.isWholeProfileBusy()){
   Toast.makeText(this,"프로필 전체 연결을 먼저 중지하세요.",Toast.LENGTH_SHORT).show();return;
  }
  try{JSONObject j=new JSONObject().put("type",type.getSelectedItemPosition()==0?"socks5":"http").put("host",host.getText().toString().trim()).put("port",Integer.parseInt(port.getText().toString().trim())).put("user",user.getText().toString()).put("password",password.getText().toString()).put("apps",new JSONArray(chosen));Config.save(this,j);
   if(connect&&chosen.isEmpty()){Toast.makeText(this,"적용할 앱을 선택하세요.",Toast.LENGTH_SHORT).show();return;}if(connect){Intent permission=VpnService.prepare(this);if(permission!=null)startActivityForResult(permission,81);else ProxyService.request(this,true);}else Toast.makeText(this,"저장 완료",Toast.LENGTH_SHORT).show();
  }catch(Exception e){Toast.makeText(this,"서버 주소, 포트, 인증 정보 및 적용 앱을 확인하세요.",Toast.LENGTH_LONG).show();}
 }
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result==RESULT_OK){if(request==81)ProxyService.request(this,true);else if(request==82)ProxyService.requestWholeOnce(this);}}
 @Override protected void onResume(){super.onResume();handler.removeCallbacks(refresh);handler.post(refresh);}
 @Override protected void onPause(){handler.removeCallbacks(refresh);super.onPause();}
}
