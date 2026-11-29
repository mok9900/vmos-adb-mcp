package io.vmosbridge.host;
final class HostStatus {
    static String title(String s,boolean configured){
        if(s.equals("STOPPED"))return configured?"연결 중지됨":"초기 설정 필요";
        if(s.startsWith("CONFIG_FAILED"))return "연결 정보 오류";
        if(s.startsWith("HOST_RETRY"))return "연결 복구 중";
        switch(s){
            case "STARTING":return "연결 준비 중";
            case "CONFIG_ENCRYPTED":return "연결 정보 확인 완료";
            case "LOCAL_ADB_READY":return "내부 ADB 연결 완료";
            case "LOCAL_MCP_LISTENING":return "MCP 서버 시작 완료";
            case "LOCAL_MCP_DEVICE_INFO_PASS":return "기기 정보 테스트 완료";
            case "LOCAL_MCP_SCREENSHOT_PASS":return "화면 캡처 테스트 완료";
            case "NATIVE_BINARY_IN_APP_PASS":return "터널 실행 파일 확인 완료";
            case "TUNNEL_PROCESS_STARTED":return "OpenAI 터널 연결 중";
            case "TUNNEL_NETWORK_RETRY":return "OpenAI 서버 재연결 중";
            case "NATIVE_TUNNEL_READY":return "터널 연결 준비 완료";
            case "TUNNEL_PROCESS_EXITED":return "터널 연결 종료";
            default:return "연결 상태 확인 중";
        }
    }
    static String guide(String s,boolean configured){
        if(s.equals("STOPPED"))return configured?"연결 시작을 누르면 저장된 정보로 연결합니다.":"고급 설정을 열고 터널 ID와 실행용 API 키를 등록하세요.";
        if(s.startsWith("CONFIG_FAILED"))return "고급 설정에서 터널 ID와 API 키를 확인하고 저장하세요.";
        if(s.startsWith("HOST_RETRY_ADB"))return "내부 ADB에 다시 연결 중입니다. 반복되면 VMOS 디버깅 상태를 확인하세요.";
        if(s.startsWith("HOST_RETRY_MCP"))return "내부 제어 기능 검사에 실패했습니다. 자동 재시도 중이며 인증 정보를 다시 입력할 필요는 없습니다.";
        if(s.startsWith("HOST_RETRY_BINARY"))return "터널 실행 파일 검사 실패입니다. 앱 업데이트가 필요할 수 있습니다.";
        if(s.startsWith("HOST_RETRY_TUNNEL"))return "터널에 다시 연결 중입니다. 인터넷 연결과 기존 터널 상태를 확인하세요.";
        if(s.startsWith("HOST_RETRY"))return "자동 재시도 중입니다. 반복되면 아래 진단 코드를 개발자에게 알려주세요.";
        if(s.equals("NATIVE_TUNNEL_READY"))return "터널 준비 상태입니다. ChatGPT에서 실제 기기 정보 조회 또는 화면 캡처를 실행해 최종 확인하세요.";
        if(s.equals("TUNNEL_NETWORK_RETRY"))return "OpenAI 서버와 통신이 끊겼습니다. 자동으로 복구합니다.";
        if(s.equals("TUNNEL_PROCESS_EXITED"))return "자동으로 다시 연결합니다.";
        return "자동 연결 및 자체 검사를 진행 중입니다. 별도로 입력할 필요가 없습니다.";
    }
}
