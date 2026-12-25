package com.shaigoog.voiceremote;

import android.content.SharedPreferences;

public final class AcRemote {
    private static final String PREF_TEMP = "ac_temperature";
    private static final String PREF_POWER = "ac_power";
    private static final String PREF_FAN = "ac_fan";
    private static final String PREF_SWING = "ac_swing";

    private static final String[] PROFILES = {
        "Super General RID 4971 — TCL 112",
        "Super General — TCL 112 (بديل)",
        "General Supreme / AUX YKR-H/102E"
    };

    private static final int[] ELECTRA_FAN = {5, 3, 2, 1};

    private final SharedPreferences prefs;
    private final IrTransmitter transmitter;

    public AcRemote(SharedPreferences prefs, IrTransmitter transmitter) {
        this.prefs = prefs;
        this.transmitter = transmitter;
    }

    public static int profileCount() {
        return PROFILES.length;
    }

    public static String profileName(int index) {
        if (index < 0 || index >= PROFILES.length) {
            return "غير مضبوط";
        }
        return PROFILES[index];
    }

    public int getTemperature() {
        return prefs.getInt(PREF_TEMP, 24);
    }

    public boolean isPowerOn() {
        return prefs.getBoolean(PREF_POWER, false);
    }

    public String sendTest(int profileIndex) {
        if (profileIndex < 0 || profileIndex >= PROFILES.length) {
            throw new IllegalArgumentException("رقم كود المكيف غير صحيح");
        }
        sendFrame(profileIndex, true, 24, 1, false);
        return "تم إرسال تجربة التبريد 24° — " + PROFILES[profileIndex];
    }

    public String execute(int profileIndex, RemoteCommand cmd) {
        if (profileIndex < 0 || profileIndex >= PROFILES.length) {
            throw new IllegalArgumentException("اختر كود المكيف الصحيح من الإعدادات أولاً");
        }

        int temp = prefs.getInt(PREF_TEMP, 24);
        boolean power = prefs.getBoolean(PREF_POWER, false);
        int fan = prefs.getInt(PREF_FAN, 0);
        boolean swing = prefs.getBoolean(PREF_SWING, false);

        String action = cmd.action;
        String label;
        switch (action) {
            case "power_on":
                power = true;
                label = "تم تشغيل المكيف على " + temp + "°";
                break;
            case "power_off":
                power = false;
                label = "تم إطفاء المكيف";
                break;
            case "power_temp":
                power = true;
                temp = clampTemp(cmd.value);
                label = "تم تشغيل المكيف على " + temp + "°";
                break;
            case "temperature":
                power = true;
                temp = clampTemp(cmd.value);
                label = "تم ضبط حرارة المكيف على " + temp + "°";
                break;
            case "temp_up":
                power = true;
                temp = clampTemp(temp + 1);
                label = "تم رفع حرارة المكيف إلى " + temp + "°";
                break;
            case "temp_down":
                power = true;
                temp = clampTemp(temp - 1);
                label = "تم خفض حرارة المكيف إلى " + temp + "°";
                break;
            case "fan":
                power = true;
                fan = (fan + 1) % 4;
                label = "تم تغيير سرعة مروحة المكيف (" + fanLabel(fan) + ")";
                break;
            case "swing":
                power = true;
                swing = !swing;
                label = swing ? "تم تشغيل تأرجح المكيف" : "تم إيقاف تأرجح المكيف";
                break;
            default:
                throw new IllegalArgumentException("أمر مكيف غير مدعوم: " + action);
        }

        sendFrame(profileIndex, power, temp, fan, swing);

        prefs.edit()
            .putBoolean(PREF_POWER, power)
            .putInt(PREF_TEMP, temp)
            .putInt(PREF_FAN, fan)
            .putBoolean(PREF_SWING, swing)
            .apply();

        return label;
    }

    private void sendFrame(int profileIndex, boolean power, int temp, int fan, boolean swing) {
        if (profileIndex == 0 || profileIndex == 1) {
            boolean alt = (profileIndex == 1);
            byte[] frame = Tcl112Codec.state(power, temp, fan, swing, alt);
            transmitter.transmit(38000, Tcl112Codec.waveform(frame));
        } else {
            byte[] frame = electraState(power, temp, fan, swing);
            transmitter.transmit(38000, electraWaveform(frame));
        }
    }

    private static byte[] electraState(boolean power, int temp, int fan, boolean swing) {
        int clampedTemp = clampTemp(temp);
        int clampedFan = Math.max(0, Math.min(ELECTRA_FAN.length - 1, fan));
        byte[] out = new byte[13];
        out[0] = (byte) 0xC3;
        out[1] = (byte) (((clampedTemp - 8) & 0x1F) << 3);
        out[2] = (byte) (swing ? 0x00 : 0xE0);
        out[4] = (byte) ((ELECTRA_FAN[clampedFan] & 0x07) << 5);
        out[6] = 0x20; // Cool mode
        out[9] = (byte) (power ? 0x20 : 0x00);
        int sum = 0;
        for (int i = 0; i < 12; i++) {
            sum += (out[i] & 0xFF);
        }
        out[12] = (byte) (sum & 0xFF);
        return out;
    }

    private static int[] electraWaveform(byte[] frame) {
        IrTransmitter.PulseBuilder pb = new IrTransmitter.PulseBuilder();
        pb.pair(9166, 4470);
        for (byte b : frame) {
            int val = b & 0xFF;
            for (int bit = 0; bit < 8; bit++) {
                pb.pair(646, ((val >> bit) & 1) != 0 ? 1647 : 547);
            }
        }
        pb.level(true, 646);
        return pb.toArray();
    }

    private static int clampTemp(int temp) {
        return Math.max(16, Math.min(30, temp));
    }

    private static String fanLabel(int fan) {
        switch (fan) {
            case 0: return "تلقائي";
            case 1: return "منخفض";
            case 2: return "متوسط";
            case 3: return "عالي";
            default: return String.valueOf(fan);
        }
    }
}
