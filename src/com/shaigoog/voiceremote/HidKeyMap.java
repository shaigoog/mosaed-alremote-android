package com.shaigoog.voiceremote;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class HidKeyMap {
    public static final byte REPORT_ID_KEYBOARD = 1;
    public static final byte REPORT_ID_CONSUMER = 2;
    public static final byte REPORT_ID_MOUSE = 3;

    public static final int MOD_LEFT_CTRL = 0x01;
    public static final int MOD_LEFT_SHIFT = 0x02;
    public static final int MOD_LEFT_ALT = 0x04;
    public static final int MOD_LEFT_GUI = 0x08;

    // USB HID Keyboard/Keypad Page (0x07) usages (all <= 0x65)
    public static final int KEY_NONE = 0x00;
    public static final int KEY_ENTER = 0x28;
    public static final int KEY_ESC = 0x29;
    public static final int KEY_BACKSPACE = 0x2A;
    public static final int KEY_TAB = 0x2B;
    public static final int KEY_SPACE = 0x2C;
    public static final int KEY_RIGHT = 0x4F;
    public static final int KEY_LEFT = 0x50;
    public static final int KEY_DOWN = 0x51;
    public static final int KEY_UP = 0x52;
    public static final int KEY_APP_MENU = 0x65;

    // USB HID Consumer Page (0x0C) usages (<= 0x029C)
    public static final int CONSUMER_POWER = 0x0030;
    public static final int CONSUMER_MENU = 0x0040;
    public static final int CONSUMER_MENU_PICK = 0x0041;
    public static final int CONSUMER_MENU_UP = 0x0042;
    public static final int CONSUMER_MENU_DOWN = 0x0043;
    public static final int CONSUMER_MENU_LEFT = 0x0044;
    public static final int CONSUMER_MENU_RIGHT = 0x0045;
    public static final int CONSUMER_CHANNEL_UP = 0x009C;
    public static final int CONSUMER_CHANNEL_DOWN = 0x009D;
    public static final int CONSUMER_FAST_FORWARD = 0x00B3;
    public static final int CONSUMER_REWIND = 0x00B4;
    public static final int CONSUMER_NEXT_TRACK = 0x00B5;
    public static final int CONSUMER_PREV_TRACK = 0x00B6;
    public static final int CONSUMER_STOP = 0x00B7;
    public static final int CONSUMER_PLAY_PAUSE = 0x00CD;
    public static final int CONSUMER_MUTE = 0x00E2;
    public static final int CONSUMER_VOLUME_UP = 0x00E9;
    public static final int CONSUMER_VOLUME_DOWN = 0x00EA;
    public static final int CONSUMER_SEARCH = 0x0221;
    public static final int CONSUMER_HOME = 0x0223;
    public static final int CONSUMER_BACK = 0x0224;

    public static final byte[] REPORT_DESCRIPTOR = {
        // --- Report ID 1: Standard Boot Keyboard (8 bytes) ---
        0x05, 0x01,             // Usage Page (Generic Desktop)
        0x09, 0x06,             // Usage (Keyboard)
        (byte) 0xA1, 0x01,      // Collection (Application)
        (byte) 0x85, 0x01,      //   Report ID (1)
        0x05, 0x07,             //   Usage Page (Keyboard/Keypad)
        0x19, (byte) 0xE0,      //   Usage Minimum (Left Control)
        0x29, (byte) 0xE7,      //   Usage Maximum (Right GUI)
        0x15, 0x00,             //   Logical Minimum (0)
        0x25, 0x01,             //   Logical Maximum (1)
        0x75, 0x01,             //   Report Size (1)
        (byte) 0x95, 0x08,      //   Report Count (8)
        (byte) 0x81, 0x02,      //   Input (Data, Variable, Absolute)
        (byte) 0x95, 0x01,      //   Report Count (1)
        0x75, 0x08,             //   Report Size (8)
        (byte) 0x81, 0x01,      //   Input (Constant)
        (byte) 0x95, 0x06,      //   Report Count (6)
        0x75, 0x08,             //   Report Size (8)
        0x15, 0x00,             //   Logical Minimum (0)
        0x25, 0x65,             //   Logical Maximum (101)
        0x05, 0x07,             //   Usage Page (Keyboard/Keypad)
        0x19, 0x00,             //   Usage Minimum (0)
        0x29, 0x65,             //   Usage Maximum (101)
        (byte) 0x81, 0x00,      //   Input (Data, Array)
        (byte) 0xC0,            // End Collection

        // --- Report ID 2: Consumer Control (2 bytes LE usage) ---
        0x05, 0x0C,             // Usage Page (Consumer Devices)
        0x09, 0x01,             // Usage (Consumer Control)
        (byte) 0xA1, 0x01,      // Collection (Application)
        (byte) 0x85, 0x02,      //   Report ID (2)
        0x15, 0x00,             //   Logical Minimum (0)
        0x26, (byte) 0x9C, 0x02,//   Logical Maximum (0x029C)
        0x19, 0x00,             //   Usage Minimum (0)
        0x2A, (byte) 0x9C, 0x02,//   Usage Maximum (0x029C)
        0x75, 0x10,             //   Report Size (16)
        (byte) 0x95, 0x01,      //   Report Count (1)
        (byte) 0x81, 0x00,      //   Input (Data, Array, Absolute)
        (byte) 0xC0,            // End Collection

        // --- Report ID 3: Relative Mouse + Wheel (4 bytes) ---
        0x05, 0x01,             // Usage Page (Generic Desktop)
        0x09, 0x02,             // Usage (Mouse)
        (byte) 0xA1, 0x01,      // Collection (Application)
        (byte) 0x85, 0x03,      //   Report ID (3)
        0x09, 0x01,             //   Usage (Pointer)
        (byte) 0xA1, 0x00,      //   Collection (Physical)
        0x05, 0x09,             //     Usage Page (Buttons)
        0x19, 0x01,             //     Usage Minimum (Button 1)
        0x29, 0x03,             //     Usage Maximum (Button 3)
        0x15, 0x00,             //     Logical Minimum (0)
        0x25, 0x01,             //     Logical Maximum (1)
        (byte) 0x95, 0x03,      //     Report Count (3)
        0x75, 0x01,             //     Report Size (1)
        (byte) 0x81, 0x02,      //     Input (Data, Variable, Absolute)
        (byte) 0x95, 0x01,      //     Report Count (1)
        0x75, 0x05,             //     Report Size (5)
        (byte) 0x81, 0x01,      //     Input (Constant)
        0x05, 0x01,             //     Usage Page (Generic Desktop)
        0x09, 0x30,             //     Usage (X)
        0x09, 0x31,             //     Usage (Y)
        0x09, 0x38,             //     Usage (Wheel)
        0x15, (byte) 0x81,      //     Logical Minimum (-127)
        0x25, 0x7F,             //     Logical Maximum (127)
        0x75, 0x08,             //     Report Size (8)
        (byte) 0x95, 0x03,      //     Report Count (3)
        (byte) 0x81, 0x06,      //     Input (Data, Variable, Relative)
        (byte) 0xC0,            //   End Collection
        (byte) 0xC0             // End Collection
    };

    public static final class KeyStroke {
        public final int modifier;
        public final int keyCode;

        public KeyStroke(int modifier, int keyCode) {
            this.modifier = modifier;
            this.keyCode = keyCode;
        }
    }

    private static final Map<Character, KeyStroke> US_MAP = new HashMap<>();
    private static final Map<Character, KeyStroke> AR_MAP = new HashMap<>();

    static {
        // Letters a-z
        for (int i = 0; i < 26; i++) {
            char lower = (char) ('a' + i);
            char upper = (char) ('A' + i);
            int code = 0x04 + i;
            US_MAP.put(lower, new KeyStroke(0, code));
            US_MAP.put(upper, new KeyStroke(MOD_LEFT_SHIFT, code));
        }

        // Digits 1-9, 0 (also accept Eastern Arabic digits)
        int[] digitCodes = {0x27, 0x1E, 0x1F, 0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26};
        char[] shiftedDigits = {')', '!', '@', '#', '$', '%', '^', '&', '*', '('};
        for (int d = 0; d <= 9; d++) {
            US_MAP.put((char) ('0' + d), new KeyStroke(0, digitCodes[d]));
            US_MAP.put(shiftedDigits[d], new KeyStroke(MOD_LEFT_SHIFT, digitCodes[d]));
            AR_MAP.put((char) ('0' + d), new KeyStroke(0, digitCodes[d]));
            AR_MAP.put((char) ('\u0660' + d), new KeyStroke(0, digitCodes[d]));
        }

        // Whitespace / control
        US_MAP.put('\n', new KeyStroke(0, KEY_ENTER));
        US_MAP.put('\r', new KeyStroke(0, KEY_ENTER));
        US_MAP.put('\t', new KeyStroke(0, KEY_TAB));
        US_MAP.put(' ', new KeyStroke(0, KEY_SPACE));
        US_MAP.put('\b', new KeyStroke(0, KEY_BACKSPACE));

        AR_MAP.put('\n', new KeyStroke(0, KEY_ENTER));
        AR_MAP.put('\r', new KeyStroke(0, KEY_ENTER));
        AR_MAP.put('\t', new KeyStroke(0, KEY_TAB));
        AR_MAP.put(' ', new KeyStroke(0, KEY_SPACE));
        AR_MAP.put('\b', new KeyStroke(0, KEY_BACKSPACE));

        // Punctuation (US QWERTY)
        US_MAP.put('-', new KeyStroke(0, 0x2D));
        US_MAP.put('_', new KeyStroke(MOD_LEFT_SHIFT, 0x2D));
        US_MAP.put('=', new KeyStroke(0, 0x2E));
        US_MAP.put('+', new KeyStroke(MOD_LEFT_SHIFT, 0x2E));
        US_MAP.put('[', new KeyStroke(0, 0x2F));
        US_MAP.put('{', new KeyStroke(MOD_LEFT_SHIFT, 0x2F));
        US_MAP.put(']', new KeyStroke(0, 0x30));
        US_MAP.put('}', new KeyStroke(MOD_LEFT_SHIFT, 0x30));
        US_MAP.put('\\', new KeyStroke(0, 0x31));
        US_MAP.put('|', new KeyStroke(MOD_LEFT_SHIFT, 0x31));
        US_MAP.put(';', new KeyStroke(0, 0x33));
        US_MAP.put(':', new KeyStroke(MOD_LEFT_SHIFT, 0x33));
        US_MAP.put('\'', new KeyStroke(0, 0x34));
        US_MAP.put('"', new KeyStroke(MOD_LEFT_SHIFT, 0x34));
        US_MAP.put('`', new KeyStroke(0, 0x35));
        US_MAP.put('~', new KeyStroke(MOD_LEFT_SHIFT, 0x35));
        US_MAP.put(',', new KeyStroke(0, 0x36));
        US_MAP.put('<', new KeyStroke(MOD_LEFT_SHIFT, 0x36));
        US_MAP.put('.', new KeyStroke(0, 0x37));
        US_MAP.put('>', new KeyStroke(MOD_LEFT_SHIFT, 0x37));
        US_MAP.put('/', new KeyStroke(0, 0x38));
        US_MAP.put('?', new KeyStroke(MOD_LEFT_SHIFT, 0x38));

        // Arabic-101 physical keyboard mapping onto USB HID usages
        AR_MAP.put('ذ', new KeyStroke(0, 0x35));
        AR_MAP.put('ض', new KeyStroke(0, 0x14));
        AR_MAP.put('ص', new KeyStroke(0, 0x1A));
        AR_MAP.put('ث', new KeyStroke(0, 0x08));
        AR_MAP.put('ق', new KeyStroke(0, 0x15));
        AR_MAP.put('ف', new KeyStroke(0, 0x17));
        AR_MAP.put('غ', new KeyStroke(0, 0x1C));
        AR_MAP.put('إ', new KeyStroke(MOD_LEFT_SHIFT, 0x1C));
        AR_MAP.put('ع', new KeyStroke(0, 0x18));
        AR_MAP.put('ه', new KeyStroke(0, 0x0C));
        AR_MAP.put('خ', new KeyStroke(0, 0x12));
        AR_MAP.put('ح', new KeyStroke(0, 0x13));
        AR_MAP.put('ج', new KeyStroke(0, 0x2F));
        AR_MAP.put('د', new KeyStroke(0, 0x30));

        AR_MAP.put('ش', new KeyStroke(0, 0x04));
        AR_MAP.put('س', new KeyStroke(0, 0x16));
        AR_MAP.put('ي', new KeyStroke(0, 0x07));
        AR_MAP.put('ب', new KeyStroke(0, 0x09));
        AR_MAP.put('ل', new KeyStroke(0, 0x0A));
        AR_MAP.put('ا', new KeyStroke(0, 0x0B));
        AR_MAP.put('أ', new KeyStroke(MOD_LEFT_SHIFT, 0x0B));
        AR_MAP.put('ت', new KeyStroke(0, 0x0D));
        AR_MAP.put('ن', new KeyStroke(0, 0x0E));
        AR_MAP.put('م', new KeyStroke(0, 0x0F));
        AR_MAP.put('ك', new KeyStroke(0, 0x33));
        AR_MAP.put('ط', new KeyStroke(0, 0x34));

        AR_MAP.put('ئ', new KeyStroke(0, 0x1D));
        AR_MAP.put('ء', new KeyStroke(0, 0x1B));
        AR_MAP.put('ؤ', new KeyStroke(0, 0x06));
        AR_MAP.put('ر', new KeyStroke(0, 0x19));
        AR_MAP.put('ى', new KeyStroke(0, 0x11));
        AR_MAP.put('آ', new KeyStroke(MOD_LEFT_SHIFT, 0x11));
        AR_MAP.put('ة', new KeyStroke(0, 0x10));
        AR_MAP.put('و', new KeyStroke(0, 0x36));
        AR_MAP.put('ز', new KeyStroke(0, 0x37));
        AR_MAP.put('ظ', new KeyStroke(0, 0x38));

        AR_MAP.put('،', new KeyStroke(MOD_LEFT_SHIFT, 0x0E));
        AR_MAP.put('؛', new KeyStroke(MOD_LEFT_SHIFT, 0x13));
        AR_MAP.put('؟', new KeyStroke(MOD_LEFT_SHIFT, 0x38));
        AR_MAP.put('ـ', new KeyStroke(MOD_LEFT_SHIFT, 0x0D));
        AR_MAP.put('.', new KeyStroke(MOD_LEFT_SHIFT, 0x37));
    }

    private HidKeyMap() {
    }

    public static byte[] keyboardReport(int modifier, int keyCode) {
        return new byte[] {
            (byte) (modifier & 0xFF),
            0x00,
            (byte) (keyCode & 0xFF),
            0x00, 0x00, 0x00, 0x00, 0x00
        };
    }

    public static byte[] consumerReport(int usage) {
        return new byte[] {
            (byte) (usage & 0xFF),
            (byte) ((usage >> 8) & 0xFF)
        };
    }

    public static byte[] mouseReport(int buttons, int dx, int dy, int wheel) {
        return new byte[] {
            (byte) (buttons & 0x07),
            clampSignedByte(dx),
            clampSignedByte(dy),
            clampSignedByte(wheel)
        };
    }

    public static KeyStroke strokeForChar(char c, boolean preferArabicLayout) {
        if (preferArabicLayout) {
            KeyStroke ar = AR_MAP.get(c);
            if (ar != null) {
                return ar;
            }
        }
        return US_MAP.get(c);
    }

    public static List<KeyStroke> encodeText(String text, boolean preferArabicLayout) {
        List<KeyStroke> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u0640') {
                continue;
            }
            if (!preferArabicLayout) {
                KeyStroke us = US_MAP.get(c);
                if (us != null) {
                    out.add(us);
                    continue;
                }
            }
            KeyStroke ks = strokeForChar(c, preferArabicLayout);
            if (ks != null) {
                out.add(ks);
            }
        }
        return out;
    }

    public static int keyboardDigitCode(int digit) {
        if (digit == 0) {
            return 0x27;
        }
        if (digit >= 1 && digit <= 9) {
            return 0x1E + (digit - 1);
        }
        return KEY_NONE;
    }

    private static byte clampSignedByte(int v) {
        int clamped = Math.max(-127, Math.min(127, v));
        return (byte) clamped;
    }
}
