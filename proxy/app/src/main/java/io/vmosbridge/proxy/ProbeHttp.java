package io.vmosbridge.proxy;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Small bounded HTTP/1.x reader for CONNECT and the one fixed, plain-IPv4 service. */
final class ProbeHttp {
    private ProbeHttp() {}
    private static String line(DataInputStream in, int max) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        while (bytes.size() < max) {
            int c = in.readUnsignedByte();
            if (c == '\r') {
                if (in.readUnsignedByte() != '\n') throw new IOException("Invalid line ending");
                return bytes.toString("US-ASCII");
            }
            if (c == '\n' || c == 0) throw new IOException("Invalid header");
            bytes.write(c);
        }
        throw new IOException("Line limit");
    }
    static final class Header {
        final int code;
        int length = -1;
        boolean chunked;
        Header(int code) { this.code = code; }
    }
    static Header read(DataInputStream in) throws IOException {
        String status = line(in, 512);
        if (!status.matches("HTTP/1\\.[01] [0-9]{3}( .*)?")) throw new IOException("Bad HTTP status");
        Header header = new Header(Integer.parseInt(status.substring(9,12)));
        int remaining = 16384;
        for (int i=0; i<100; i++) {
            String field=line(in,remaining);
            remaining -= field.length()+2;
            if (field.isEmpty()) {
                if (header.chunked && header.length>=0) throw new IOException("Ambiguous response");
                return header;
            }
            int colon=field.indexOf(':');
            if (colon<1) throw new IOException("Invalid field");
            String name=field.substring(0,colon).trim().toLowerCase(Locale.ROOT);
            String value=field.substring(colon+1).trim();
            if ("content-length".equals(name)) {
                if (header.length!=-1 || !value.matches("[0-9]{1,9}")) throw new IOException("Invalid length");
                header.length=Integer.parseInt(value);
            } else if ("transfer-encoding".equals(name)) {
                if (header.chunked || !"chunked".equalsIgnoreCase(value)) throw new IOException("Unsupported encoding");
                header.chunked=true;
            } else if ("content-encoding".equals(name) && !"identity".equalsIgnoreCase(value)) {
                throw new IOException("Unsupported coding");
            }
        }
        throw new IOException("Field count limit");
    }
    static String ipv4(DataInputStream in, Header h) throws IOException {
        if (h.code!=200 || h.length>64) throw new IOException("Unexpected response");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        if (h.chunked) {
            while (true) {
                String key=line(in,12);
                if (!key.matches("[0-9a-fA-F]{1,6}")) throw new IOException("Invalid chunk");
                int n=Integer.parseInt(key,16);
                if (n+bytes.size()>64) throw new IOException("Oversize body");
                byte[] buf=new byte[n];in.readFully(buf);bytes.write(buf);
                if (!line(in,2).isEmpty()) throw new IOException("Invalid delimiter");
                if (n==0) break;
            }
        } else if (h.length>=0) {
            byte[] body=new byte[h.length];in.readFully(body);bytes.write(body);
        } else {
            for (int c;(c=in.read())!=-1;) {
                if (bytes.size()>=64) throw new IOException("Oversize body");
                bytes.write(c);
            }
        }
        String ip=new String(bytes.toByteArray(),StandardCharsets.US_ASCII).trim();
        String[] parts=ip.split("\\.",-1);
        if (parts.length!=4) throw new IOException("Bad IPv4");
        int[] x=new int[4];
        for(int i=0;i<4;i++){
            if (!parts[i].matches("0|[1-9][0-9]{0,2}") || (x[i]=Integer.parseInt(parts[i]))>255)
                throw new IOException("Bad IPv4");
        }
        int a=x[0], b=x[1], c=x[2];
        if (a==0 || a==10 || a==127 || a>=224 || (a==169&&b==254) ||
            (a==172&&b>=16&&b<=31) || (a==100&&b>=64&&b<=127) ||
            (a==192&&(b==168||b==0&&(c==0||c==2)||b==88&&c==99)) ||
            (a==198&&(b==18||b==19||b==51&&c==100)) || (a==203&&b==0&&c==113))
            throw new IOException("Non-public address");
        return ip;
    }
}