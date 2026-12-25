package com.shaigoog.voiceremote;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class AtvProtobuf {
    public static final int MAX_FRAME_BYTES = 65536;

    // Pairing constants (pairingmessage.proto)
    public static final int PROTOCOL_VERSION_2 = 2;
    public static final int STATUS_OK = 200;
    public static final int STATUS_ERROR = 400;
    public static final int STATUS_BAD_CONFIGURATION = 401;
    public static final int STATUS_BAD_SECRET = 402;
    public static final int ROLE_TYPE_INPUT = 1;
    public static final int ENCODING_HEXADECIMAL = 3;

    // Remote direction constants
    public static final int DIRECTION_START_LONG = 1;
    public static final int DIRECTION_END_LONG = 2;
    public static final int DIRECTION_SHORT = 3;

    // Android RemoteKeyCode constants (remotemessage.proto)
    public static final int KEYCODE_HOME = 3;
    public static final int KEYCODE_BACK = 4;
    public static final int KEYCODE_0 = 7;
    public static final int KEYCODE_DPAD_UP = 19;
    public static final int KEYCODE_DPAD_DOWN = 20;
    public static final int KEYCODE_DPAD_LEFT = 21;
    public static final int KEYCODE_DPAD_RIGHT = 22;
    public static final int KEYCODE_DPAD_CENTER = 23;
    public static final int KEYCODE_VOLUME_UP = 24;
    public static final int KEYCODE_VOLUME_DOWN = 25;
    public static final int KEYCODE_POWER = 26;
    public static final int KEYCODE_A = 29;
    public static final int KEYCODE_COMMA = 55;
    public static final int KEYCODE_PERIOD = 56;
    public static final int KEYCODE_SHIFT_LEFT = 59;
    public static final int KEYCODE_TAB = 61;
    public static final int KEYCODE_SPACE = 62;
    public static final int KEYCODE_ENTER = 66;
    public static final int KEYCODE_DEL = 67;
    public static final int KEYCODE_MINUS = 69;
    public static final int KEYCODE_EQUALS = 70;
    public static final int KEYCODE_SLASH = 76;
    public static final int KEYCODE_AT = 77;
    public static final int KEYCODE_PLUS = 81;
    public static final int KEYCODE_MENU = 82;
    public static final int KEYCODE_SEARCH = 84;
    public static final int KEYCODE_MEDIA_PLAY_PAUSE = 85;
    public static final int KEYCODE_MEDIA_STOP = 86;
    public static final int KEYCODE_MEDIA_NEXT = 87;
    public static final int KEYCODE_MEDIA_PREVIOUS = 88;
    public static final int KEYCODE_MEDIA_REWIND = 89;
    public static final int KEYCODE_MEDIA_FAST_FORWARD = 90;
    public static final int KEYCODE_VOLUME_MUTE = 164;
    public static final int KEYCODE_INFO = 165;
    public static final int KEYCODE_CHANNEL_UP = 166;
    public static final int KEYCODE_CHANNEL_DOWN = 167;
    public static final int KEYCODE_GUIDE = 172;
    public static final int KEYCODE_CAPTIONS = 175;
    public static final int KEYCODE_SETTINGS = 176;
    public static final int KEYCODE_TV_INPUT = 178;

    private static final int WIRE_VARINT = 0;
    private static final int WIRE_FIXED64 = 1;
    private static final int WIRE_LENGTH = 2;
    private static final int WIRE_FIXED32 = 5;

    private AtvProtobuf() {
    }

    public static final class ParsedPairing {
        public int protocolVersion;
        public int status;
        public int requestCase;
        public boolean hasRequestAck;
        public String serverName = "";
        public boolean hasOption;
        public boolean hasConfigAck;
        public boolean hasSecretAck;
    }

    public static final class ParsedRemote {
        public boolean hasConfigure;
        public int configureCode1;
        public String remoteModel = "";
        public boolean hasSetActive;
        public int setActiveValue;
        public boolean hasPingRequest;
        public int pingVal1;
        public int pingVal2;
        public boolean hasStart;
        public boolean started;
        public boolean hasVolume;
        public int volumeLevel;
        public int volumeMax;
        public boolean volumeMuted;
        public boolean hasImeShow;
        public boolean hasImeKeyInject;
        public boolean hasTextFieldStatus;
        public int fieldCounter;
        public String fieldValue = "";
        public int fieldStart;
        public int fieldEnd;
        public String fieldLabel = "";
        public boolean hasImeBatchEdit;
        public int imeCounter;
        public int batchFieldCounter;
        public String currentAppPackage = "";
        public boolean hasError;
        public boolean errorValue;
    }

    // --- Framing & Varint helpers ---

    public static void writeVarint(ByteArrayOutputStream out, long value) {
        long v = value;
        while ((v & ~0x7FL) != 0L) {
            out.write((int) ((v & 0x7FL) | 0x80L));
            v >>>= 7;
        }
        out.write((int) (v & 0x7FL));
    }

    public static void writeFramed(OutputStream out, byte[] message) throws IOException {
        ByteArrayOutputStream prefix = new ByteArrayOutputStream(5);
        writeVarint(prefix, message.length);
        out.write(prefix.toByteArray());
        out.write(message);
        out.flush();
    }

    public static byte[] readFramed(InputStream in) throws IOException {
        int len = readRawVarint32(in);
        if (len < 0) {
            return null;
        }
        if (len > MAX_FRAME_BYTES) {
            throw new IOException("حجم رسالة الشبكة أكبر من الحد المسموح: " + len);
        }
        byte[] buf = new byte[len];
        int off = 0;
        while (off < len) {
            int r = in.read(buf, off, len - off);
            if (r < 0) {
                throw new EOFException("انقطع الاتصال أثناء قراءة الرسالة");
            }
            off += r;
        }
        return buf;
    }

    private static int readRawVarint32(InputStream in) throws IOException {
        int result = 0;
        int shift = 0;
        while (shift < 32) {
            int b = in.read();
            if (b < 0) {
                if (shift == 0) {
                    return -1;
                }
                throw new EOFException("نهاية غير متوقعة أثناء قراءة البروتوكول");
            }
            result |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return result;
            }
            shift += 7;
        }
        throw new IOException("بيانات varint غير صالحة");
    }

    private static void writeTag(ByteArrayOutputStream out, int field, int wireType) {
        writeVarint(out, ((long) field << 3) | wireType);
    }

    private static void writeVarintField(ByteArrayOutputStream out, int field, int val) {
        if (val == 0) {
            return;
        }
        writeTag(out, field, WIRE_VARINT);
        writeVarint(out, val & 0xFFFFFFFFL);
    }

    private static void writeVarintFieldAlways(ByteArrayOutputStream out, int field, int val) {
        writeTag(out, field, WIRE_VARINT);
        writeVarint(out, val & 0xFFFFFFFFL);
    }

    private static void writeStringField(ByteArrayOutputStream out, int field, String val) {
        if (val == null || val.isEmpty()) {
            return;
        }
        byte[] bytes = val.getBytes(StandardCharsets.UTF_8);
        writeBytesField(out, field, bytes);
    }

    private static void writeBytesField(ByteArrayOutputStream out, int field, byte[] bytes) {
        if (bytes == null) {
            return;
        }
        writeTag(out, field, WIRE_LENGTH);
        writeVarint(out, bytes.length);
        out.write(bytes, 0, bytes.length);
    }

    // --- PairingMessage builders ---

    public static byte[] buildPairingRequest(String serviceName, String clientName) {
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        writeStringField(req, 1, serviceName);
        writeStringField(req, 2, clientName);
        return wrapPairing(10, req.toByteArray());
    }

    public static byte[] buildPairingOptionInputHex() {
        ByteArrayOutputStream enc = new ByteArrayOutputStream();
        writeVarintField(enc, 1, ENCODING_HEXADECIMAL);
        writeVarintField(enc, 2, 6);

        ByteArrayOutputStream opt = new ByteArrayOutputStream();
        writeBytesField(opt, 1, enc.toByteArray()); // input_encodings
        writeVarintField(opt, 3, ROLE_TYPE_INPUT);  // preferred_role
        return wrapPairing(20, opt.toByteArray());
    }

    public static byte[] buildPairingConfigurationInputHex() {
        ByteArrayOutputStream enc = new ByteArrayOutputStream();
        writeVarintField(enc, 1, ENCODING_HEXADECIMAL);
        writeVarintField(enc, 2, 6);

        ByteArrayOutputStream cfg = new ByteArrayOutputStream();
        writeBytesField(cfg, 1, enc.toByteArray()); // encoding
        writeVarintField(cfg, 2, ROLE_TYPE_INPUT);  // client_role
        return wrapPairing(30, cfg.toByteArray());
    }

    public static byte[] buildPairingSecret(byte[] secret) {
        ByteArrayOutputStream sec = new ByteArrayOutputStream();
        writeBytesField(sec, 1, secret);
        return wrapPairing(40, sec.toByteArray());
    }

    private static byte[] wrapPairing(int fieldNum, byte[] payload) {
        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        writeVarintField(msg, 1, PROTOCOL_VERSION_2);
        writeVarintField(msg, 2, STATUS_OK);
        writeBytesField(msg, fieldNum, payload);
        return msg.toByteArray();
    }

    // --- RemoteMessage builders ---

    public static byte[] buildRemoteConfigure(int code1, String model, String vendor, String packageName, String appVersion) {
        ByteArrayOutputStream info = new ByteArrayOutputStream();
        writeStringField(info, 1, model);
        writeStringField(info, 2, vendor);
        writeVarintField(info, 3, 1);
        writeStringField(info, 4, "1");
        writeStringField(info, 5, packageName);
        writeStringField(info, 6, appVersion);

        ByteArrayOutputStream cfg = new ByteArrayOutputStream();
        writeVarintField(cfg, 1, code1);
        writeBytesField(cfg, 2, info.toByteArray());

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        writeBytesField(msg, 1, cfg.toByteArray());
        return msg.toByteArray();
    }

    public static byte[] buildRemoteSetActive(int active) {
        ByteArrayOutputStream sa = new ByteArrayOutputStream();
        writeVarintField(sa, 1, active);

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        writeBytesField(msg, 2, sa.toByteArray());
        return msg.toByteArray();
    }

    public static byte[] buildRemotePingResponse(int val1) {
        ByteArrayOutputStream pr = new ByteArrayOutputStream();
        writeVarintFieldAlways(pr, 1, val1);

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        writeBytesField(msg, 9, pr.toByteArray());
        return msg.toByteArray();
    }

    public static byte[] buildRemoteKeyInject(int keyCode, int direction) {
        ByteArrayOutputStream ki = new ByteArrayOutputStream();
        writeVarintField(ki, 1, keyCode);
        writeVarintField(ki, 2, direction);

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        writeBytesField(msg, 10, ki.toByteArray());
        return msg.toByteArray();
    }

    public static byte[] buildRemoteImeBatchEditReplace(
            int imeCounter, int fieldCounter, int start, int end, String text) {
        ByteArrayOutputStream imeObj = new ByteArrayOutputStream();
        writeVarintFieldAlways(imeObj, 1, Math.max(0, start));
        writeVarintFieldAlways(imeObj, 2, Math.max(0, end));
        if (text != null) {
            byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
            writeBytesField(imeObj, 3, utf8);
        }

        ByteArrayOutputStream editInfo = new ByteArrayOutputStream();
        writeVarintField(editInfo, 1, 1); // operation 1: replace [start, end)
        writeBytesField(editInfo, 2, imeObj.toByteArray());

        ByteArrayOutputStream batch = new ByteArrayOutputStream();
        writeVarintFieldAlways(batch, 1, imeCounter);
        writeVarintFieldAlways(batch, 2, fieldCounter);
        writeBytesField(batch, 3, editInfo.toByteArray());

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        writeBytesField(msg, 21, batch.toByteArray());
        return msg.toByteArray();
    }

    public static byte[] buildRemoteAppLinkLaunch(String url) {
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        writeStringField(req, 1, url);

        ByteArrayOutputStream msg = new ByteArrayOutputStream();
        writeBytesField(msg, 90, req.toByteArray());
        return msg.toByteArray();
    }

    // --- Decoders ---

    public static ParsedPairing parsePairing(byte[] data) {
        ParsedPairing res = new ParsedPairing();
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            int field = tag >>> 3;
            int wire = tag & 0x07;
            switch (field) {
                case 1:
                    res.protocolVersion = (int) r.readVarint();
                    break;
                case 2:
                    res.status = (int) r.readVarint();
                    break;
                case 3:
                    res.requestCase = (int) r.readVarint();
                    break;
                case 11: {
                    byte[] sub = r.readBytes();
                    res.hasRequestAck = true;
                    WireReader sr = new WireReader(sub);
                    while (sr.hasRemaining()) {
                        int st = (int) sr.readVarint();
                        if ((st >>> 3) == 1 && (st & 7) == WIRE_LENGTH) {
                            res.serverName = sr.readString();
                        } else {
                            sr.skipField(st & 7);
                        }
                    }
                    break;
                }
                case 20:
                    r.readBytes();
                    res.hasOption = true;
                    break;
                case 31:
                    r.readBytes();
                    res.hasConfigAck = true;
                    break;
                case 41:
                    r.readBytes();
                    res.hasSecretAck = true;
                    break;
                default:
                    r.skipField(wire);
                    break;
            }
        }
        return res;
    }

    public static ParsedRemote parseRemote(byte[] data) {
        ParsedRemote res = new ParsedRemote();
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            int field = tag >>> 3;
            int wire = tag & 0x07;
            if (wire == WIRE_LENGTH) {
                byte[] sub = r.readBytes();
                switch (field) {
                    case 1:
                        parseRemoteConfigure(sub, res);
                        break;
                    case 2:
                        parseRemoteSetActive(sub, res);
                        break;
                    case 3:
                        parseRemoteError(sub, res);
                        break;
                    case 8:
                        parseRemotePingRequest(sub, res);
                        break;
                    case 20:
                        parseRemoteImeKeyInject(sub, res);
                        break;
                    case 21:
                        parseRemoteImeBatchEdit(sub, res);
                        break;
                    case 22:
                        parseRemoteImeShowRequest(sub, res);
                        break;
                    case 40:
                        parseRemoteStart(sub, res);
                        break;
                    case 50:
                        parseRemoteVolume(sub, res);
                        break;
                    default:
                        break;
                }
            } else {
                r.skipField(wire);
            }
        }
        return res;
    }

    private static void parseRemoteConfigure(byte[] data, ParsedRemote out) {
        out.hasConfigure = true;
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            int field = tag >>> 3;
            int wire = tag & 7;
            if (field == 1 && wire == WIRE_VARINT) {
                out.configureCode1 = (int) r.readVarint();
            } else if (field == 2 && wire == WIRE_LENGTH) {
                WireReader ir = new WireReader(r.readBytes());
                while (ir.hasRemaining()) {
                    int it = (int) ir.readVarint();
                    if ((it >>> 3) == 1 && (it & 7) == WIRE_LENGTH) {
                        out.remoteModel = ir.readString();
                    } else {
                        ir.skipField(it & 7);
                    }
                }
            } else {
                r.skipField(wire);
            }
        }
    }

    private static void parseRemoteSetActive(byte[] data, ParsedRemote out) {
        out.hasSetActive = true;
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            if ((tag >>> 3) == 1 && (tag & 7) == WIRE_VARINT) {
                out.setActiveValue = (int) r.readVarint();
            } else {
                r.skipField(tag & 7);
            }
        }
    }

    private static void parseRemoteError(byte[] data, ParsedRemote out) {
        out.hasError = true;
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            if ((tag >>> 3) == 1 && (tag & 7) == WIRE_VARINT) {
                out.errorValue = r.readVarint() != 0;
            } else {
                r.skipField(tag & 7);
            }
        }
    }

    private static void parseRemotePingRequest(byte[] data, ParsedRemote out) {
        out.hasPingRequest = true;
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            int field = tag >>> 3;
            int wire = tag & 7;
            if (field == 1 && wire == WIRE_VARINT) {
                out.pingVal1 = (int) r.readVarint();
            } else if (field == 2 && wire == WIRE_VARINT) {
                out.pingVal2 = (int) r.readVarint();
            } else {
                r.skipField(wire);
            }
        }
    }

    private static void parseRemoteImeKeyInject(byte[] data, ParsedRemote out) {
        out.hasImeKeyInject = true;
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            int field = tag >>> 3;
            int wire = tag & 7;
            if (field == 1 && wire == WIRE_LENGTH) {
                WireReader ar = new WireReader(r.readBytes());
                while (ar.hasRemaining()) {
                    int at = (int) ar.readVarint();
                    int af = at >>> 3;
                    int aw = at & 7;
                    if (af == 1 && aw == WIRE_VARINT) {
                        out.imeCounter = (int) ar.readVarint();
                    } else if (af == 12 && aw == WIRE_LENGTH) {
                        out.currentAppPackage = ar.readString();
                    } else {
                        ar.skipField(aw);
                    }
                }
            } else if (field == 2 && wire == WIRE_LENGTH) {
                parseTextFieldStatus(r.readBytes(), out);
            } else {
                r.skipField(wire);
            }
        }
    }

    private static void parseRemoteImeBatchEdit(byte[] data, ParsedRemote out) {
        out.hasImeBatchEdit = true;
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            int field = tag >>> 3;
            int wire = tag & 7;
            if (field == 1 && wire == WIRE_VARINT) {
                out.imeCounter = (int) r.readVarint();
            } else if (field == 2 && wire == WIRE_VARINT) {
                out.batchFieldCounter = (int) r.readVarint();
            } else {
                r.skipField(wire);
            }
        }
    }

    private static void parseRemoteImeShowRequest(byte[] data, ParsedRemote out) {
        out.hasImeShow = true;
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            if ((tag >>> 3) == 2 && (tag & 7) == WIRE_LENGTH) {
                parseTextFieldStatus(r.readBytes(), out);
            } else {
                r.skipField(tag & 7);
            }
        }
    }

    private static void parseTextFieldStatus(byte[] data, ParsedRemote out) {
        out.hasTextFieldStatus = true;
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            int field = tag >>> 3;
            int wire = tag & 7;
            switch (field) {
                case 1:
                    if (wire == WIRE_VARINT) out.fieldCounter = (int) r.readVarint();
                    else r.skipField(wire);
                    break;
                case 2:
                    if (wire == WIRE_LENGTH) out.fieldValue = r.readString();
                    else r.skipField(wire);
                    break;
                case 3:
                    if (wire == WIRE_VARINT) out.fieldStart = (int) r.readVarint();
                    else r.skipField(wire);
                    break;
                case 4:
                    if (wire == WIRE_VARINT) out.fieldEnd = (int) r.readVarint();
                    else r.skipField(wire);
                    break;
                case 6:
                    if (wire == WIRE_LENGTH) out.fieldLabel = r.readString();
                    else r.skipField(wire);
                    break;
                default:
                    r.skipField(wire);
                    break;
            }
        }
    }

    private static void parseRemoteStart(byte[] data, ParsedRemote out) {
        out.hasStart = true;
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            if ((tag >>> 3) == 1 && (tag & 7) == WIRE_VARINT) {
                out.started = r.readVarint() != 0;
            } else {
                r.skipField(tag & 7);
            }
        }
    }

    private static void parseRemoteVolume(byte[] data, ParsedRemote out) {
        out.hasVolume = true;
        WireReader r = new WireReader(data);
        while (r.hasRemaining()) {
            int tag = (int) r.readVarint();
            int field = tag >>> 3;
            int wire = tag & 7;
            if (wire == WIRE_VARINT) {
                int v = (int) r.readVarint();
                if (field == 6) out.volumeMax = v;
                else if (field == 7) out.volumeLevel = v;
                else if (field == 8) out.volumeMuted = v != 0;
            } else {
                r.skipField(wire);
            }
        }
    }

    public static int asciiCharToKeyCode(char c) {
        char lower = Character.toLowerCase(c);
        if (lower >= 'a' && lower <= 'z') {
            return KEYCODE_A + (lower - 'a');
        }
        if (c >= '0' && c <= '9') {
            return KEYCODE_0 + (c - '0');
        }
        if (c >= '\u0660' && c <= '\u0669') {
            return KEYCODE_0 + (c - '\u0660');
        }
        switch (c) {
            case ' ': return KEYCODE_SPACE;
            case '\n':
            case '\r': return KEYCODE_ENTER;
            case '\t': return KEYCODE_TAB;
            case '\b': return KEYCODE_DEL;
            case '.': return KEYCODE_PERIOD;
            case ',': return KEYCODE_COMMA;
            case '-': return KEYCODE_MINUS;
            case '=': return KEYCODE_EQUALS;
            case '+': return KEYCODE_PLUS;
            case '/': return KEYCODE_SLASH;
            case '@': return KEYCODE_AT;
            default: return 0;
        }
    }

    private static final class WireReader {
        private final byte[] buf;
        private int pos;

        WireReader(byte[] buf) {
            this.buf = buf != null ? buf : new byte[0];
        }

        boolean hasRemaining() {
            return pos < buf.length;
        }

        long readVarint() {
            long result = 0;
            int shift = 0;
            while (pos < buf.length && shift < 64) {
                byte b = buf[pos++];
                result |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    return result;
                }
                shift += 7;
            }
            pos = buf.length;
            return result;
        }

        byte[] readBytes() {
            int len = (int) readVarint();
            if (len <= 0) {
                return new byte[0];
            }
            int avail = buf.length - pos;
            int n = Math.min(len, Math.max(0, avail));
            byte[] out = new byte[n];
            System.arraycopy(buf, pos, out, 0, n);
            pos += n;
            return out;
        }

        String readString() {
            return new String(readBytes(), StandardCharsets.UTF_8);
        }

        void skipField(int wireType) {
            switch (wireType) {
                case WIRE_VARINT:
                    readVarint();
                    break;
                case WIRE_FIXED64:
                    pos = Math.min(buf.length, pos + 8);
                    break;
                case WIRE_LENGTH:
                    readBytes();
                    break;
                case WIRE_FIXED32:
                    pos = Math.min(buf.length, pos + 4);
                    break;
                default:
                    pos = buf.length;
                    break;
            }
        }
    }
}
