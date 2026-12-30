package com.bbsmocap.client.network;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

/**
 * Pure-Java self-signed X.509 v3 certificate and SSLContext builder.
 * Generates an in-memory RSA-2048 certificate with SubjectAlternativeName
 * for the local LAN IP so mobile browsers allow getUserMedia() over HTTPS/WSS.
 */
public final class SelfSignedCertGenerator {

    private SelfSignedCertGenerator() {}

    public static SSLContext createSslContext(InetAddress lanAddress) throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048, new SecureRandom());
        KeyPair pair = kpg.generateKeyPair();

        byte[] tbs = buildTbsCertificate(pair, lanAddress);
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(pair.getPrivate());
        sig.update(tbs);
        byte[] sigBytes = sig.sign();

        byte[] certDer = derSequence(
            tbs,
            sha256WithRsaAlgId(),
            derBitString(sigBytes)
        );

        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        X509Certificate cert = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certDer));

        char[] password = "bbsmocap".toCharArray();
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, password);
        ks.setKeyEntry("bbsmocap", pair.getPrivate(), password, new Certificate[] {cert});

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, password);

        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(kmf.getKeyManagers(), null, new SecureRandom());
        return sslContext;
    }

    private static byte[] buildTbsCertificate(KeyPair pair, InetAddress lanAddress) throws IOException {
        // iOS rejects TLS certificates valid for more than 825 days or without the serverAuth usage
        Date notBefore = new Date(System.currentTimeMillis() - 86_400_000L);
        Date notAfter = new Date(System.currentTimeMillis() + 820L * 86_400_000L);

        byte[] version = derExplicitTag(0, derInteger(BigInteger.valueOf(2))); // v3
        byte[] serial = derInteger(new BigInteger(63, new SecureRandom()).abs().add(BigInteger.ONE));
        byte[] sigAlg = sha256WithRsaAlgId();
        byte[] issuer = derName("BBS Mocap LAN");
        byte[] validity = derSequence(derGeneralizedTime(notBefore), derGeneralizedTime(notAfter));
        byte[] subject = derName("BBS Mocap LAN");
        byte[] spki = pair.getPublic().getEncoded();

        // Extension: SubjectAlternativeName (2.5.29.17) containing DNS:localhost + IP:<lanAddress>
        byte[] dnsName = derContextPrimitive(2, "localhost".getBytes(StandardCharsets.US_ASCII));
        byte[] ipBytes = derContextPrimitive(7, lanAddress.getAddress());
        byte[] sanOctet = derOctetString(derSequence(dnsName, ipBytes));
        byte[] sanExt = derSequence(derOid(2, 5, 29, 17), sanOctet);
        // Extension: ExtendedKeyUsage (2.5.29.37) = serverAuth
        byte[] ekuExt = derSequence(derOid(2, 5, 29, 37), derOctetString(derSequence(derOid(1, 3, 6, 1, 5, 5, 7, 3, 1))));
        byte[] extensions = derExplicitTag(3, derSequence(sanExt, ekuExt));

        return derSequence(version, serial, sigAlg, issuer, validity, subject, spki, extensions);
    }

    private static byte[] sha256WithRsaAlgId() throws IOException {
        // 1.2.840.113549.1.1.11 + NULL
        return derSequence(derOid(1, 2, 840, 113549, 1, 1, 11), new byte[] {0x05, 0x00});
    }

    private static byte[] derName(String cn) throws IOException {
        // CN = OID 2.5.4.3
        byte[] atv = derSequence(derOid(2, 5, 4, 3), derUtf8String(cn));
        return derSequence(derSet(atv));
    }

    private static byte[] derGeneralizedTime(Date date) throws IOException {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMddHHmmss'Z'");
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        byte[] bytes = sdf.format(date).getBytes(StandardCharsets.US_ASCII);
        return derTag(0x18, bytes);
    }

    private static byte[] derUtf8String(String s) throws IOException {
        return derTag(0x0C, s.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] derOctetString(byte[] data) throws IOException {
        return derTag(0x04, data);
    }

    private static byte[] derBitString(byte[] data) throws IOException {
        byte[] prefixed = new byte[data.length + 1];
        prefixed[0] = 0x00;
        System.arraycopy(data, 0, prefixed, 1, data.length);
        return derTag(0x03, prefixed);
    }

    private static byte[] derInteger(BigInteger val) throws IOException {
        return derTag(0x02, val.toByteArray());
    }

    private static byte[] derSequence(byte[]... items) throws IOException {
        return derTag(0x30, concat(items));
    }

    private static byte[] derSet(byte[]... items) throws IOException {
        return derTag(0x31, concat(items));
    }

    private static byte[] derExplicitTag(int tagNum, byte[] inner) throws IOException {
        return derTag(0xA0 | tagNum, inner);
    }

    private static byte[] derContextPrimitive(int tagNum, byte[] inner) throws IOException {
        return derTag(0x80 | tagNum, inner);
    }

    private static byte[] derOid(int... arcs) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(arcs[0] * 40 + arcs[1]);
        for (int i = 2; i < arcs.length; i++) {
            int v = arcs[i];
            byte[] buf = new byte[5];
            int idx = 4;
            buf[idx--] = (byte) (v & 0x7F);
            v >>>= 7;
            while (v > 0) {
                buf[idx--] = (byte) ((v & 0x7F) | 0x80);
                v >>>= 7;
            }
            out.write(buf, idx + 1, 4 - idx);
        }
        return derTag(0x06, out.toByteArray());
    }

    private static byte[] derTag(int tag, byte[] content) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int len = content.length;
        if (len < 128) {
            out.write(len);
        } else if (len < 256) {
            out.write(0x81);
            out.write(len);
        } else {
            out.write(0x82);
            out.write((len >>> 8) & 0xFF);
            out.write(len & 0xFF);
        }
        out.write(content);
        return out.toByteArray();
    }

    private static byte[] concat(byte[]... parts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            out.write(p);
        }
        return out.toByteArray();
    }
}
