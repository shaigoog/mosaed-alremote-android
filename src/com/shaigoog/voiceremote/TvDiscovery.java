package com.shaigoog.voiceremote;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public final class TvDiscovery {
    public static final class DiscoveredTv {
        public final String name;
        public final String host;
        public final int port;

        public DiscoveredTv(String name, String host, int port) {
            this.name = name;
            this.host = host;
            this.port = port;
        }
    }

    public interface Callback {
        void onScanFinished(List<DiscoveredTv> devices);
    }

    private static final String SERVICE_V2 = "_androidtvremote2._tcp.";
    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public TvDiscovery(Context context) {
        this.context = context.getApplicationContext();
    }

    public void discover(final Callback callback) {
        executor.execute(() -> {
            final LinkedHashMap<String, DiscoveredTv> found = new LinkedHashMap<>();
            WifiManager.MulticastLock lock = null;
            NsdManager nsd = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
            NsdManager.DiscoveryListener dl = null;

            try {
                WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
                if (wifi != null) {
                    lock = wifi.createMulticastLock("voiceremote:nsd");
                    lock.setReferenceCounted(false);
                    lock.acquire();
                }
            } catch (Exception ignored) {
            }

            if (nsd != null) {
                dl = new NsdManager.DiscoveryListener() {
                    @Override
                    public void onDiscoveryStarted(String regType) {}

                    @Override
                    public void onServiceFound(NsdServiceInfo info) {
                        if (info == null) return;
                        try {
                            nsd.resolveService(info, new NsdManager.ResolveListener() {
                                @Override
                                public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {}

                                @Override
                                public void onServiceResolved(NsdServiceInfo resolved) {
                                    InetAddress addr = resolved.getHost();
                                    if (addr != null) {
                                        String ip = addr.getHostAddress();
                                        if (ip != null && !ip.isEmpty()) {
                                            String sName = resolved.getServiceName();
                                            if (sName == null || sName.trim().isEmpty()) {
                                                sName = "Android TV (" + ip + ")";
                                            }
                                            int port = resolved.getPort() > 0 ? resolved.getPort() : 6466;
                                            synchronized (found) {
                                                found.put(ip, new DiscoveredTv(sName.trim(), ip, port));
                                            }
                                        }
                                    }
                                }
                            });
                        } catch (Exception ignored) {
                        }
                    }

                    @Override public void onServiceLost(NsdServiceInfo info) {}
                    @Override public void onDiscoveryStopped(String serviceType) {}
                    @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) {}
                    @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) {}
                };

                try {
                    nsd.discoverServices(SERVICE_V2, NsdManager.PROTOCOL_DNS_SD, dl);
                    Thread.sleep(2200);
                } catch (Exception ignored) {
                } finally {
                    try {
                        nsd.stopServiceDiscovery(dl);
                    } catch (Exception ignored) {
                    }
                }
            }

            if (lock != null && lock.isHeld()) {
                try {
                    lock.release();
                } catch (Exception ignored) {
                }
            }

            // Fallback bounded subnet scan on port 6467 in case router drops mDNS multicast
            if (found.isEmpty()) {
                List<DiscoveredTv> probed = probeLocalSubnetForAtv();
                for (DiscoveredTv tv : probed) {
                    found.put(tv.host, tv);
                }
            }

            final List<DiscoveredTv> result;
            synchronized (found) {
                result = new ArrayList<>(found.values());
            }
            if (callback != null) {
                mainHandler.post(() -> callback.onScanFinished(result));
            }
        });
    }

    private List<DiscoveredTv> probeLocalSubnetForAtv() {
        List<DiscoveredTv> list = new ArrayList<>();
        List<String> prefixes = collectLocalPrefixes();
        if (prefixes.isEmpty()) {
            return list;
        }
        ExecutorService pool = Executors.newFixedThreadPool(32);
        try {
            List<Callable<DiscoveredTv>> tasks = new ArrayList<>();
            for (String prefix : prefixes) {
                for (int host = 2; host <= 254; host++) {
                    final String ip = prefix + host;
                    tasks.add(() -> isPortOpen(ip, 6467, 180)
                        ? new DiscoveredTv("Android TV (" + ip + ")", ip, 6466)
                        : null);
                }
            }
            List<Future<DiscoveredTv>> futures = pool.invokeAll(tasks, 2200, TimeUnit.MILLISECONDS);
            for (Future<DiscoveredTv> f : futures) {
                if (f.isDone() && !f.isCancelled()) {
                    try {
                        DiscoveredTv tv = f.get();
                        if (tv != null) {
                            list.add(tv);
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            pool.shutdownNow();
        }
        return list;
    }

    private static boolean isPortOpen(String ip, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), timeoutMs);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private static List<String> collectLocalPrefixes() {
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
}
