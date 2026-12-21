package io.vmosbridge.host;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** A local Android session check, independent of the remote tunnel lifecycle. */
final class AdbSessionCheck {
    private static final Pattern ID = Pattern.compile("^uid=[0-9]+(?:[\\s(]|$)");
    private AdbSessionCheck() {}

    interface OpenLocal { boolean open() throws Exception; }
    interface ReadIdentity { String read() throws Exception; }

    static String check(BooleanSupplier alreadyConnected, OpenLocal open, ReadIdentity read)
            throws Exception {
        if (!alreadyConnected.getAsBoolean() && !open.open()) {
            throw new IOException("ADB not connected");
        }
        String output = read.read();
        return output != null && ID.matcher(output.trim()).find() ? "device" : "unknown";
    }
}
