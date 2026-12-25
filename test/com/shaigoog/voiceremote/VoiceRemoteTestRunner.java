package com.shaigoog.voiceremote;

import android.content.SharedPreferences;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public final class VoiceRemoteTestRunner {
    private static int passed;

    public static void main(String[] args) throws Exception {
        testCommandParser();
        testTcl112Codec();
        testHidKeyMap();
        testAtvProtobufFramingAndMessages();
        testAtvClientIdentityAndPoloSecret();
        testEndToEndTlsPairingLoopback();
        System.out.println("ALL " + passed + " ASSERTIONS PASSED");
    }

    private static void testCommandParser() {
        assertTrue(CommandParser.hasWakeWord("يا ريموت شغّل المكيف"), "wake word");
        assertTrue(CommandParser.hasWakeWord("ياريموت ارفع الصوت"), "compact wake word");

        RemoteCommand acOnTemp = CommandParser.parse("يا ريموت شغل المكيف على 24");
        assertEquals(RemoteCommand.AC, acOnTemp.device, "ac device");
        assertEquals("power_temp", acOnTemp.action, "ac power_temp");
        assertEquals(24, acOnTemp.value, "ac value 24");

        RemoteCommand acWords = CommandParser.parse("خلي التكييف على تلاته وعشرين");
        assertEquals(RemoteCommand.AC, acWords.device, "ac word device");
        assertEquals("temperature", acWords.action, "ac word temp");
        assertEquals(23, acWords.value, "ac word 23");

        RemoteCommand tvVol = CommandParser.parse("يا ريموت علي الصوت");
        assertEquals(RemoteCommand.TV, tvVol.device, "tv vol device");
        assertEquals("volume_up", tvVol.action, "tv vol action");

        RemoteCommand tvMute = CommandParser.parse("اسكت التلفزيون");
        assertEquals(RemoteCommand.TV, tvMute.device, "tv mute");
        assertEquals("mute", tvMute.action, "mute action");

        RemoteCommand tvYt = CommandParser.parse("افتح يوتيوب");
        assertEquals(RemoteCommand.TV, tvYt.device, "yt device");
        assertEquals("youtube", tvYt.action, "yt action");

        RemoteCommand tvSearch = CommandParser.parse("يا ريموت ابحث عن القرآن الكريم");
        assertEquals(RemoteCommand.TV, tvSearch.device, "search device");
        assertEquals("search_text", tvSearch.action, "search action");
        assertTrue(tvSearch.text.contains("القر"), "search query preserved: " + tvSearch.text);

        RemoteCommand tvType = CommandParser.parse("اكتب Hello TV 123");
        assertEquals(RemoteCommand.TV, tvType.device, "type device");
        assertEquals("type_text", tvType.action, "type action");
        assertEquals("Hello TV 123", tvType.text, "typed query case preserved");

        RemoteCommand tvDigit = CommandParser.parse("يا ريموت رقم 5");
        assertEquals(RemoteCommand.TV, tvDigit.device, "digit device");
        assertEquals("digit_5", tvDigit.action, "digit 5");
        assertEquals(5, tvDigit.value, "digit value");

        RemoteCommand tvCh = CommandParser.parse("القناة التالية");
        assertEquals("channel_up", tvCh.action, "channel up");
    }

    private static void testTcl112Codec() {
        byte[] on24 = Tcl112Codec.state(true, 24, 1, false);
        assertEquals(14, on24.length, "tcl frame len");
        assertTrue(Tcl112Codec.hasValidChecksum(on24), "tcl checksum valid");
        assertTrue((on24[5] & 0x04) != 0, "tcl power bit on");
        assertEquals(31 - 24, on24[7] & 0x0F, "tcl temp 24");

        byte[] offSwing = Tcl112Codec.state(false, 12, 9, true);
        assertTrue(Tcl112Codec.hasValidChecksum(offSwing), "tcl off checksum valid");
        assertEquals(0, offSwing[5] & 0x04, "tcl power bit off");
        assertEquals(31 - 16, offSwing[7] & 0x0F, "tcl min clamp 16");
        assertTrue((offSwing[8] & 56) == 56, "tcl swing bits");

        int[] wave = Tcl112Codec.waveform(on24);
        assertEquals(2 + (14 * 8 * 2) + 1, wave.length, "tcl pulse count");
        for (int p : wave) {
            assertTrue(p > 0, "positive pulse duration");
        }
    }

    private static void testHidKeyMap() {
        assertTrue(HidKeyMap.REPORT_DESCRIPTOR.length > 60, "composite HID descriptor populated");
        byte[] kb = HidKeyMap.keyboardReport(HidKeyMap.MOD_LEFT_SHIFT, 0x04);
        assertEquals(8, kb.length, "boot kb report 8 bytes");
        assertEquals(0x02, kb[0] & 0xFF, "shift modifier");
        assertEquals(0x04, kb[2] & 0xFF, "key a usage");

        byte[] cc = HidKeyMap.consumerReport(HidKeyMap.CONSUMER_HOME);
        assertEquals(2, cc.length, "consumer report 2 bytes");
        assertEquals(0x23, cc[0] & 0xFF, "consumer home lo");
        assertEquals(0x02, cc[1] & 0xFF, "consumer home hi");

        byte[] mouseClamp = HidKeyMap.mouseReport(1, 500, -500, 10);
        assertEquals(4, mouseClamp.length, "mouse report 4 bytes");
        assertEquals(1, mouseClamp[0], "mouse left btn");
        assertEquals(127, mouseClamp[1], "mouse dx clamped +127");
        assertEquals(-127, mouseClamp[2], "mouse dy clamped -127");

        List<HidKeyMap.KeyStroke> en = HidKeyMap.encodeText("Hi! 5\n", false);
        assertEquals(6, en.size(), "english encoded length");
        assertEquals(HidKeyMap.MOD_LEFT_SHIFT, en.get(0).modifier, "H uppercase shift");
        assertEquals(HidKeyMap.KEY_ENTER, en.get(5).keyCode, "newline -> enter");

        List<HidKeyMap.KeyStroke> ar = HidKeyMap.encodeText("يوتيوب", true);
        assertEquals(6, ar.size(), "arabic word encoded length");
        assertEquals(0x07, ar.get(0).keyCode, "Arabic ya -> d key scancode");
        assertEquals(0x09, ar.get(5).keyCode, "Arabic ba -> f key scancode");
    }

    private static void testAtvProtobufFramingAndMessages() throws Exception {
        byte[] pairingReq = AtvProtobuf.buildPairingRequest("com.shaigoog.voiceremote", "مساعد الريموت");
        ByteArrayOutputStream framedOut = new ByteArrayOutputStream();
        AtvProtobuf.writeFramed(framedOut, pairingReq);
        ByteArrayInputStream framedIn = new ByteArrayInputStream(framedOut.toByteArray());
        byte[] readBack = AtvProtobuf.readFramed(framedIn);
        assertTrue(Arrays.equals(pairingReq, readBack), "framed round-trip");

        byte[] ping = AtvProtobuf.buildRemotePingResponse(42);
        assertTrue(ping.length >= 4, "ping response encoded");

        // Test RemoteImeBatchEdit with UTF-8 Arabic payload
        String arabic = "قناة العربية مباشر 24";
        byte[] imeMsg = AtvProtobuf.buildRemoteImeBatchEditReplace(7, 3, 0, 5, arabic);
        AtvProtobuf.ParsedRemote parsedIme = AtvProtobuf.parseRemote(imeMsg);
        assertTrue(parsedIme.hasImeBatchEdit, "ime batch flag set");
        assertEquals(7, parsedIme.imeCounter, "ime counter parsed");
        assertEquals(3, parsedIme.batchFieldCounter, "field counter parsed");
        assertTrue(new String(imeMsg, StandardCharsets.UTF_8).contains(arabic), "UTF-8 Arabic present on wire");

        byte[] keyMsg = AtvProtobuf.buildRemoteKeyInject(AtvProtobuf.KEYCODE_DPAD_UP, AtvProtobuf.DIRECTION_SHORT);
        assertTrue(keyMsg.length > 0, "key inject encoded");
        assertEquals(AtvProtobuf.KEYCODE_0 + 7, AtvProtobuf.asciiCharToKeyCode('٧'), "Eastern Arabic digit mapping");
    }

    private static void testAtvClientIdentityAndPoloSecret() throws Exception {
        SharedPreferences prefs = new SharedPreferences.MemPrefs();
        AtvClientIdentity id = AtvClientIdentity.loadOrCreate(prefs);
        id.certificate.verify(id.certificate.getPublicKey());
        assertEquals("RSA", id.certificate.getPublicKey().getAlgorithm(), "RSA keypair");
        assertTrue(id.certificate.getSubjectX500Principal().getName().contains("MosaedAlRemote"), "CN present");

        // Verify persistence reloads exact same key + cert
        AtvClientIdentity reloaded = AtvClientIdentity.loadOrCreate(prefs);
        assertTrue(Arrays.equals(id.certificate.getEncoded(), reloaded.certificate.getEncoded()), "cert persisted");

        // Generate second identity as mock TV server & verify Polo secret computation + check-byte validation
        AtvClientIdentity serverId = AtvClientIdentity.generate("AndroidTV");
        byte[] nonce = new byte[]{0x34, 0x56};
        String validCode = computeServerSidePin(
            (RSAPublicKey) id.certificate.getPublicKey(),
            (RSAPublicKey) serverId.certificate.getPublicKey(),
            nonce
        );
        byte[] secret = AtvClientIdentity.computePoloSecret(
            id.certificate.getPublicKey(), serverId.certificate.getPublicKey(), validCode
        );
        assertEquals(32, secret.length, "32-byte SHA-256 secret");
        assertEquals((byte) Integer.parseInt(validCode.substring(0, 2), 16), secret[0], "check byte matches");

        // Ensure typo in first hex digit is caught locally!
        String badFirstChar = (validCode.charAt(0) == 'A' ? 'B' : 'A') + validCode.substring(1);
        boolean rejected = false;
        try {
            AtvClientIdentity.computePoloSecret(id.certificate.getPublicKey(), serverId.certificate.getPublicKey(), badFirstChar);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        assertTrue(rejected, "invalid check byte rejected locally");
    }

    private static void testEndToEndTlsPairingLoopback() throws Exception {
        AtvClientIdentity serverIdentity = AtvClientIdentity.generate("MockAndroidTV");
        AtvClientIdentity clientIdentity = AtvClientIdentity.generate("TestPhoneClient");

        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        ks.setKeyEntry("server", serverIdentity.privateKey, new char[0], new Certificate[]{serverIdentity.certificate});
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, new char[0]);

        TrustManager[] trustAny = new TrustManager[]{
            new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] c, String a) {}
                @Override public void checkServerTrusted(X509Certificate[] c, String a) {}
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }
        };
        SSLContext serverCtx = SSLContext.getInstance("TLS");
        serverCtx.init(kmf.getKeyManagers(), trustAny, new SecureRandom());
        SSLServerSocketFactory ssf = serverCtx.getServerSocketFactory();

        final CountDownLatch pairedLatch = new CountDownLatch(1);
        final AtomicReference<String> serverErr = new AtomicReference<>();
        final AtomicReference<String> pinRef = new AtomicReference<>();

        try (SSLServerSocket server = (SSLServerSocket) ssf.createServerSocket(0)) {
            server.setNeedClientAuth(true);
            int port = server.getLocalPort();

            Thread serverThread = new Thread(() -> {
                try (SSLSocket peer = (SSLSocket) server.accept()) {
                    peer.startHandshake();
                    InputStream in = peer.getInputStream();
                    OutputStream out = peer.getOutputStream();

                    // 1. Expect PairingRequest
                    byte[] m1 = AtvProtobuf.readFramed(in);
                    assertTrue(m1 != null && m1.length > 0, "server received pairing_request");
                    byte[] ack1 = wrapServerPairingAck(11, "Mock TV");
                    AtvProtobuf.writeFramed(out, ack1);

                    // 2. Expect PairingOption
                    AtvProtobuf.readFramed(in);
                    AtvProtobuf.writeFramed(out, AtvProtobuf.buildPairingOptionInputHex());

                    // 3. Expect PairingConfiguration -> compute PIN & send Ack(31)
                    AtvProtobuf.readFramed(in);
                    byte[] nonce = new byte[]{0x7A, (byte) 0xBC};
                    RSAPublicKey peerPub = (RSAPublicKey) peer.getSession().getPeerCertificates()[0].getPublicKey();
                    String pin = computeServerSidePin(
                        peerPub,
                        (RSAPublicKey) serverIdentity.certificate.getPublicKey(),
                        nonce
                    );
                    pinRef.set(pin);
                    AtvProtobuf.writeFramed(out, wrapEmptyServerAck(31));

                    // 4. Expect PairingSecret & verify exact 32-byte digest!
                    byte[] secretMsg = AtvProtobuf.readFramed(in);
                    byte[] expectedSecret = AtvClientIdentity.computePoloSecret(
                        peerPub, serverIdentity.certificate.getPublicKey(), pin
                    );
                    byte[] expectedWire = AtvProtobuf.buildPairingSecret(expectedSecret);
                    assertTrue(Arrays.equals(expectedWire, secretMsg), "exact wire match on PairingSecret");
                    AtvProtobuf.writeFramed(out, wrapEmptyServerAck(41));
                    pairedLatch.countDown();
                } catch (Throwable t) {
                    serverErr.set(t.toString());
                }
            });
            serverThread.start();

            // Client side over real TLS loopback
            KeyStore cks = KeyStore.getInstance(KeyStore.getDefaultType());
            cks.load(null, null);
            cks.setKeyEntry("client", clientIdentity.privateKey, new char[0], new Certificate[]{clientIdentity.certificate});
            KeyManagerFactory ckmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            ckmf.init(cks, new char[0]);
            SSLContext clientCtx = SSLContext.getInstance("TLS");
            clientCtx.init(ckmf.getKeyManagers(), trustAny, new SecureRandom());

            try (SSLSocket cs = (SSLSocket) clientCtx.getSocketFactory().createSocket("127.0.0.1", port)) {
                cs.startHandshake();
                OutputStream out = cs.getOutputStream();
                InputStream in = cs.getInputStream();

                AtvProtobuf.writeFramed(out, AtvProtobuf.buildPairingRequest("com.shaigoog.voiceremote", "مساعد الريموت"));
                AtvProtobuf.ParsedPairing p1 = AtvProtobuf.parsePairing(AtvProtobuf.readFramed(in));
                assertTrue(p1.hasRequestAck && "Mock TV".equals(p1.serverName), "client parsed request_ack");

                AtvProtobuf.writeFramed(out, AtvProtobuf.buildPairingOptionInputHex());
                AtvProtobuf.ParsedPairing p2 = AtvProtobuf.parsePairing(AtvProtobuf.readFramed(in));
                assertTrue(p2.hasOption, "client parsed pairing_option");

                AtvProtobuf.writeFramed(out, AtvProtobuf.buildPairingConfigurationInputHex());
                AtvProtobuf.ParsedPairing p3 = AtvProtobuf.parsePairing(AtvProtobuf.readFramed(in));
                assertTrue(p3.hasConfigAck, "client parsed config_ack");

                String pin = pinRef.get();
                RSAPublicKey tvPub = (RSAPublicKey) cs.getSession().getPeerCertificates()[0].getPublicKey();
                byte[] secret = AtvClientIdentity.computePoloSecret(clientIdentity.certificate.getPublicKey(), tvPub, pin);
                AtvProtobuf.writeFramed(out, AtvProtobuf.buildPairingSecret(secret));

                AtvProtobuf.ParsedPairing p4 = AtvProtobuf.parsePairing(AtvProtobuf.readFramed(in));
                assertTrue(p4.hasSecretAck, "client parsed secret_ack");
            }
            assertTrue(pairedLatch.await(3, TimeUnit.SECONDS), "loopback TLS Polo pairing completed (err=" + serverErr.get() + ")");
        }
    }

    private static String computeServerSidePin(RSAPublicKey clientPub, RSAPublicKey serverPub, byte[] nonce2Bytes)
            throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(AtvClientIdentity.bigIntToUnsignedBytes(clientPub.getModulus(), 1));
        md.update(AtvClientIdentity.bigIntToUnsignedBytes(clientPub.getPublicExponent(), 2));
        md.update(AtvClientIdentity.bigIntToUnsignedBytes(serverPub.getModulus(), 1));
        md.update(AtvClientIdentity.bigIntToUnsignedBytes(serverPub.getPublicExponent(), 2));
        md.update(nonce2Bytes, 0, 2);
        byte[] d = md.digest();
        return String.format(Locale.US, "%02X%02X%02X", d[0] & 0xFF, nonce2Bytes[0] & 0xFF, nonce2Bytes[1] & 0xFF);
    }

    private static byte[] wrapServerPairingAck(int field, String name) {
        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        byte[] s = name.getBytes(StandardCharsets.UTF_8);
        inner.write((1 << 3) | 2);
        AtvProtobuf.writeVarint(inner, s.length);
        inner.write(s, 0, s.length);
        return wrapTop(field, inner.toByteArray());
    }

    private static byte[] wrapEmptyServerAck(int field) {
        return wrapTop(field, new byte[0]);
    }

    private static byte[] wrapTop(int field, byte[] sub) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write((1 << 3) | 0);
        AtvProtobuf.writeVarint(out, 2);
        out.write((2 << 3) | 0);
        AtvProtobuf.writeVarint(out, 200);
        AtvProtobuf.writeVarint(out, ((long) field << 3) | 2);
        AtvProtobuf.writeVarint(out, sub.length);
        out.write(sub, 0, sub.length);
        return out.toByteArray();
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
        passed++;
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("Assertion failed (" + msg + "): expected=" + expected + " actual=" + actual);
        }
        passed++;
    }

    private static void assertEquals(int expected, int actual, String msg) {
        if (expected != actual) {
            throw new AssertionError("Assertion failed (" + msg + "): expected=" + expected + " actual=" + actual);
        }
        passed++;
    }
}
