package com.shaigoog.voiceremote;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppQosSettings;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public final class BtHidController {
    public interface Listener {
        void onBtStateChanged(boolean registered, boolean connected, String deviceName, String statusMessage);
    }

    public static final class BondedTv {
        public final String name;
        public final String address;
        public final BluetoothDevice device;

        public BondedTv(String name, String address, BluetoothDevice device) {
            this.name = name;
            this.address = address;
            this.device = device;
        }
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService callbackExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService reportExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger generation = new AtomicInteger(0);

    private BluetoothAdapter adapter;
    private BluetoothHidDevice hidDevice;
    private BluetoothDevice connectedDevice;
    private boolean appRegistered;
    private Listener listener;

    private final BluetoothProfile.ServiceListener profileListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile != BluetoothProfile.HID_DEVICE) {
                return;
            }
            if (!(proxy instanceof BluetoothHidDevice)) {
                return;
            }
            hidDevice = (BluetoothHidDevice) proxy;
            registerHidApp();
        }

        @Override
        public void onServiceDisconnected(int profile) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hidDevice = null;
                connectedDevice = null;
                appRegistered = false;
                notifyListener("انقطع اتصال خدمة Bluetooth HID");
            }
        }
    };

    public BtHidController(Context context, SharedPreferences prefs) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
        BluetoothManager bm = (BluetoothManager) this.context.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm != null) {
            this.adapter = bm.getAdapter();
        }
    }

    public static boolean isSupportedOnDevice() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public boolean hasConnectPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    public boolean isBluetoothEnabled() {
        return adapter != null && adapter.isEnabled();
    }

    public boolean isRegistered() {
        return appRegistered && hidDevice != null;
    }

    public boolean isConnected() {
        return hidDevice != null && connectedDevice != null;
    }

    public String getConnectedDeviceName() {
        if (connectedDevice == null || !hasConnectPermission()) {
            return prefs.getString(RemotePreferences.BT_DEVICE_NAME, "");
        }
        try {
            String n = connectedDevice.getName();
            return n != null && !n.isEmpty() ? n : connectedDevice.getAddress();
        } catch (SecurityException ex) {
            return prefs.getString(RemotePreferences.BT_DEVICE_NAME, "");
        }
    }

    public String start() {
        if (!isSupportedOnDevice()) {
            return "وضع كيبورد البلوتوث (HID) يتطلب Android 9 أو أحدث";
        }
        if (adapter == null) {
            return "الجهاز لا يدعم البلوتوث";
        }
        if (!hasConnectPermission()) {
            return "صلاحية البلوتوث مطلوبة للاتصال بالتلفزيون";
        }
        if (!adapter.isEnabled()) {
            return "شغّل البلوتوث في الهاتف أولاً";
        }
        if (hidDevice != null) {
            if (!appRegistered) {
                registerHidApp();
            }
            return "خدمة كيبورد البلوتوث جاهزة";
        }
        try {
            boolean ok = adapter.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE);
            return ok ? "جارٍ تجهيز الهاتف ككيبورد وريموت بلوتوث..." : "تعذر فتح خدمة Bluetooth HID";
        } catch (SecurityException ex) {
            return "صلاحية البلوتوث مرفوضة: " + ex.getMessage();
        }
    }

    public void stop() {
        generation.incrementAndGet();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && hidDevice != null && hasConnectPermission()) {
            try {
                if (connectedDevice != null) {
                    hidDevice.disconnect(connectedDevice);
                }
            } catch (SecurityException ignored) {
            }
            try {
                hidDevice.unregisterApp();
            } catch (SecurityException ignored) {
            }
            try {
                if (adapter != null) {
                    adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDevice);
                }
            } catch (Exception ignored) {
            }
        }
        hidDevice = null;
        connectedDevice = null;
        appRegistered = false;
        notifyListener("تم إيقاف اتصال البلوتوث");
    }

    public List<BondedTv> listBondedDevices() {
        List<BondedTv> list = new ArrayList<>();
        if (adapter == null || !hasConnectPermission()) {
            return list;
        }
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice d : bonded) {
                    String name = d.getName();
                    if (name == null || name.trim().isEmpty()) {
                        name = d.getAddress();
                    }
                    list.add(new BondedTv(name, d.getAddress(), d));
                }
            }
        } catch (SecurityException ignored) {
        }
        return list;
    }

    public void connectToDevice(BluetoothDevice device) {
        if (device == null) {
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            notifyListener("يتطلب Android 9 أو أحدث");
            return;
        }
        if (!hasConnectPermission()) {
            notifyListener("صلاحية البلوتوث مطلوبة");
            return;
        }
        if (hidDevice == null || !appRegistered) {
            prefs.edit()
                .putString(RemotePreferences.BT_DEVICE_ADDR, device.getAddress())
                .putString(RemotePreferences.BT_DEVICE_NAME, safeName(device))
                .apply();
            start();
            notifyListener("يتم تجهيز الخدمة قبل الاتصال بـ " + safeName(device));
            return;
        }
        try {
            String name = safeName(device);
            prefs.edit()
                .putString(RemotePreferences.BT_DEVICE_ADDR, device.getAddress())
                .putString(RemotePreferences.BT_DEVICE_NAME, name)
                .apply();
            hidDevice.connect(device);
            notifyListener("جارٍ الاتصال بـ " + name + "...");
        } catch (SecurityException ex) {
            notifyListener("تعذر الاتصال: " + ex.getMessage());
        }
    }

    public void tryReconnectSavedDevice() {
        String addr = prefs.getString(RemotePreferences.BT_DEVICE_ADDR, "");
        if (addr == null || addr.isEmpty() || adapter == null || !hasConnectPermission()) {
            return;
        }
        try {
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded != null) {
                for (BluetoothDevice d : bonded) {
                    if (addr.equalsIgnoreCase(d.getAddress())) {
                        connectToDevice(d);
                        return;
                    }
                }
            }
        } catch (SecurityException ignored) {
        }
    }

    public void disconnect() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && hidDevice != null && connectedDevice != null && hasConnectPermission()) {
            try {
                hidDevice.disconnect(connectedDevice);
            } catch (SecurityException ignored) {
            }
        }
        connectedDevice = null;
        notifyListener("تم قطع اتصال البلوتوث");
    }

    public void sendKeyboardKey(final int modifier, final int hidUsage) {
        if (!isConnected()) {
            return;
        }
        reportExecutor.execute(() -> {
            sendKeyboardRaw(modifier, hidUsage);
            sleepQuiet(18);
            sendKeyboardRaw(0, HidKeyMap.KEY_NONE);
            sleepQuiet(14);
        });
    }

    public void sendText(final String text, final boolean pressEnter, final boolean arabicLayout) {
        if (!isConnected() || text == null) {
            return;
        }
        final List<HidKeyMap.KeyStroke> strokes = HidKeyMap.encodeText(text, arabicLayout);
        reportExecutor.execute(() -> {
            for (HidKeyMap.KeyStroke ks : strokes) {
                sendKeyboardRaw(ks.modifier, ks.keyCode);
                sleepQuiet(16);
                sendKeyboardRaw(0, HidKeyMap.KEY_NONE);
                sleepQuiet(18);
            }
            if (pressEnter) {
                sendKeyboardRaw(0, HidKeyMap.KEY_ENTER);
                sleepQuiet(20);
                sendKeyboardRaw(0, HidKeyMap.KEY_NONE);
            }
        });
    }

    public void sendConsumerKey(final int consumerUsage) {
        if (!isConnected()) {
            return;
        }
        reportExecutor.execute(() -> {
            sendConsumerRaw(consumerUsage);
            sleepQuiet(24);
            sendConsumerRaw(0);
            sleepQuiet(16);
        });
    }

    public void sendMouseMove(final int dx, final int dy) {
        if (!isConnected()) {
            return;
        }
        reportExecutor.execute(() -> sendMouseRaw(0, dx, dy, 0));
    }

    public void sendMouseClick(final int buttonMask) {
        if (!isConnected()) {
            return;
        }
        reportExecutor.execute(() -> {
            sendMouseRaw(buttonMask, 0, 0, 0);
            sleepQuiet(25);
            sendMouseRaw(0, 0, 0, 0);
        });
    }

    public void sendMouseScroll(final int wheel) {
        if (!isConnected()) {
            return;
        }
        reportExecutor.execute(() -> sendMouseRaw(0, 0, 0, wheel));
    }

    private void registerHidApp() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || hidDevice == null || !hasConnectPermission()) {
            return;
        }
        final int gen = generation.incrementAndGet();
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
            "Mosaed AlRemote Keyboard",
            "Keyboard, Remote & Mouse",
            "Shaigoog",
            BluetoothHidDevice.SUBCLASS1_COMBO,
            HidKeyMap.REPORT_DESCRIPTOR
        );
        BluetoothHidDeviceAppQosSettings qos = new BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
            800, 9, 0, 11250, BluetoothHidDeviceAppQosSettings.MAX
        );
        BluetoothHidDevice.Callback cb = new BluetoothHidDevice.Callback() {
            @Override
            public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean registered) {
                if (generation.get() != gen) {
                    return;
                }
                appRegistered = registered;
                if (registered) {
                    if (pluggedDevice != null) {
                        connectedDevice = pluggedDevice;
                        notifyListener("متصل عبر البلوتوث بـ " + safeName(pluggedDevice));
                    } else {
                        notifyListener("جاهز — اختر التلفزيون من القائمة أو اقترن من إعدادات التلفزيون");
                        tryReconnectSavedDevice();
                    }
                } else {
                    connectedDevice = null;
                    notifyListener("فشل تسجيل الهاتف ككيبورد بلوتوث");
                }
            }

            @Override
            public void onConnectionStateChanged(BluetoothDevice device, int state) {
                if (generation.get() != gen) {
                    return;
                }
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    connectedDevice = device;
                    String name = safeName(device);
                    prefs.edit()
                        .putString(RemotePreferences.BT_DEVICE_ADDR, device.getAddress())
                        .putString(RemotePreferences.BT_DEVICE_NAME, name)
                        .apply();
                    notifyListener("متصل بالبلوتوث: " + name + " ✓");
                } else if (state == BluetoothProfile.STATE_CONNECTING) {
                    notifyListener("جارٍ توصيل البلوتوث...");
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    if (connectedDevice != null && device != null && connectedDevice.getAddress().equals(device.getAddress())) {
                        connectedDevice = null;
                    }
                    notifyListener("غير متصل بالبلوتوث");
                }
            }
        };
        try {
            hidDevice.registerApp(sdp, null, qos, callbackExecutor, cb);
        } catch (SecurityException ex) {
            notifyListener("صلاحية البلوتوث مطلوبة للتسجيل");
        }
    }

    private void sendKeyboardRaw(int mod, int keyCode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return;
        }
        BluetoothHidDevice dev = hidDevice;
        BluetoothDevice target = connectedDevice;
        if (dev == null || target == null || !hasConnectPermission()) {
            return;
        }
        try {
            dev.sendReport(target, HidKeyMap.REPORT_ID_KEYBOARD, HidKeyMap.keyboardReport(mod, keyCode));
        } catch (SecurityException ignored) {
        }
    }

    private void sendConsumerRaw(int usage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return;
        }
        BluetoothHidDevice dev = hidDevice;
        BluetoothDevice target = connectedDevice;
        if (dev == null || target == null || !hasConnectPermission()) {
            return;
        }
        try {
            dev.sendReport(target, HidKeyMap.REPORT_ID_CONSUMER, HidKeyMap.consumerReport(usage));
        } catch (SecurityException ignored) {
        }
    }

    private void sendMouseRaw(int buttons, int dx, int dy, int wheel) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return;
        }
        BluetoothHidDevice dev = hidDevice;
        BluetoothDevice target = connectedDevice;
        if (dev == null || target == null || !hasConnectPermission()) {
            return;
        }
        try {
            dev.sendReport(target, HidKeyMap.REPORT_ID_MOUSE, HidKeyMap.mouseReport(buttons, dx, dy, wheel));
        } catch (SecurityException ignored) {
        }
    }

    private String safeName(BluetoothDevice device) {
        if (device == null) {
            return "";
        }
        if (!hasConnectPermission()) {
            return "جهاز بلوتوث";
        }
        try {
            String n = device.getName();
            return (n != null && !n.trim().isEmpty()) ? n.trim() : device.getAddress();
        } catch (SecurityException ex) {
            return "جهاز بلوتوث";
        }
    }

    private void notifyListener(String msg) {
        Listener l = listener;
        if (l != null) {
            final boolean reg = isRegistered();
            final boolean conn = isConnected();
            final String devName = getConnectedDeviceName();
            mainHandler.post(() -> l.onBtStateChanged(reg, conn, devName, msg));
        }
    }

    private static void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
