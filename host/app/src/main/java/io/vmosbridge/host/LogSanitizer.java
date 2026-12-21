package io.vmosbridge.host;

import java.util.regex.Pattern;

/** Minimize credential-bearing Android error lines before returning diagnostic output. */
final class LogSanitizer {
    private static final Pattern CREDENTIAL = Pattern.compile(
        "(?i)\\b(?:control[ _-]?plane[ _-]?(?:api[ _-]?key|tunnel[ _-]?(?:id|token))|(?:openai[ _-]?)?tunnel[ _-]?(?:id|token)|password|passwd|token|auth[ _-]?token|authorization|proxy[ _-]?authorization|api[ _-]?key|access[ _-]?key|secret|cookie|set[ _-]?cookie)\\b\\s*[\"']?\\s*[:=]"
        + "|\\b(?:bearer|basic)\\s+[a-z0-9+/_=.-]{6,}"
        + "|\\b(?:https?|socks5h?)://[^\\s/@]+:[^\\s/@]+@");
    private static final Pattern BEGIN_KEY = Pattern.compile("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----");
    private static final Pattern END_KEY = Pattern.compile("-----END [A-Z0-9 ]*PRIVATE KEY-----");
    private LogSanitizer() {}

    static String sanitize(String log) {
        String[] lines = log.split("\\r?\\n", -1);
        boolean privateKey = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (BEGIN_KEY.matcher(line).find()) privateKey = true;
            if (privateKey || CREDENTIAL.matcher(line).find()) lines[i] = "[redacted sensitive log line]";
            if (privateKey && END_KEY.matcher(line).find()) privateKey = false;
        }
        return String.join("\n", lines);
    }
}
