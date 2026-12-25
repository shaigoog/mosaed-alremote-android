package com.shaigoog.voiceremote;

import android.content.SharedPreferences;
import android.util.Base64;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAKeyGenParameterSpec;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public final class AtvClientIdentity {
    public final PrivateKey privateKey;
    public final X509Certificate certificate;

    private AtvClientIdentity(PrivateKey privateKey, X509Certificate certificate) {
        this.privateKey = privateKey;
        this.certificate = certificate;
    }

    public static AtvClientIdentity loadOrCreate(SharedPreferences prefs) throws GeneralSecurityException {
        if (prefs != null) {
            String certB64 = prefs.getString(RemotePreferences.ATV_CERT_B64, null);
            String keyB64 = prefs.getString(RemotePreferences.ATV_KEY_B64, null);
            if (certB64 != null && keyB64 != null && !certB64.isEmpty() && !keyB64.isEmpty()) {
                try {
                    byte[] certBytes = Base64.decode(certB64, Base64.NO_WRAP);
                    byte[] keyBytes = Base64.decode(keyB64, Base64.NO_WRAP);
                    PrivateKey priv = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
                    X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(certBytes));
                    return new AtvClientIdentity(priv, cert);
                } catch (Exception ignored) {
                }
            }
        }
        AtvClientIdentity fresh = generate("MosaedAlRemote");
        if (prefs != null) {
            prefs.edit()
                .putString(RemotePreferences.ATV_CERT_B64, Base64.encodeToString(fresh.certificate.getEncoded(), Base64.NO_WRAP))
                .putString(RemotePreferences.ATV_KEY_B64, Base64.encodeToString(fresh.privateKey.getEncoded(), Base64.NO_WRAP))
                .apply();
        }
        return fresh;
    }

    public static AtvClientIdentity generate(String commonName) throws GeneralSecurityException {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(new RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4), new SecureRandom());
        KeyPair pair = kpg.generateKeyPair();

        long now = System.currentTimeMillis();
        Date notBefore = new Date(now - 24L * 3600L * 1000L);
        Date notAfter = new Date(now + 20L * 365L * 24L * 3600L * 1000L);
        byte[] serialRand = new byte[8];
        new SecureRandom().nextBytes(serialRand);
        serialRand[0] = (byte) ((serialRand[0] & 0x7F) | 0x01);
        BigInteger serial = new BigInteger(1, serialRand);

        byte[] certDer = buildSelfSignedX509(pair, commonName, serial, notBefore, notAfter);
        X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
            .generateCertificate(new ByteArrayInputStream(certDer));
        return new AtvClientIdentity(pair.getPrivate(), cert);
    }

    public static byte[] computePoloSecret(PublicKey clientPublic, PublicKey serverPublic, String hexCode)
            throws GeneralSecurityException {
        if (hexCode == null) {
            throw new IllegalArgumentException("الرمز فارغ");
        }
        String cleaned = hexCode.trim().replaceAll("\\s+", "").toUpperCase(Locale.US);
        if (!cleaned.matches("^[0-9A-F]{6}$")) {
            throw new IllegalArgumentException("أدخل الرمز المكوّن من 6 خانات (أرقام وحروف A-F)");
        }
        if (!(clientPublic instanceof RSAPublicKey) || !(serverPublic instanceof RSAPublicKey)) {
            throw new IllegalArgumentException("نوع مفتاح الشهادة غير مدعوم");
        }
        RSAPublicKey clientRsa = (RSAPublicKey) clientPublic;
        RSAPublicKey serverRsa = (RSAPublicKey) serverPublic;

        byte[] codeBytes = hexToBytes(cleaned); // 3 bytes
        byte[] clientMod = bigIntToUnsignedBytes(clientRsa.getModulus(), 1);
        byte[] clientExp = bigIntToUnsignedBytes(clientRsa.getPublicExponent(), 2);
        byte[] serverMod = bigIntToUnsignedBytes(serverRsa.getModulus(), 1);
        byte[] serverExp = bigIntToUnsignedBytes(serverRsa.getPublicExponent(), 2);

        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        sha256.update(clientMod);
        sha256.update(clientExp);
        sha256.update(serverMod);
        sha256.update(serverExp);
        sha256.update(codeBytes, 1, 2); // last 4 hex chars
        byte[] alpha = sha256.digest();

        if (alpha[0] != codeBytes[0]) {
            throw new IllegalArgumentException("رمز الاقتران غير صحيح — تحقق من الرمز الظاهر على شاشة التلفزيون");
        }
        return alpha;
    }

    public static String sha256Fingerprint(byte[] derBytes) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(derBytes);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(String.format(Locale.US, "%02X", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception ex) {
            return "";
        }
    }

    public static byte[] bigIntToUnsignedBytes(BigInteger value, int minBytes) {
        byte[] raw = value.toByteArray();
        int start = 0;
        while (start < raw.length - 1 && raw[start] == 0) {
            start++;
        }
        byte[] stripped = Arrays.copyOfRange(raw, start, raw.length);
        if (stripped.length >= minBytes) {
            return stripped;
        }
        byte[] padded = new byte[minBytes];
        System.arraycopy(stripped, 0, padded, minBytes - stripped.length, stripped.length);
        return padded;
    }

    public static byte[] hexToBytes(String hex) {
        int len = hex.length();
        byte[] out = new byte[len / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    // --- Minimal Pure-Java ASN.1 DER Self-Signed X.509 v3 Certificate Generator ---

    private static byte[] buildSelfSignedX509(
            KeyPair pair, String commonName, BigInteger serial, Date notBefore, Date notAfter)
            throws GeneralSecurityException {
        byte[] sha256WithRsaAlgId = derSequence(
            derOid(new byte[]{0x2A, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xF7, 0x0D, 0x01, 0x01, 0x0B}), // 1.2.840.113549.1.1.11
            derNull()
        );
        byte[] name = derSequence(
            derSet(
                derSequence(
                    derOid(new byte[]{0x55, 0x04, 0x03}), // 2.5.4.3 CN
                    derUtf8String(commonName)
                )
            )
        );
        byte[] validity = derSequence(
            derGeneralizedTime(notBefore),
            derGeneralizedTime(notAfter)
        );
        byte[] subjectPublicKeyInfo = pair.getPublic().getEncoded(); // Already valid X.509 SPKI DER

        // Extensions: BasicConstraints(CA=false), KeyUsage(digitalSignature|keyEncipherment), ExtKeyUsage(clientAuth)
        byte[] extBasicConstraints = derSequence(
            derOid(new byte[]{0x55, 0x1D, 0x13}), // 2.5.29.19
            derBoolean(true),
            derOctetString(derSequence())
        );
        byte[] extKeyUsage = derSequence(
            derOid(new byte[]{0x55, 0x1D, 0x0F}), // 2.5.29.15
            derBoolean(true),
            derOctetString(derBitString(5, new byte[]{(byte) 0xA0})) // bit0 + bit2 = 10100000b -> 5 unused bits
        );
        byte[] extExtendedKeyUsage = derSequence(
            derOid(new byte[]{0x55, 0x1D, 0x25}), // 2.5.29.37
            derOctetString(derSequence(
                derOid(new byte[]{0x2B, 0x06, 0x01, 0x05, 0x05, 0x07, 0x03, 0x02}) // 1.3.6.1.5.5.7.3.2 id-kp-clientAuth
            ))
        );
        byte[] extensions = derExplicitTag(3, derSequence(
            extBasicConstraints,
            extKeyUsage,
            extExtendedKeyUsage
        ));

        byte[] tbsCertificate = derSequence(
            derExplicitTag(0, derInteger(BigInteger.valueOf(2))), // version v3 (2)
            derInteger(serial),
            sha256WithRsaAlgId,
            name,
            validity,
            name,
            subjectPublicKeyInfo,
            extensions
        );

        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(pair.getPrivate());
        sig.update(tbsCertificate);
        byte[] signatureBytes = sig.sign();

        return derSequence(
            tbsCertificate,
            sha256WithRsaAlgId,
            derBitString(0, signatureBytes)
        );
    }

    private static byte[] derTag(int tag, byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(tag);
        int len = content.length;
        if (len < 128) {
            out.write(len);
        } else {
            byte[] lenBytes = BigInteger.valueOf(len).toByteArray();
            int start = (lenBytes.length > 1 && lenBytes[0] == 0) ? 1 : 0;
            int numBytes = lenBytes.length - start;
            out.write(0x80 | numBytes);
            out.write(lenBytes, start, numBytes);
        }
        out.write(content, 0, content.length);
        return out.toByteArray();
    }

    private static byte[] derExplicitTag(int tagNum, byte[] content) {
        return derTag(0xA0 | tagNum, content);
    }

    private static byte[] derSequence(byte[]... items) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] item : items) {
            out.write(item, 0, item.length);
        }
        return derTag(0x30, out.toByteArray());
    }

    private static byte[] derSet(byte[]... items) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] item : items) {
            out.write(item, 0, item.length);
        }
        return derTag(0x31, out.toByteArray());
    }

    private static byte[] derInteger(BigInteger val) {
        return derTag(0x02, val.toByteArray());
    }

    private static byte[] derBoolean(boolean val) {
        return derTag(0x01, new byte[]{(byte) (val ? 0xFF : 0x00)});
    }

    private static byte[] derNull() {
        return new byte[]{0x05, 0x00};
    }

    private static byte[] derOid(byte[] encodedOidBytes) {
        return derTag(0x06, encodedOidBytes);
    }

    private static byte[] derOctetString(byte[] data) {
        return derTag(0x04, data);
    }

    private static byte[] derUtf8String(String s) {
        return derTag(0x0C, s.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] derBitString(int unusedBits, byte[] data) {
        byte[] content = new byte[data.length + 1];
        content[0] = (byte) unusedBits;
        System.arraycopy(data, 0, content, 1, data.length);
        return derTag(0x03, content);
    }

    private static byte[] derGeneralizedTime(Date date) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return derTag(0x18, fmt.format(date).getBytes(StandardCharsets.US_ASCII));
    }
}
