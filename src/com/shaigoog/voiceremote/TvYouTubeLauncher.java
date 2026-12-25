package com.shaigoog.voiceremote;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TvYouTubeLauncher {
    public interface Callback {
        void onSuccess(String message);
        void onError(String message);
    }

    private static final String SSDP_ADDR = "239.255.255.250";
    private static final int SSDP_PORT = 1900;
    private static final Pattern LOCATION_PATTERN = Pattern.compile("(?im)^LOCATION:\\s*(.+?)\\s*$");
    private static final Pattern APP_URL_PATTERN = Pattern.compile("(?im)^Application-URL:\\s*(.+?)\\s*$");

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public TvYouTubeLauncher(Context context, SharedPreferences prefs) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
    }

    public boolean hasCachedEndpoint() {
        String url = prefs.getString(RemotePreferences.YOUTUBE_APP_URL, "");
        return url != null && !url.trim().isEmpty();
    }

    public void clearCachedEndpoint() {
        prefs.edit().remove(RemotePreferences.YOUTUBE_APP_URL).apply();
    }

    public void launch(final Callback callback) {
        executor.execute(() -> {
            try {
                String cached = prefs.getString(RemotePreferences.YOUTUBE_APP_URL, "");
                if (cached != null && !cached.trim().isEmpty() && launchAt(cached)) {
                    postSuccess(callback, "تم فتح يوتيوب على التلفزيون عبر Wi-Fi");
                    return;
                }

                String discovered = discoverDialAppUrl();
                if (discovered != null && launchAt(discovered)) {
                    prefs.edit().putString(RemotePreferences.YOUTUBE_APP_URL, discovered).apply();
                    postSuccess(callback, "تم فتح يوتيوب على التلفزيون عبر Wi-Fi");
                    return;
                }

                String probed = probeLocalSubnetForDial();
                if (probed != null && launchAt(probed)) {
                    prefs.edit().putString(RemotePreferences.YOUTUBE_APP_URL, probed).apply();
                    postSuccess(callback, "تم فتح يوتيوب على التلفزيون عبر Wi-Fi");
                    return;
                }

                postError(callback, "تعذر العثور على تلفزيون يدعم DIAL/YouTube على الشبكة. تأكد أن التلفزيون والهاتف على نفس الواي فاي أو اربط التلفزيون عبر واي فاي/بلوتوث.");
            } catch (Exception ex) {
                postError(callback, "تعذر فتح يوتيوب عبر الشبكة: " + ex.getMessage());
            }
        });
    }

    private void postSuccess(Callback callback, String msg) {
        if (callback != null) {
            mainHandler.post(() -> callback.onSuccess(msg));
        }
    }

    private void postError(Callback callback, String msg) {
        if (callback != null) {
            mainHandler.post(() -> callback.onError(msg));
        }
    }

    private String discoverDialAppUrl() {
        WifiManager.MulticastLock lock = null;
        try {
            WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            if (wifi != null) {
                lock = wifi.createMulticastLock("voiceremote:dial");
                lock.setReferenceCounted(false);
                lock.acquire();
            }
        } catch (Exception ignored) {
        }

        LinkedHashSet<String> locations = new LinkedHashSet<>();
        String[] targets = {
            "urn:dial-multiscreen-org:service:dial:1",
            "ssdp:all"
        };

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(700);
            InetAddress group = InetAddress.getByName(SSDP_ADDR);
            for (String st : targets) {
                String msearch = "M-SEARCH * HTTP/1.1\r\n"
                    + "HOST: 239.255.255.250:1900\r\n"
                    + "MAN: \"ssdp:discover\"\r\n"
                    + "MX: 1\r\n"
                    + "ST: " + st + "\r\n\r\n";
                byte[] data = msearch.getBytes(StandardCharsets.US_ASCII);
                DatagramPacket packet = new DatagramPacket(data, data.length, group, SSDP_PORT);
                try {
                    socket.send(packet);
                } catch (Exception ignored) {
                }
            }

            long deadline = System.currentTimeMillis() + 1800L;
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() < deadline) {
                DatagramPacket resp = new DatagramPacket(buf, buf.length);
                try {
                    socket.receive(resp);
                    String text = new String(resp.getData(), 0, resp.getLength(), StandardCharsets.UTF_8);
                    Matcher m = LOCATION_PATTERN.matcher(text);
                    if (m.find()) {
                        locations.add(m.group(1).trim());
                    }
                } catch (Exception timeoutOrErr) {
                    break;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (lock != null && lock.isHeld()) {
                try {
                    lock.release();
                } catch (Exception ignored) {
                }
            }
        }

        for (String loc : locations) {
            String appUrl = fetchDialApplicationUrl(loc);
            if (appUrl != null && !appUrl.isEmpty()) {
                return appUrl;
            }
        }
        return null;
    }

    private String fetchDialApplicationUrl(String locationUrl) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(locationUrl);
            if (!isLocalAddress(url.getHost())) {
                return null;
            }
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(600);
            conn.setReadTimeout(900);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "Mosaed-AlRemote/1.7");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 400) {
                return null;
            }
            String headerUrl = conn.getHeaderField("Application-URL");
            if (headerUrl != null && !headerUrl.trim().isEmpty()) {
                return headerUrl.trim();
            }
            try (InputStream is = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] tmp = new byte[1024];
                int n;
                while ((n = is.read(tmp)) != -1) {
                    out.write(tmp, 0, n);
                    if (out.size() > 65536) {
                        break;
                    }
                }
                String body = out.toString(StandardCharsets.UTF_8.name());
                Matcher m = APP_URL_PATTERN.matcher(body);
                if (m.find()) {
                    return m.group(1).trim();
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return null;
    }

    private String probeLocalSubnetForDial() {
        List<String> prefixes = collectLocalSubnetPrefixes();
        if (prefixes.isEmpty()) {
            return null;
        }
        ExecutorService pool = Executors.newFixedThreadPool(32);
        try {
            List<Callable<String>> tasks = new ArrayList<>();
            for (String prefix : prefixes) {
                for (int host = 2; host <= 254; host++) {
                    final String candidate = "http://" + prefix + host + ":8008/apps";
                    tasks.add(() -> checkDialEndpoint(candidate) ? candidate : null);
                }
            }
            List<Future<String>> futures = pool.invokeAll(tasks, 2200, TimeUnit.MILLISECONDS);
            for (Future<String> f : futures) {
                if (f.isDone() && !f.isCancelled()) {
                    try {
                        String found = f.get();
                        if (found != null) {
                            return found;
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            pool.shutdownNow();
        }
        return null;
    }

    private boolean checkDialEndpoint(String appsUrl) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(appsUrl + "/YouTube");
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(220);
            conn.setReadTimeout(350);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            return (code >= 200 && code < 400);
        } catch (Exception ignored) {
            return false;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private List<String> collectLocalSubnetPrefixes() {
        LinkedHashSet<String> prefixes = new LinkedHashSet<>();
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (!nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && addr.isSiteLocalAddress()) {
                        String ip = addr.getHostAddress();
                        int lastDot = ip.lastIndexOf('.');
                        if (lastDot > 0) {
                            prefixes.add(ip.substring(0, lastDot + 1));
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return new ArrayList<>(prefixes);
    }

    private static String intToIp(int i) {
        return (i & 0xFF) + "." + ((i >> 8) & 0xFF) + "." + ((i >> 16) & 0xFF) + "." + ((i >> 24) & 0xFF);
    }

    private boolean isLocalAddress(String host) {
        try {
            InetAddress addr = InetAddress.getByName(host);
            return addr.isSiteLocalAddress() || addr.isLinkLocalAddress();
        } catch (Exception ex) {
            return false;
        }
    }

    private boolean launchAt(String rawUrl) {
        HttpURLConnection conn = null;
        try {
            String base = rawUrl.trim();
            while (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            String lower = base.toLowerCase(Locale.US);
            String appsBase;
            if (lower.endsWith("/apps/youtube")) {
                appsBase = base.substring(0, base.length() - "/YouTube".length());
            } else if (lower.endsWith("/apps")) {
                appsBase = base;
            } else {
                appsBase = base + "/apps";
            }

            URL url = new URL(appsBase + "/YouTube");
            if (!isLocalAddress(url.getHost())) {
                return false;
            }
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(550);
            conn.setReadTimeout(1200);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(0);
            conn.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            conn.setRequestProperty("User-Agent", "Mosaed-AlRemote/1.7");
            try (OutputStream os = conn.getOutputStream()) {
                os.flush();
            }
            int code = conn.getResponseCode();
            return (code >= 200 && code < 400) || code == 409;
        } catch (Exception ex) {
            return false;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }
}
