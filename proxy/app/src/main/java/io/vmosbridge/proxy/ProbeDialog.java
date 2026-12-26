package io.vmosbridge.proxy;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.Toast;
import org.json.JSONObject;
import java.util.concurrent.atomic.AtomicBoolean;

final class ProbeDialog {
    static void consent(Activity a){
        new AlertDialog.Builder(a).setTitle("외부 IPv4 비교")
            .setMessage("기본 연결과 저장한 프록시를 통해 api.ipify.org에 한 번씩 접속합니다. 이 서비스에는 각 연결의 외부 IP가 보입니다.\n\n저장 전 변경 사항은 반영되지 않습니다. 다른 앱의 VPN 경유 여부는 별도 확인이 필요합니다.")
            .setNegativeButton("취소",null)
            .setPositiveButton("비교 시작",(d,w)->run(a,true)).show();
    }
    static void run(Activity a,boolean compare){
        AtomicBoolean cancelled=new AtomicBoolean();
        AlertDialog wait=new AlertDialog.Builder(a).setTitle(compare?"외부 IPv4 비교":"연결 검사")
            .setMessage("저장된 설정으로 응답을 확인하고 있습니다.")
            .setNegativeButton("결과 받지 않기",(d,w)->cancelled.set(true))
            .setOnCancelListener(d->cancelled.set(true)).show();
        new Thread(()->{
            try{
                long gen=IpShare.generation();
                Network current=IpShare.network(a);
                JSONObject cfg=Config.load(a);
                JSONObject result=cfg==null?new JSONObject().put("ok",false).put("error","NO_PROFILE"):
                    compare?Diagnostics.compare(cfg):Diagnostics.test(cfg,cfg.getString("type"));
                IpShare.Receipt receipt=new IpShare.Receipt(current,gen,result);
                a.runOnUiThread(()->{
                    if(cancelled.get()||a.isFinishing()||a.isDestroyed())return;
                    wait.dismiss();
                    if(gen!=IpShare.generation()||!java.util.Objects.equals(current,IpShare.network(a))){
                        Toast.makeText(a,"검사 중 연결이 바뀌었습니다. 다시 확인하세요.",Toast.LENGTH_LONG).show();
                        return;
                    }
                    if(compare) display(a,receipt);
                    else diagnostic(a,result);
                });
            }catch(Exception e){
                a.runOnUiThread(()->{
                    if(cancelled.get()||a.isFinishing()||a.isDestroyed())return;
                    wait.dismiss();
                    Toast.makeText(a,"검사를 마치지 못했습니다. 저장된 설정을 확인하세요.",Toast.LENGTH_LONG).show();
                });
            }
        },"network-check").start();
    }
    private static void diagnostic(Activity a,JSONObject r){
        String stage=r.optString("failed_stage","");
        boolean ok=r.optBoolean("ok");
        String title=ok?"HTTPS 응답 확인":switch(stage){
            case "DNS" -> "서버 주소 확인 필요";
            case "TCP" -> "서버 연결 실패";
            case "AUTH" -> "인증 확인 필요";
            case "PROTOCOL" -> "프록시 응답 형식 오류";
            case "CONNECT" -> "목적지 연결 실패";
            case "TLS" -> "TLS 연결 실패";
            case "HTTPS" -> "HTTPS 응답 오류";
            default -> "검사를 완료하지 못했습니다";
        };
        String auth=switch(r.optString("auth_status")){
            case "credentials_verified" -> "사용자 인증 성공";
            case "rejected","rejected_or_unsupported" -> "거부 또는 미지원";
            case "no_acceptable_method" -> "지원 방식 불일치";
            case "required" -> "인증 필요";
            case "not_required_for_connect","not_requested" -> "인증 요청 없음";
            case "credentials_sent_connect_accepted" -> "인증 정보 전송 후 연결 허용";
            default -> "미확인";
        };
        String message=switch(r.optString("error")){
            case "NO_PROFILE" -> "프록시 설정을 먼저 저장하세요.";
            case "PROBE_BUSY" -> "진행 중인 검사가 끝난 뒤 다시 시도하세요.";
            case "DEADLINE" -> "응답 시간이 초과되었습니다.";
            default -> ("http".equals(r.optString("protocol"))?"HTTP CONNECT":"SOCKS5")
                +"   ·   "+r.optLong("elapsed_ms")+" ms\n\n"
                +"서버 응답     "+(r.optBoolean("tcp")?"연결됨":"미확인")
                +"\n인증             "+auth
                +"\n목적지         "+(r.optBoolean("connect")?"연결됨":"미확인")
                +"\nHTTPS         "+(r.has("https_status")?r.optInt("https_status"):"미확인")
                +"\n\n저장한 프록시를 검사했습니다. 적용 앱의 통신 경로는 별도 확인이 필요합니다.";
        };
        new AlertDialog.Builder(a).setTitle(title).setMessage(message)
            .setNeutralButton("상세 기록",(d,w)->new AlertDialog.Builder(a)
                .setTitle("진단 기록").setMessage(r.toString()).setPositiveButton("닫기",null).show())
            .setPositiveButton("닫기",null).show();
    }
    private static String path(JSONObject result,String label,String field){
        JSONObject part=result.optJSONObject(field);
        if(part==null)return label+"  ·  미측정";
        String detail=part.optBoolean("ok")?part.optString("ip"):part.optString("failed_stage")+" 단계 실패";
        return label+"\n"+detail+"   ·   "+part.optLong("elapsed_ms")+" ms";
    }
    private static void display(Activity a,IpShare.Receipt receipt){
        JSONObject r=receipt.result;
        String title=switch(r.optString("comparison")){
            case "same_exit" -> "외부 IP가 같습니다";
            case "different_exit" -> "외부 IP가 다릅니다";
            default -> "비교를 완료하지 못했습니다";
        };
        String message=path(r,"기본 연결","baseline")+"\n\n"+path(r,"저장한 프록시","explicit_proxy")
            +"\n\nNetwork 앱에서 측정했습니다. 다른 앱의 경로를 보증하지 않습니다.";
        if(r.has("error"))message=switch(r.optString("error")){
            case "NO_PROFILE" -> "프록시 설정을 먼저 저장하세요.";
            case "PROBE_BUSY" -> "이전 검사가 끝난 뒤 다시 시도하세요.";
            default -> "검사 시간이 초과되었습니다.";
        };
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle(title)
            .setNegativeButton("닫기",null);
        if(receipt.usable(a)){
            message+="\n\n공유를 누르면 연결된 VMOSADB가 측정 후 30초 안에 두 주소를 한 번 읽을 수 있습니다.";
            builder.setPositiveButton("한 번 공유",(d,w)->Toast.makeText(a,
                IpShare.grant(a,receipt)?"VMOSADB에서 지금 조회하세요.":"만료됐거나 연결이 변경됐습니다.",Toast.LENGTH_LONG).show());
        }
        AlertDialog dialog=builder.setMessage(message).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        Handler timer=new Handler(Looper.getMainLooper());
        Runnable close=dialog::dismiss;
        timer.postDelayed(close,Math.max(0,receipt.remaining()));
        dialog.setOnDismissListener(d->timer.removeCallbacks(close));
    }
}