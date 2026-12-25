package com.shaigoog.voiceremote;

public final class Tcl112Codec {
    static final int[] FAN_CODES = {0, 2, 3, 5};

    private static final byte[] RESET = {
        0x23, (byte) 0xCB, 0x26, 0x01, 0x24, 0x00, 0x03, 0x07,
        0x40, 0x00, 0x00, 0x00, 0x00, 0x03
    };

    private Tcl112Codec() {
    }

    public static byte[] resetFrame() {
        byte[] copy = RESET.clone();
        copy[5] = 0x24;
        copy[4] = 0x00;
        copy[13] = (byte) checksum(copy);
        return copy;
    }

    public static byte[] state(boolean power, int temp, int fanIndex, boolean swing) {
        return state(power, temp, fanIndex, swing, false);
    }

    public static byte[] state(boolean power, int temp, int fanIndex, boolean swing, boolean special) {
        byte[] out = RESET.clone();
        int clampedTemp = Math.max(16, Math.min(30, temp));
        int clampedFan = Math.max(0, Math.min(FAN_CODES.length - 1, fanIndex));
        out[5] = (byte) (power ? ((out[5] & 0xFF) | 0x04) : ((out[5] & 0xFF) & ~0x04));
        out[6] = 0x03; // Cool mode
        out[7] = (byte) ((31 - clampedTemp) & 0x0F);
        out[8] = (byte) ((out[8] & 0xC0) | (FAN_CODES[clampedFan] & 0x07) | (swing ? 56 : 0));
        out[12] = (byte) (special ? ((out[12] & 0xFF) | 0x80) : ((out[12] & 0xFF) & 0x7F));
        out[13] = (byte) checksum(out);
        return out;
    }

    public static int checksum(byte[] frame) {
        int sum = 0;
        for (int i = 0; i < frame.length - 1; i++) {
            sum += (frame[i] & 0xFF);
        }
        return sum & 0xFF;
    }

    public static boolean hasValidChecksum(byte[] frame) {
        if (frame == null || frame.length != 14) {
            return false;
        }
        return checksum(frame) == (frame[13] & 0xFF);
    }

    public static int[] waveform(byte[] frame) {
        IrTransmitter.PulseBuilder pb = new IrTransmitter.PulseBuilder();
        pb.pair(3000, 1650);
        for (byte b : frame) {
            int val = b & 0xFF;
            for (int bit = 0; bit < 8; bit++) {
                pb.pair(500, ((val >> bit) & 1) != 0 ? 1050 : 325);
            }
        }
        pb.level(true, 500);
        return pb.toArray();
    }
}
