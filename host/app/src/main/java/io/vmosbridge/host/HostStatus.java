package io.vmosbridge.host;
final class HostStatus {
 static String title(String s,boolean configured){
  if(s.equals("STOPPED"))return configured?"연결 중지됨":"설정 필요";
  if(s.startsWith("CONFIG_FAILED")||s.equals("TUNNEL_AUTH_ERROR"))return "연결 정보 확인 필요";
  if(s.startsWith("HOST_RETRY")||s.equals("TUNNEL_NETWORK_RETRY")||s.equals("TUNNEL_PROCESS_EXITED"))return "연결 복구 중";
  if(s.equals("NATIVE_TUNNEL_READY"))return "연결 완료";
  return "연결 준비 중";
 }
 static String phase(String s){
  if(s.equals("NATIVE_TUNNEL_READY"))return "기기 확인 완료  ·  보안 연결 정상";
  if(s.startsWith("HOST_RETRY")||s.equals("TUNNEL_NETWORK_RETRY"))return "네트워크 및 서비스 재확인";
  if(s.startsWith("TUNNEL")||s.equals("NATIVE_BINARY_IN_APP_PASS"))return "3 / 3  보안 연결 확인";
  if(s.startsWith("LOCAL_MCP"))return "2 / 3  기기 기능 검사";
  return "1 / 3  연결 환경 확인";
 }
 static String guide(String s,boolean configured){
  if(s.equals("STOPPED"))return configured?"저장된 연결 정보로 시작할 수 있습니다.":"연결 설정에서 발급받은 정보를 등록하세요.";
  if(s.startsWith("CONFIG_FAILED")||s.equals("TUNNEL_AUTH_ERROR"))return "연결 설정에서 인증 정보를 확인하세요.";
  if(s.equals("NATIVE_TUNNEL_READY"))return "원격 기기 연결 서비스가 정상 작동 중입니다.";
  if(s.startsWith("HOST_RETRY")||s.equals("TUNNEL_NETWORK_RETRY")||s.equals("TUNNEL_PROCESS_EXITED"))return "연결이 원활하지 않아 자동으로 복구하고 있습니다.";
  return "기기와 보안 연결을 확인하고 있습니다.";
 }
}
