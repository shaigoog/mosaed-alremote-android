package com.shaigoog.voiceremote;

import android.content.Context;
import android.hardware.ConsumerIrManager;
import java.util.ArrayList;

public final class IrTransmitter {
    public static final int PROTOCOL_NEC = 1;
    public static final int PROTOCOL_SAMSUNG_NEC = 2;
    public static final int PROTOCOL_RCA_38 = 3;
    public static final int PROTOCOL_RC5 = 4;
    public static final int PROTOCOL_JVC = 5;

    private static final int MAX_TOTAL_DURATION_US = 1900000;
    private final ConsumerIrManager irManager;
    private boolean rc5Toggle;

    public static final class PulseBuilder {
        private final ArrayList<Integer> list = new ArrayList<>();
        private boolean expectMark = true;

        public void level(boolean mark, int durationUs) {
            if (durationUs <= 0) {
                return;
            }
            if (list.isEmpty()) {
                if (!mark) {
                    return;
                }
                list.add(durationUs);
                expectMark = false;
                return;
            }
            boolean lastWasMark = !expectMark;
            if (mark == lastWasMark) {
                int lastIdx = list.size() - 1;
                list.set(lastIdx, list.get(lastIdx) + durationUs);
            } else {
                list.add(durationUs);
                expectMark = !mark;
            }
        }

        public void pair(int markUs, int spaceUs) {
            level(true, markUs);
            level(false, spaceUs);
        }

        public int[] toArray() {
            int[] out = new int[list.size()];
            for (int i = 0; i < out.length; i++) {
                out[i] = list.get(i);
            }
            return out;
        }
    }

    public IrTransmitter(Context context) {
        ConsumerIrManager mgr = null;
        try {
            mgr = (ConsumerIrManager) context.getSystemService(Context.CONSUMER_IR_SERVICE);
        } catch (RuntimeException ignored) {
        }
        this.irManager = mgr;
    }

    public boolean isAvailable() {
        if (irManager == null) {
            return false;
        }
        try {
            return irManager.hasIrEmitter();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public synchronized void transmit(int carrierFrequency, int[] pattern) {
        if (irManager == null || !isAvailable()) {
            throw new IllegalStateException("منفذ الأشعة تحت الحمراء غير متاح في هذا الهاتف");
        }
        if (pattern == null || pattern.length < 3) {
            throw new IllegalArgumentException("نمط الإشارة غير صالح");
        }
        long total = 0L;
        for (int p : pattern) {
            if (p <= 0) {
                throw new IllegalArgumentException("توجد مدة نبضة غير صالحة");
            }
            total += p;
        }
        if (total > MAX_TOTAL_DURATION_US) {
            throw new IllegalArgumentException("مدة الإشارة تتجاوز الحد المسموح");
        }
        irManager.transmit(carrierFrequency, pattern);
    }

    public void sendProtocol(int protocol, int device, int subDevice, int function) {
        switch (protocol) {
            case PROTOCOL_NEC:
                sendNec(device, subDevice, function, 9000, 4500);
                break;
            case PROTOCOL_SAMSUNG_NEC:
                sendNec(device, subDevice, function, 4500, 4500);
                break;
            case PROTOCOL_RCA_38:
                sendRca38(device, function);
                break;
            case PROTOCOL_RC5:
                sendRc5(device, function);
                break;
            case PROTOCOL_JVC:
                sendJvc(device, function);
                break;
            default:
                throw new IllegalArgumentException("بروتوكول غير مدعوم: " + protocol);
        }
    }

    private void sendNec(int device, int subDevice, int function, int headerMark, int headerSpace) {
        int b0 = device & 0xFF;
        int b1 = (subDevice >= 0) ? (subDevice & 0xFF) : ((~b0) & 0xFF);
        int b2 = function & 0xFF;
        int b3 = (~b2) & 0xFF;

        PulseBuilder pb = new PulseBuilder();
        pb.pair(headerMark, headerSpace);
        appendLsb(pb, b0, 8, 560, 1690, 560);
        appendLsb(pb, b1, 8, 560, 1690, 560);
        appendLsb(pb, b2, 8, 560, 1690, 560);
        appendLsb(pb, b3, 8, 560, 1690, 560);
        pb.level(true, 560);
        transmit(38000, pb.toArray());
    }

    private void sendRca38(int device, int function) {
        int dev = device & 0x0F;
        int cmd = function & 0xFF;
        int invDev = (~dev) & 0x0F;
        int invCmd = (~cmd) & 0xFF;

        PulseBuilder pb = new PulseBuilder();
        pb.pair(3680, 3680);
        appendMsb(pb, dev, 4, 460, 1840, 920);
        appendMsb(pb, cmd, 8, 460, 1840, 920);
        appendMsb(pb, invDev, 4, 460, 1840, 920);
        appendMsb(pb, invCmd, 8, 460, 1840, 920);
        pb.level(true, 460);
        transmit(38700, pb.toArray());
    }

    private void sendRc5(int device, int function) {
        PulseBuilder pb = new PulseBuilder();
        boolean extended = (function & 0x40) != 0;
        rc5Toggle = !rc5Toggle;

        // Start bit 1 (space-mark)
        appendManchesterOne(pb, 889);
        // Field/Start bit 2 (inverted bit 6 of command in RC5)
        if (extended) {
            appendManchesterZero(pb, 889);
        } else {
            appendManchesterOne(pb, 889);
        }
        // Toggle bit
        if (rc5Toggle) {
            appendManchesterOne(pb, 889);
        } else {
            appendManchesterZero(pb, 889);
        }
        // 5-bit address MSB-first
        for (int bit = 4; bit >= 0; bit--) {
            if (((device >> bit) & 1) != 0) {
                appendManchesterOne(pb, 889);
            } else {
                appendManchesterZero(pb, 889);
            }
        }
        // 6-bit command MSB-first
        for (int bit = 5; bit >= 0; bit--) {
            if (((function >> bit) & 1) != 0) {
                appendManchesterOne(pb, 889);
            } else {
                appendManchesterZero(pb, 889);
            }
        }
        pb.level(false, 25000);
        transmit(36000, pb.toArray());
    }

    private void sendJvc(int device, int function) {
        PulseBuilder pb = new PulseBuilder();
        pb.pair(8432, 4216);
        appendLsb(pb, device & 0xFF, 8, 527, 1581, 527);
        appendLsb(pb, function & 0xFF, 8, 527, 1581, 527);
        pb.level(true, 527);
        transmit(38000, pb.toArray());
    }

    private static void appendLsb(PulseBuilder pb, int data, int bits, int markUs, int oneSpaceUs, int zeroSpaceUs) {
        for (int i = 0; i < bits; i++) {
            pb.pair(markUs, ((data >> i) & 1) != 0 ? oneSpaceUs : zeroSpaceUs);
        }
    }

    private static void appendMsb(PulseBuilder pb, int data, int bits, int markUs, int oneSpaceUs, int zeroSpaceUs) {
        for (int i = bits - 1; i >= 0; i--) {
            pb.pair(markUs, ((data >> i) & 1) != 0 ? oneSpaceUs : zeroSpaceUs);
        }
    }

    private static void appendManchesterOne(PulseBuilder pb, int halfBitUs) {
        pb.level(false, halfBitUs);
        pb.level(true, halfBitUs);
    }

    private static void appendManchesterZero(PulseBuilder pb, int halfBitUs) {
        pb.level(true, halfBitUs);
        pb.level(false, halfBitUs);
    }
}
