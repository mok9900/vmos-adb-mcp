package io.vmosbridge.host;

/** Attribution from code-only observations; never displays native process log messages. */
final class HostFailureDiagnostic {
    private HostFailureDiagnostic() {}

    static String select(String stage, String failure, String observation) {
        if (!"TUNNEL".equals(stage) || !"TUNNEL_NOT_READY".equals(failure)) return failure;
        if ("AUTH".equals(observation)) return "TUNNEL_AUTH_ERROR";
        if ("TLS".equals(observation)) return "TUNNEL_TLS_ERROR";
        if ("DNS".equals(observation)) return "TUNNEL_DNS_ERROR";
        return failure;
    }
}
