package io.vmosbridge.nativeapp;

import android.content.Context;
import android.os.Build;
import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import java.io.*;
import java.math.BigInteger;
import java.security.*;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Date;
import java.util.concurrent.TimeUnit;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

final class LocalAdb extends AbsAdbConnectionManager {
    private static LocalAdb instance;
    private final PrivateKey key;
    private final Certificate cert;

    static synchronized LocalAdb get(Context context) throws Exception {
        if (instance == null) instance = new LocalAdb(context.getApplicationContext());
        return instance;
    }

    private LocalAdb(Context c) throws Exception {
        setApi(Build.VERSION.SDK_INT);
        setHostAddress("127.0.0.1");
        setTimeout(10, TimeUnit.SECONDS);
        setThrowOnUnauthorised(true);
        File k = new File(c.getFilesDir(), "adb-key.pk8");
        File p = new File(c.getFilesDir(), "adb-cert.der");
        if (k.isFile() && p.isFile()) {
            key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(readFile(k)));
            try (InputStream in = new FileInputStream(p)) {
                cert = CertificateFactory.getInstance("X.509").generateCertificate(in);
            }
        } else {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair kp = g.generateKeyPair();
            key = kp.getPrivate();
            long now = System.currentTimeMillis();
            X500Name name = new X500Name("CN=VMOS Native MCP");
            cert = new JcaX509CertificateConverter().getCertificate(
                new JcaX509v3CertificateBuilder(name, new BigInteger(120, new SecureRandom()).add(BigInteger.ONE),
                    new Date(now-86400000L), new Date(now+315360000000L), name, kp.getPublic())
                    .build(new JcaContentSignerBuilder("SHA256withRSA").build(key)));
            writeFile(k,key.getEncoded());
            writeFile(p,cert.getEncoded());
        }
    }

    private static byte[] readFile(File f) throws IOException {
        try (InputStream in = new FileInputStream(f); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[4096]; int n; while ((n=in.read(b)) != -1) out.write(b,0,n); return out.toByteArray();
        }
    }
    private static void writeFile(File f, byte[] b) throws IOException {
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(b); }
    }
    @Override protected PrivateKey getPrivateKey() { return key; }
    @Override protected Certificate getCertificate() { return cert; }
    @Override protected String getDeviceName() { return "VMOS Native MCP"; }

    synchronized boolean pairLocal(int port, String code) throws Exception {
        return pair("127.0.0.1", port, code);
    }
    synchronized boolean connectLocal(int port) throws Exception {
        if (isConnected()) disconnect();
        return connect("127.0.0.1", port);
    }
    synchronized byte[] readService(String service, int maxBytes) throws Exception {
        if (!isConnected()) throw new IOException("Local ADB not connected");
        try (var stream = openStream(service); var in = stream.openInputStream(); var out = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192]; int n;
            while ((n=in.read(b)) != -1) {
                if (out.size()+n > maxBytes) throw new IOException("Output limit reached");
                out.write(b,0,n);
            }
            return out.toByteArray();
        }
    }
}
