package io.vmosbridge.host;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeUnit;

/** Classifies errors at the TCP dial stage only; no proxy or TLS success is implied. */
final class TcpDiagnostics {
    private TcpDiagnostics() {}
    record Result(boolean ok, String status, String error, long elapsedMs) {}

    static Result probe(String host, int port) {
        if (!host.matches("[A-Za-z0-9.-]{1,253}") || port < 1 || port > 65535) {
            throw new IllegalArgumentException("Invalid TCP endpoint");
        }
        long began = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 5000);
            return new Result(true, "tcp_connected", "", elapsed(began));
        } catch (IOException | SecurityException error) {
            String status = error instanceof SocketTimeoutException ? "connect_timeout"
                    : error instanceof UnknownHostException ? "host_not_resolved"
                    : error instanceof NoRouteToHostException ? "no_route"
                    : error instanceof ConnectException ? "connect_failed"
                    : error instanceof SecurityException ? "not_permitted" : "io_error";
            return new Result(false, status, error.getClass().getSimpleName(), elapsed(began));
        }
    }

    private static long elapsed(long began) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - began);
    }
}
