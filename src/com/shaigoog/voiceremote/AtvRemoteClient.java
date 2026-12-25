package com.shaigoog.voiceremote;

import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

public final class AtvRemoteClient {
    public interface Listener {
        void onAtvStateChanged(boolean connected, boolean waitingPin, String tvName, String statusMessage);
        void onAtvImeFieldChanged(String fieldLabel, String currentValue);
    }

    public static final int DEFAULT_CONTROL_PORT = 6466;
    public static final int DEFAULT_PAIRING_PORT = 6467;
    private static final int FEATURE_CODE1 = 622;

    private final SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService writeExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger sessionGen = new AtomicInteger(0);

    private Listener listener;
    private volatile boolean connected;
    private volatile boolean waitingPin;
    private volatile boolean manualDisconnect;

    // Pairing transient state
    private SSLSocket pairingSocket;
    private OutputStream pairingOut;
    private InputStream pairingIn;
    private AtvClientIdentity identity;
    private String pendingHost = "";
    private int pendingControlPort = DEFAULT_CONTROL_PORT;
    private String pendingTvName = "";

    // Control active session
    private SSLSocket controlSocket;
    private OutputStream controlOut;
    private volatile int imeCounter;
    private volatile int fieldCounter;
    private volatile String currentFieldValue = "";
    private volatile String currentFieldLabel = "";
    private volatile String connectedTvName = "";

    public AtvRemoteClient(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public boolean isConnected() {
        return connected && controlSocket != null && !controlSocket.isClosed();
    }

    public boolean isWaitingPin() {
        return waitingPin;
    }

    public boolean hasPairedTv() {
        String host = prefs.getString(RemotePreferences.ATV_HOST, "");
        return host != null && !host.isEmpty();
    }

    public String getPairedTvName() {
        if (!connectedTvName.isEmpty()) {
            return connectedTvName;
        }
        String saved = prefs.getString(RemotePreferences.ATV_NAME, "");
        String host = prefs.getString(RemotePreferences.ATV_HOST, "");
        if (saved != null && !saved.isEmpty()) {
            return saved;
        }
        return host != null ? host : "";
    }

    public void connectSavedTv() {
        String host = prefs.getString(RemotePreferences.ATV_HOST, "");
        int port = prefs.getInt(RemotePreferences.ATV_PORT, DEFAULT_CONTROL_PORT);
        String name = prefs.getString(RemotePreferences.ATV_NAME, "");
        if (host != null && !host.isEmpty()) {
            connectControl(host, port, name, 0);
        }
    }

    public void startPairing(final String host, final int controlPort, final String displayName) {
        manualDisconnect = false;
        closeAllSockets();
        final int gen = sessionGen.incrementAndGet();
        ioExecutor.execute(() -> {
            try {
                if (host == null || host.trim().isEmpty()) {
                    notifyState(false, false, "", "أدخل عنوان IP للتلفزيون");
                    return;
                }
                String cleanHost = host.trim();
                identity = AtvClientIdentity.loadOrCreate(prefs);
                pendingHost = cleanHost;
                pendingControlPort = controlPort > 0 ? controlPort : DEFAULT_CONTROL_PORT;
                pendingTvName = (displayName != null && !displayName.trim().isEmpty()) ? displayName.trim() : cleanHost;

                notifyState(false, false, pendingTvName, "جارٍ فتح جلسة الاقتران مع " + pendingTvName + "...");

                SSLSocket sock = openTlsSocket(cleanHost, DEFAULT_PAIRING_PORT, 6000, null);
                pairingSocket = sock;
                pairingIn = new BufferedInputStream(sock.getInputStream());
                pairingOut = new BufferedOutputStream(sock.getOutputStream());

                // 1. PairingRequest -> PairingRequestAck
                AtvProtobuf.writeFramed(pairingOut, AtvProtobuf.buildPairingRequest("com.shaigoog.voiceremote.tv", "مساعد الريموت TV"));
                AtvProtobuf.ParsedPairing p1 = AtvProtobuf.parsePairing(AtvProtobuf.readFramed(pairingIn));
                if (p1.status != AtvProtobuf.STATUS_OK && !p1.hasRequestAck) {
                    throw new IllegalStateException("رفض التلفزيون بدء الاقتران (status=" + p1.status + ")");
                }
                if (!p1.serverName.isEmpty()) {
                    pendingTvName = p1.serverName;
                }

                // 2. PairingOption -> PairingOption
                AtvProtobuf.writeFramed(pairingOut, AtvProtobuf.buildPairingOptionInputHex());
                AtvProtobuf.ParsedPairing p2 = AtvProtobuf.parsePairing(AtvProtobuf.readFramed(pairingIn));
                if (p2.status != AtvProtobuf.STATUS_OK) {
                    throw new IllegalStateException("خيارات الاقتران مرفوضة (status=" + p2.status + ")");
                }

                // 3. PairingConfiguration -> PairingConfigurationAck (TV now shows 6-hex code!)
                AtvProtobuf.writeFramed(pairingOut, AtvProtobuf.buildPairingConfigurationInputHex());
                AtvProtobuf.ParsedPairing p3 = AtvProtobuf.parsePairing(AtvProtobuf.readFramed(pairingIn));
                if (p3.status != AtvProtobuf.STATUS_OK) {
                    throw new IllegalStateException("إعداد الاقتران مرفوض (status=" + p3.status + ")");
                }

                if (sessionGen.get() == gen) {
                    waitingPin = true;
                    notifyState(false, true, pendingTvName, "أدخل الرمز الظاهر على شاشة التلفزيون الآن");
                }
            } catch (Exception ex) {
                if (sessionGen.get() == gen) {
                    waitingPin = false;
                    closePairingSocket();
                    notifyState(false, false, "", "تعذر الاقتران بالتلفزيون: " + ex.getMessage());
                }
            }
        });
    }

    public void submitPairingPin(final String pin) {
        final int gen = sessionGen.get();
        ioExecutor.execute(() -> {
            if (pairingSocket == null || pairingOut == null || pairingIn == null || identity == null) {
                notifyState(false, false, "", "انتهت جلسة الاقتران — ابدأ الاقتران مجدداً");
                return;
            }
            try {
                Certificate[] peerCerts = pairingSocket.getSession().getPeerCertificates();
                if (peerCerts == null || peerCerts.length == 0) {
                    throw new IllegalStateException("لم تصل شهادة التلفزيون");
                }
                PublicKey serverPub = peerCerts[0].getPublicKey();
                byte[] secret = AtvClientIdentity.computePoloSecret(
                    identity.certificate.getPublicKey(), serverPub, pin
                );
                String serverFp = AtvClientIdentity.sha256Fingerprint(peerCerts[0].getEncoded());

                AtvProtobuf.writeFramed(pairingOut, AtvProtobuf.buildPairingSecret(secret));
                AtvProtobuf.ParsedPairing ack = AtvProtobuf.parsePairing(AtvProtobuf.readFramed(pairingIn));
                if (ack.status != AtvProtobuf.STATUS_OK) {
                    throw new IllegalStateException("رمز الاقتران مرفوض من التلفزيون (status=" + ack.status + ")");
                }

                prefs.edit()
                    .putString(RemotePreferences.ATV_HOST, pendingHost)
                    .putInt(RemotePreferences.ATV_PORT, pendingControlPort)
                    .putString(RemotePreferences.ATV_NAME, pendingTvName)
                    .putString(RemotePreferences.ATV_SERVER_FP, serverFp)
                    .apply();

                waitingPin = false;
                closePairingSocket();
                connectControl(pendingHost, pendingControlPort, pendingTvName, 0);
            } catch (IllegalArgumentException badPin) {
                // Keep waitingPin=true so user can fix typo immediately!
                if (sessionGen.get() == gen) {
                    notifyState(false, true, pendingTvName, badPin.getMessage());
                }
            } catch (Exception ex) {
                if (sessionGen.get() == gen) {
                    waitingPin = false;
                    closePairingSocket();
                    notifyState(false, false, "", "فشل إكمال الاقتران: " + ex.getMessage());
                }
            }
        });
    }

    public void forgetPairing() {
        manualDisconnect = true;
        sessionGen.incrementAndGet();
        closeAllSockets();
        prefs.edit()
            .remove(RemotePreferences.ATV_HOST)
            .remove(RemotePreferences.ATV_PORT)
            .remove(RemotePreferences.ATV_NAME)
            .remove(RemotePreferences.ATV_SERVER_FP)
            .apply();
        connectedTvName = "";
        notifyState(false, false, "", "تم إلغاء حفظ التلفزيون");
    }

    public void disconnect() {
        manualDisconnect = true;
        sessionGen.incrementAndGet();
        closeAllSockets();
        notifyState(false, false, getPairedTvName(), "تم قطع اتصال Wi-Fi");
    }

    public void sendKey(final int keyCode) {
        sendControlFrame(AtvProtobuf.buildRemoteKeyInject(keyCode, AtvProtobuf.DIRECTION_SHORT));
    }

    public void sendAppLink(final String url) {
        if (url != null && !url.isEmpty()) {
            sendControlFrame(AtvProtobuf.buildRemoteAppLinkLaunch(url));
        }
    }

    public boolean replaceText(final String newText) {
        if (!isConnected()) {
            return false;
        }
        final int ime = imeCounter;
        final int fld = fieldCounter;
        final String old = currentFieldValue != null ? currentFieldValue : "";
        final int replaceEnd = old.length();
        final String safeNew = newText != null ? newText : "";

        // Optimistically update local mirror; TV echo will refine it if supported
        currentFieldValue = safeNew;
        sendControlFrame(AtvProtobuf.buildRemoteImeBatchEditReplace(ime, fld, 0, replaceEnd, safeNew));
        return true;
    }

    public boolean appendText(final String addedText) {
        if (!isConnected() || addedText == null || addedText.isEmpty()) {
            return false;
        }
        final int ime = imeCounter;
        final int fld = fieldCounter;
        final String old = currentFieldValue != null ? currentFieldValue : "";
        final int insertPos = old.length();
        currentFieldValue = old + addedText;
        sendControlFrame(AtvProtobuf.buildRemoteImeBatchEditReplace(ime, fld, insertPos, insertPos, addedText));
        return true;
    }

    public void sendAsciiKeysFallback(final String text, final boolean pressEnter) {
        if (!isConnected() || text == null) {
            return;
        }
        writeExecutor.execute(() -> {
            for (int i = 0; i < text.length(); i++) {
                int kc = AtvProtobuf.asciiCharToKeyCode(text.charAt(i));
                if (kc > 0) {
                    writeControlNow(AtvProtobuf.buildRemoteKeyInject(kc, AtvProtobuf.DIRECTION_SHORT));
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
            if (pressEnter) {
                writeControlNow(AtvProtobuf.buildRemoteKeyInject(AtvProtobuf.KEYCODE_ENTER, AtvProtobuf.DIRECTION_SHORT));
            }
        });
    }

    private void connectControl(final String host, final int port, final String displayName, final int retryAttempt) {
        manualDisconnect = false;
        final int gen = sessionGen.incrementAndGet();
        final String tvLabel = (displayName != null && !displayName.isEmpty()) ? displayName : host;
        final String expectedFp = prefs.getString(RemotePreferences.ATV_SERVER_FP, "");

        ioExecutor.execute(() -> {
            SSLSocket sock = null;
            try {
                identity = AtvClientIdentity.loadOrCreate(prefs);
                notifyState(false, false, tvLabel, "جارٍ الاتصال عبر Wi-Fi بـ " + tvLabel + "...");

                sock = openTlsSocket(host, port > 0 ? port : DEFAULT_CONTROL_PORT, 6000, expectedFp);
                sock.setSoTimeout(16000);
                controlSocket = sock;
                controlOut = new BufferedOutputStream(sock.getOutputStream());
                InputStream in = new BufferedInputStream(sock.getInputStream());

                connectedTvName = tvLabel;
                currentFieldValue = "";
                currentFieldLabel = "";

                boolean configured = false;
                while (sessionGen.get() == gen && !manualDisconnect) {
                    byte[] raw = AtvProtobuf.readFramed(in);
                    if (raw == null) {
                        break;
                    }
                    AtvProtobuf.ParsedRemote msg = AtvProtobuf.parseRemote(raw);

                    if (msg.hasConfigure) {
                        int serverMask = msg.configureCode1 != 0 ? msg.configureCode1 : FEATURE_CODE1;
                        int negotiated = FEATURE_CODE1 & serverMask;
                        if (negotiated == 0) {
                            negotiated = FEATURE_CODE1;
                        }
                        if (!msg.remoteModel.isEmpty()) {
                            connectedTvName = tvLabel;
                        }
                        writeControlNow(AtvProtobuf.buildRemoteConfigure(
                            negotiated,
                            Build.MODEL != null ? Build.MODEL : "Android Phone",
                            Build.MANUFACTURER != null ? Build.MANUFACTURER : "Android",
                            "com.shaigoog.voiceremote.tv",
                            "1.8.0"
                        ));
                        configured = true;
                    }
                    if (msg.hasSetActive) {
                        writeControlNow(AtvProtobuf.buildRemoteSetActive(FEATURE_CODE1));
                        if (!connected && configured) {
                            connected = true;
                            notifyState(true, false, connectedTvName, "متصل بـ " + connectedTvName + " عبر Wi-Fi ✓");
                        }
                    }
                    if (msg.hasStart) {
                        if (msg.started && !connected) {
                            connected = true;
                            notifyState(true, false, connectedTvName, "متصل بـ " + connectedTvName + " عبر Wi-Fi ✓");
                        }
                    }
                    if (msg.hasPingRequest) {
                        writeControlNow(AtvProtobuf.buildRemotePingResponse(msg.pingVal1));
                    }
                    if (msg.hasImeKeyInject || msg.hasImeShow || msg.hasTextFieldStatus || msg.hasImeBatchEdit) {
                        if (msg.imeCounter != 0 || msg.hasImeKeyInject || msg.hasImeBatchEdit) {
                            imeCounter = msg.imeCounter;
                        }
                        if (msg.hasImeBatchEdit) {
                            fieldCounter = msg.batchFieldCounter;
                        }
                        if (msg.hasTextFieldStatus) {
                            fieldCounter = msg.fieldCounter;
                            currentFieldValue = msg.fieldValue != null ? msg.fieldValue : "";
                            currentFieldLabel = msg.fieldLabel != null ? msg.fieldLabel : "";
                            notifyIme(currentFieldLabel, currentFieldValue);
                        }
                    }
                    if (msg.hasError && msg.errorValue) {
                        notifyState(connected, false, connectedTvName, "رسالة من التلفزيون: خطأ في الأمر");
                    }
                }
            } catch (SecurityException pinErr) {
                connected = false;
                notifyState(false, false, tvLabel, "تغيرت شهادة التلفزيون — يرجى إعادة الاقتران");
                return;
            } catch (Exception ex) {
                connected = false;
                if (sessionGen.get() == gen && !manualDisconnect) {
                    notifyState(false, false, tvLabel, "انقطع اتصال Wi-Fi (" + ex.getMessage() + ")");
                    if (retryAttempt < 3) {
                        int nextDelayMs = (retryAttempt + 1) * 2000;
                        mainHandler.postDelayed(() -> {
                            if (sessionGen.get() == gen && !manualDisconnect) {
                                connectControl(host, port, displayName, retryAttempt + 1);
                            }
                        }, nextDelayMs);
                    }
                }
            } finally {
                connected = false;
                if (sock != null) {
                    try {
                        sock.close();
                    } catch (Exception ignored) {
                    }
                }
                if (controlSocket == sock) {
                    controlSocket = null;
                    controlOut = null;
                }
            }
        });
    }

    private void sendControlFrame(final byte[] payload) {
        if (!isConnected()) {
            return;
        }
        writeExecutor.execute(() -> writeControlNow(payload));
    }

    private synchronized void writeControlNow(byte[] payload) {
        OutputStream out = controlOut;
        if (out == null || controlSocket == null || controlSocket.isClosed()) {
            return;
        }
        try {
            AtvProtobuf.writeFramed(out, payload);
        } catch (Exception ignored) {
        }
    }

    private SSLSocket openTlsSocket(String host, int port, int timeoutMs, final String expectedServerFp) throws Exception {
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        ks.setKeyEntry("client", identity.privateKey, new char[0], new Certificate[]{identity.certificate});

        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, new char[0]);

        TrustManager[] tm = new TrustManager[]{
            new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {}

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                    if (expectedServerFp != null && !expectedServerFp.isEmpty() && chain != null && chain.length > 0) {
                        try {
                            String actual = AtvClientIdentity.sha256Fingerprint(chain[0].getEncoded());
                            if (!expectedServerFp.equalsIgnoreCase(actual)) {
                                throw new SecurityException("بصمة التلفزيون لا تطابق الاقتران السابق");
                            }
                        } catch (SecurityException se) {
                            throw se;
                        } catch (Exception e) {
                            throw new SecurityException("تعذر التحقق من شهادة التلفزيون", e);
                        }
                    }
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }
        };

        SSLContext sc = SSLContext.getInstance("TLS");
        sc.init(kmf.getKeyManagers(), tm, new SecureRandom());

        Socket raw = new Socket();
        raw.connect(new InetSocketAddress(host, port), timeoutMs);
        raw.setTcpNoDelay(true);

        SSLSocket ssl = (SSLSocket) sc.getSocketFactory().createSocket(raw, host, port, true);
        ssl.setUseClientMode(true);
        ssl.setSoTimeout(timeoutMs);
        ssl.startHandshake();
        return ssl;
    }

    private void closePairingSocket() {
        try {
            if (pairingSocket != null) {
                pairingSocket.close();
            }
        } catch (Exception ignored) {
        }
        pairingSocket = null;
        pairingOut = null;
        pairingIn = null;
    }

    private void closeAllSockets() {
        waitingPin = false;
        connected = false;
        closePairingSocket();
        try {
            if (controlSocket != null) {
                controlSocket.close();
            }
        } catch (Exception ignored) {
        }
        controlSocket = null;
        controlOut = null;
    }

    private void notifyState(boolean conn, boolean waitPin, String tvName, String msg) {
        Listener l = listener;
        if (l != null) {
            mainHandler.post(() -> l.onAtvStateChanged(conn, waitPin, tvName, msg));
        }
    }

    private void notifyIme(String label, String val) {
        Listener l = listener;
        if (l != null) {
            mainHandler.post(() -> l.onAtvImeFieldChanged(label, val));
        }
    }
}
