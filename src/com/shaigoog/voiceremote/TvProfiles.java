package com.shaigoog.voiceremote;

public final class TvProfiles {
    public static final class Profile {
        public final String name;
        public final int protocol;
        public final int device;
        public final int subDevice;
        public final int power;
        public final int mute;
        public final int volumeUp;
        public final int volumeDown;
        public final int home;
        public final int menu;
        public final int back;
        public final int ok;

        public Profile(String name, int protocol, int device, int subDevice,
                       int power, int mute, int volumeUp, int volumeDown,
                       int home, int menu, int back, int ok) {
            this.name = name;
            this.protocol = protocol;
            this.device = device;
            this.subDevice = subDevice;
            this.power = power;
            this.mute = mute;
            this.volumeUp = volumeUp;
            this.volumeDown = volumeDown;
            this.home = home;
            this.menu = menu;
            this.back = back;
            this.ok = ok;
        }
    }

    private static final Profile[] ITEMS = {
        new Profile("Geepas RID 10777", 1, 0, 247, 12, 17, 16, 15, 81, 18, 10, 23),
        new Profile("Geepas Videocon", 1, 28, 227, 18, -1, 26, 30, -1, 12, 94, 96),
        new Profile("Geepas Changhong", 1, 64, 191, 18, -1, 71, 70, -1, 91, 68, 10),
        new Profile("Geepas Hisense", 1, 0, 191, 13, 14, 68, 67, 32, 20, 72, 21),
        new Profile("Geepas Akai Android", 1, 1, 114, 30, 92, 10, 6, -1, 28, 24, 95),
        new Profile("TCL", 3, 15, -1, 42, 63, 47, 46, 8, 8, 39, 244),
        new Profile("LG", 1, 4, -1, 8, 9, 2, 3, -1, 67, 40, 68),
        new Profile("Samsung", 2, 7, 7, 2, 15, 7, 11, -1, 26, 45, 88),
        new Profile("Philips Vestel", 4, 0, -1, 12, 13, 16, 17, -1, 46, -1, -1),
        new Profile("JVC", 5, 3, -1, 23, 28, 30, 31, -1, 122, 91, 10)
    };

    private TvProfiles() {
    }

    public static int count() {
        return ITEMS.length;
    }

    public static String name(int index) {
        if (index < 0 || index >= ITEMS.length) {
            return "غير مضبوط";
        }
        return ITEMS[index].name;
    }

    public static Profile get(int index) {
        if (index < 0 || index >= ITEMS.length) {
            return null;
        }
        return ITEMS[index];
    }

    public static String sendTest(int profileIndex, IrTransmitter transmitter) {
        Profile p = get(profileIndex);
        if (p == null) {
            throw new IllegalArgumentException("رقم كود التلفزيون غير صحيح");
        }
        int code = p.mute >= 0 ? p.mute : p.power;
        transmitter.sendProtocol(p.protocol, p.device, p.subDevice, code);
        String what = p.mute >= 0 ? "كتم الصوت" : "الطاقة";
        return "تم إرسال تجربة " + what + " — " + p.name;
    }

    public static String execute(int profileIndex, RemoteCommand cmd, IrTransmitter transmitter) {
        Profile p = get(profileIndex);
        if (p == null) {
            throw new IllegalArgumentException("اختر كود التلفزيون الصحيح من الإعدادات أولاً");
        }

        int function = -1;
        String label;

        switch (cmd.action) {
            case "power":
                function = p.power;
                label = "تم إرسال زر تشغيل/إطفاء التلفزيون";
                break;
            case "mute":
                function = p.mute;
                label = "تم إرسال كتم صوت التلفزيون";
                break;
            case "volume_up":
                function = p.volumeUp;
                label = "تم رفع صوت التلفزيون";
                break;
            case "volume_down":
                function = p.volumeDown;
                label = "تم خفض صوت التلفزيون";
                break;
            case "home":
                function = p.home;
                label = "تم إرسال زر الرئيسية للتلفزيون";
                break;
            case "menu":
                function = p.menu;
                label = "تم إرسال زر القائمة للتلفزيون";
                break;
            case "back":
                function = p.back;
                label = "تم إرسال زر الرجوع للتلفزيون";
                break;
            case "ok":
                function = p.ok;
                label = "تم إرسال زر OK للتلفزيون";
                break;
            case "mouse_toggle":
                if (profileIndex == 0) {
                    function = 65;
                }
                label = "تم تبديل وضع فأرة التلفزيون";
                break;
            case "navigate_up":
                if (profileIndex == 0) {
                    function = 19;
                } else if (profileIndex == 6) {
                    function = 64; // LG NEC up fallback
                }
                label = "تم التحرك للأعلى";
                break;
            case "navigate_down":
                if (profileIndex == 0) {
                    function = 20;
                } else if (profileIndex == 6) {
                    function = 65;
                }
                label = "تم التحرك للأسفل";
                break;
            case "navigate_left":
                if (profileIndex == 0) {
                    function = 21;
                } else if (profileIndex == 6) {
                    function = 7;
                }
                label = "تم التحرك لليسار";
                break;
            case "navigate_right":
                if (profileIndex == 0) {
                    function = 22;
                } else if (profileIndex == 6) {
                    function = 6;
                }
                label = "تم التحرك لليمين";
                break;
            case "youtube":
                if (profileIndex == 0) {
                    function = 26;
                }
                label = "تم إرسال زر يوتيوب";
                break;
            default:
                throw new IllegalArgumentException("هذا الزر غير متاح عبر IR لهذا التلفزيون (استخدم واي فاي أو بلوتوث)");
        }

        if (function < 0) {
            throw new IllegalArgumentException("الزر غير متوفر في بروفايل IR الحالي (" + p.name + ")");
        }
        transmitter.sendProtocol(p.protocol, p.device, p.subDevice, function);
        return label;
    }
}
