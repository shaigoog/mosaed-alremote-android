package com.shaigoog.voiceremote;

import android.content.Context;
import android.content.SharedPreferences;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class TvConnectionHub {
    public static final String MODE_AUTO = "auto";
    public static final String MODE_WIFI = "wifi";
    public static final String MODE_BT = "bt";
    public static final String MODE_IR = "ir";

    private static TvConnectionHub instance;

    private final SharedPreferences prefs;
    private final AtvRemoteClient atvClient;
    private final BtHidController btHid;
    private final TvDiscovery discovery;
    private final TvYouTubeLauncher dialYouTube;

    private TvConnectionHub(Context context) {
        Context app = context.getApplicationContext();
        this.prefs = app.getSharedPreferences(RemotePreferences.FILE, Context.MODE_PRIVATE);
        this.atvClient = new AtvRemoteClient(prefs);
        this.btHid = new BtHidController(app, prefs);
        this.discovery = new TvDiscovery(app);
        this.dialYouTube = new TvYouTubeLauncher(app, prefs);
    }

    public static synchronized TvConnectionHub getInstance(Context context) {
        if (instance == null) {
            instance = new TvConnectionHub(context);
        }
        return instance;
    }

    public AtvRemoteClient getAtvClient() {
        return atvClient;
    }

    public BtHidController getBtHid() {
        return btHid;
    }

    public TvDiscovery getDiscovery() {
        return discovery;
    }

    public TvYouTubeLauncher getDialYouTube() {
        return dialYouTube;
    }

    public String getTransportMode() {
        String mode = prefs.getString(RemotePreferences.TV_TRANSPORT, MODE_AUTO);
        return mode != null ? mode : MODE_AUTO;
    }

    public void setTransportMode(String mode) {
        prefs.edit().putString(RemotePreferences.TV_TRANSPORT, mode != null ? mode : MODE_AUTO).apply();
    }

    public boolean isArabicBtLayout() {
        return prefs.getBoolean(RemotePreferences.BT_ARABIC_LAYOUT, true);
    }

    public void setArabicBtLayout(boolean arabic) {
        prefs.edit().putBoolean(RemotePreferences.BT_ARABIC_LAYOUT, arabic).apply();
    }

    public String resolveActiveTransport() {
        String pref = getTransportMode();
        if (MODE_WIFI.equals(pref)) {
            return atvClient.isConnected() ? MODE_WIFI : MODE_WIFI;
        }
        if (MODE_BT.equals(pref)) {
            return btHid.isConnected() ? MODE_BT : MODE_BT;
        }
        if (MODE_IR.equals(pref)) {
            return MODE_IR;
        }
        // Auto mode
        if (atvClient.isConnected()) {
            return MODE_WIFI;
        }
        if (btHid.isConnected()) {
            return MODE_BT;
        }
        return MODE_IR;
    }

    public boolean isKeyboardReady() {
        String active = resolveActiveTransport();
        if (MODE_WIFI.equals(active)) {
            return atvClient.isConnected();
        }
        if (MODE_BT.equals(active)) {
            return btHid.isConnected();
        }
        return false;
    }

    public String sendText(String text, boolean pressEnter) {
        if (text == null) {
            return "اكتب نصاً أولاً";
        }
        String active = resolveActiveTransport();
        if (MODE_WIFI.equals(active) && atvClient.isConnected()) {
            atvClient.replaceText(text);
            if (pressEnter) {
                atvClient.sendKey(AtvProtobuf.KEYCODE_ENTER);
            }
            return pressEnter ? "تم إرسال النص مع Enter عبر Wi-Fi" : "تم إرسال النص إلى التلفزيون عبر Wi-Fi";
        }
        if (MODE_BT.equals(active) && btHid.isConnected()) {
            btHid.sendText(text, pressEnter, isArabicBtLayout());
            return pressEnter ? "تمت كتابة النص مع Enter عبر البلوتوث" : "تم إرسال النص عبر البلوتوث";
        }
        // Fallback if user selected Wi-Fi/BT preference without connection, try the other connected one
        if (atvClient.isConnected()) {
            atvClient.replaceText(text);
            if (pressEnter) atvClient.sendKey(AtvProtobuf.KEYCODE_ENTER);
            return "تم إرسال النص عبر Wi-Fi";
        }
        if (btHid.isConnected()) {
            btHid.sendText(text, pressEnter, isArabicBtLayout());
            return "تم إرسال النص عبر البلوتوث";
        }
        throw new IllegalStateException("وصّل التلفزيون بالواي فاي أو البلوتوث أولاً للكتابة بكيبورد الهاتف");
    }

    public String sendTextAsKeys(String text, boolean pressEnter) {
        if (text == null) {
            return "";
        }
        if (MODE_BT.equals(resolveActiveTransport()) && btHid.isConnected()) {
            btHid.sendText(text, pressEnter, isArabicBtLayout());
            return "تم إرسال المفاتيح عبر البلوتوث";
        }
        if (atvClient.isConnected()) {
            atvClient.sendAsciiKeysFallback(text, pressEnter);
            return "تم إرسال المفاتيح عبر Wi-Fi";
        }
        if (btHid.isConnected()) {
            btHid.sendText(text, pressEnter, isArabicBtLayout());
            return "تم إرسال المفاتيح عبر البلوتوث";
        }
        throw new IllegalStateException("وصّل التلفزيون أولاً");
    }

    public void searchOnYouTube(String query, TvYouTubeLauncher.Callback cb) {
        String trimmed = query != null ? query.trim() : "";
        if (atvClient.isConnected()) {
            try {
                if (trimmed.isEmpty()) {
                    atvClient.sendAppLink("https://www.youtube.com");
                    if (cb != null) cb.onSuccess("تم فتح يوتيوب على التلفزيون عبر Wi-Fi");
                } else {
                    String encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name());
                    atvClient.sendAppLink("https://www.youtube.com/results?search_query=" + encoded);
                    if (cb != null) cb.onSuccess("تم البحث في يوتيوب عن: " + trimmed);
                }
                return;
            } catch (Exception ignored) {
            }
        }
        if (btHid.isConnected() && !trimmed.isEmpty()) {
            btHid.sendConsumerKey(HidKeyMap.CONSUMER_SEARCH);
            btHid.sendText(trimmed, true, isArabicBtLayout());
            if (cb != null) cb.onSuccess("تم إرسال البحث عبر البلوتوث: " + trimmed);
            return;
        }
        if (trimmed.isEmpty()) {
            dialYouTube.launch(cb);
        } else if (cb != null) {
            cb.onError("للبحث في يوتيوب بالكيبورد، وصّل التلفزيون عبر واي فاي (Android TV) أو بلوتوث أولاً");
        }
    }

    public String sendBackspace() {
        String active = resolveActiveTransport();
        if ((MODE_WIFI.equals(active) || !btHid.isConnected()) && atvClient.isConnected()) {
            atvClient.sendKey(AtvProtobuf.KEYCODE_DEL);
            return "مسح";
        }
        if (btHid.isConnected()) {
            btHid.sendKeyboardKey(0, HidKeyMap.KEY_BACKSPACE);
            return "مسح";
        }
        throw new IllegalStateException("وصّل التلفزيون بالواي فاي أو البلوتوث أولاً");
    }

    public String sendEnter() {
        String active = resolveActiveTransport();
        if ((MODE_WIFI.equals(active) || !btHid.isConnected()) && atvClient.isConnected()) {
            atvClient.sendKey(AtvProtobuf.KEYCODE_ENTER);
            return "إدخال / بحث";
        }
        if (btHid.isConnected()) {
            btHid.sendKeyboardKey(0, HidKeyMap.KEY_ENTER);
            return "إدخال / بحث";
        }
        throw new IllegalStateException("وصّل التلفزيون بالواي فاي أو البلوتوث أولاً");
    }

    public String sendSpace() {
        String active = resolveActiveTransport();
        if ((MODE_WIFI.equals(active) || !btHid.isConnected()) && atvClient.isConnected()) {
            atvClient.sendKey(AtvProtobuf.KEYCODE_SPACE);
            return "مسافة";
        }
        if (btHid.isConnected()) {
            btHid.sendKeyboardKey(0, HidKeyMap.KEY_SPACE);
            return "مسافة";
        }
        throw new IllegalStateException("وصّل التلفزيون بالواي فاي أو البلوتوث أولاً");
    }

    public String sendLanguageSwitch() {
        if (btHid.isConnected()) {
            btHid.sendKeyboardKey(HidKeyMap.MOD_LEFT_CTRL, HidKeyMap.KEY_SPACE);
            return "تم إرسال اختصار تبديل اللغة (Ctrl+Space)";
        }
        if (atvClient.isConnected()) {
            atvClient.sendKey(204); // KEYCODE_LANGUAGE_SWITCH
            return "تم إرسال تبديل لغة الكيبورد";
        }
        throw new IllegalStateException("وصّل التلفزيون بالبلوتوث أو الواي فاي أولاً");
    }

    public String executeRemoteAction(RemoteCommand cmd, int tvIrProfile, IrTransmitter transmitter) {
        if (cmd == null) {
            throw new IllegalArgumentException("أمر غير معروف");
        }
        if ("type_text".equals(cmd.action)) {
            return sendText(cmd.text, false);
        }
        if ("search_text".equals(cmd.action)) {
            if (atvClient.isConnected()) {
                try {
                    String q = cmd.text != null ? cmd.text.trim() : "";
                    String encoded = URLEncoder.encode(q, StandardCharsets.UTF_8.name());
                    atvClient.sendAppLink("https://www.youtube.com/results?search_query=" + encoded);
                    return "تم البحث عن: " + q;
                } catch (Exception ignored) {
                }
            }
            return sendText(cmd.text, true);
        }

        String pref = getTransportMode();
        if (!MODE_IR.equals(pref)) {
            boolean wantWifi = MODE_WIFI.equals(pref) || (MODE_AUTO.equals(pref) && atvClient.isConnected());
            if (wantWifi && atvClient.isConnected()) {
                String res = executeViaWifi(cmd);
                if (res != null) {
                    return res;
                }
            }
            boolean wantBt = MODE_BT.equals(pref) || (MODE_AUTO.equals(pref) && btHid.isConnected());
            if (wantBt && btHid.isConnected()) {
                String res = executeViaBt(cmd);
                if (res != null) {
                    return res;
                }
            }
            // In auto mode if user requested a mode explicitly but it wasn't connected, throw clear message if IR also not ready
            if (MODE_WIFI.equals(pref) && !atvClient.isConnected()) {
                throw new IllegalStateException("التلفزيون غير متصل عبر Wi-Fi حالياً");
            }
            if (MODE_BT.equals(pref) && !btHid.isConnected()) {
                throw new IllegalStateException("التلفزيون غير متصل عبر البلوتوث حالياً");
            }
        }

        if (transmitter != null && transmitter.isAvailable() && tvIrProfile >= 0) {
            return TvProfiles.execute(tvIrProfile, cmd, transmitter);
        }
        throw new IllegalStateException("وصّل التلفزيون عبر Wi-Fi أو البلوتوث أو اضبط كود IR أولاً");
    }

    private String executeViaWifi(RemoteCommand cmd) {
        if ("youtube".equals(cmd.action)) {
            atvClient.sendAppLink("https://www.youtube.com");
            return "تم فتح يوتيوب عبر Wi-Fi";
        }
        Integer kc = mapActionToAtvKeyCode(cmd.action);
        if (kc != null) {
            atvClient.sendKey(kc);
            return labelForAction(cmd.action, "Wi-Fi");
        }
        return null;
    }

    private String executeViaBt(RemoteCommand cmd) {
        String a = cmd.action;
        if ("navigate_up".equals(a)) { btHid.sendKeyboardKey(0, HidKeyMap.KEY_UP); return labelForAction(a, "بلوتوث"); }
        if ("navigate_down".equals(a)) { btHid.sendKeyboardKey(0, HidKeyMap.KEY_DOWN); return labelForAction(a, "بلوتوث"); }
        if ("navigate_left".equals(a)) { btHid.sendKeyboardKey(0, HidKeyMap.KEY_LEFT); return labelForAction(a, "بلوتوث"); }
        if ("navigate_right".equals(a)) { btHid.sendKeyboardKey(0, HidKeyMap.KEY_RIGHT); return labelForAction(a, "بلوتوث"); }
        if ("ok".equals(a)) { btHid.sendKeyboardKey(0, HidKeyMap.KEY_ENTER); return labelForAction(a, "بلوتوث"); }
        if ("back".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_BACK); return labelForAction(a, "بلوتوث"); }
        if ("home".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_HOME); return labelForAction(a, "بلوتوث"); }
        if ("menu".equals(a)) { btHid.sendKeyboardKey(0, HidKeyMap.KEY_APP_MENU); return labelForAction(a, "بلوتوث"); }
        if ("power".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_POWER); return labelForAction(a, "بلوتوث"); }
        if ("mute".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_MUTE); return labelForAction(a, "بلوتوث"); }
        if ("volume_up".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_VOLUME_UP); return labelForAction(a, "بلوتوث"); }
        if ("volume_down".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_VOLUME_DOWN); return labelForAction(a, "بلوتوث"); }
        if ("channel_up".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_CHANNEL_UP); return labelForAction(a, "بلوتوث"); }
        if ("channel_down".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_CHANNEL_DOWN); return labelForAction(a, "بلوتوث"); }
        if ("media_play_pause".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_PLAY_PAUSE); return labelForAction(a, "بلوتوث"); }
        if ("media_rewind".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_REWIND); return labelForAction(a, "بلوتوث"); }
        if ("media_fast_forward".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_FAST_FORWARD); return labelForAction(a, "بلوتوث"); }
        if ("search".equals(a)) { btHid.sendConsumerKey(HidKeyMap.CONSUMER_SEARCH); return labelForAction(a, "بلوتوث"); }
        if ("mouse_toggle".equals(a)) {
            btHid.sendMouseClick(1);
            return "نقر الماوس (بلوتوث)";
        }
        if (a != null && a.startsWith("digit_") && a.length() == 7) {
            int d = a.charAt(6) - '0';
            int code = HidKeyMap.keyboardDigitCode(d);
            if (code != 0) {
                btHid.sendKeyboardKey(0, code);
                return "رقم " + d + " (بلوتوث)";
            }
        }
        return null;
    }

    private static Integer mapActionToAtvKeyCode(String action) {
        if (action == null) return null;
        switch (action) {
            case "power": return AtvProtobuf.KEYCODE_POWER;
            case "mute": return AtvProtobuf.KEYCODE_VOLUME_MUTE;
            case "volume_up": return AtvProtobuf.KEYCODE_VOLUME_UP;
            case "volume_down": return AtvProtobuf.KEYCODE_VOLUME_DOWN;
            case "home": return AtvProtobuf.KEYCODE_HOME;
            case "menu": return AtvProtobuf.KEYCODE_MENU;
            case "back": return AtvProtobuf.KEYCODE_BACK;
            case "ok": return AtvProtobuf.KEYCODE_DPAD_CENTER;
            case "navigate_up": return AtvProtobuf.KEYCODE_DPAD_UP;
            case "navigate_down": return AtvProtobuf.KEYCODE_DPAD_DOWN;
            case "navigate_left": return AtvProtobuf.KEYCODE_DPAD_LEFT;
            case "navigate_right": return AtvProtobuf.KEYCODE_DPAD_RIGHT;
            case "channel_up": return AtvProtobuf.KEYCODE_CHANNEL_UP;
            case "channel_down": return AtvProtobuf.KEYCODE_CHANNEL_DOWN;
            case "media_play_pause": return AtvProtobuf.KEYCODE_MEDIA_PLAY_PAUSE;
            case "media_rewind": return AtvProtobuf.KEYCODE_MEDIA_REWIND;
            case "media_fast_forward": return AtvProtobuf.KEYCODE_MEDIA_FAST_FORWARD;
            case "media_next": return AtvProtobuf.KEYCODE_MEDIA_NEXT;
            case "media_previous": return AtvProtobuf.KEYCODE_MEDIA_PREVIOUS;
            case "input": return AtvProtobuf.KEYCODE_TV_INPUT;
            case "settings": return AtvProtobuf.KEYCODE_SETTINGS;
            case "guide": return AtvProtobuf.KEYCODE_GUIDE;
            case "info": return AtvProtobuf.KEYCODE_INFO;
            case "search": return AtvProtobuf.KEYCODE_SEARCH;
            case "backspace": return AtvProtobuf.KEYCODE_DEL;
            case "enter": return AtvProtobuf.KEYCODE_ENTER;
            default:
                if (action.startsWith("digit_") && action.length() == 7) {
                    int d = action.charAt(6) - '0';
                    if (d >= 0 && d <= 9) {
                        return AtvProtobuf.KEYCODE_0 + d;
                    }
                }
                return null;
        }
    }

    private static String labelForAction(String action, String via) {
        switch (action) {
            case "power": return "تشغيل / إطفاء التلفزيون (" + via + ")";
            case "mute": return "كتم الصوت (" + via + ")";
            case "volume_up": return "رفع الصوت (" + via + ")";
            case "volume_down": return "خفض الصوت (" + via + ")";
            case "home": return "الرئيسية (" + via + ")";
            case "menu": return "القائمة (" + via + ")";
            case "back": return "رجوع (" + via + ")";
            case "ok": return "موافق OK (" + via + ")";
            case "navigate_up": return "أعلى (" + via + ")";
            case "navigate_down": return "أسفل (" + via + ")";
            case "navigate_left": return "يسار (" + via + ")";
            case "navigate_right": return "يمين (" + via + ")";
            case "channel_up": return "القناة التالية (" + via + ")";
            case "channel_down": return "القناة السابقة (" + via + ")";
            case "media_play_pause": return "تشغيل / إيقاف مؤقت (" + via + ")";
            case "media_rewind": return "ترجيع (" + via + ")";
            case "media_fast_forward": return "تقديم (" + via + ")";
            case "input": return "تغيير المصدر HDMI (" + via + ")";
            case "settings": return "الإعدادات (" + via + ")";
            case "search": return "البحث (" + via + ")";
            default: return "تم التنفيذ (" + via + ")";
        }
    }
}
