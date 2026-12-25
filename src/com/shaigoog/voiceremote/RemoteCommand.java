package com.shaigoog.voiceremote;

public final class RemoteCommand {
    public static final String AC = "ac";
    public static final String TV = "tv";

    public final String device;
    public final String action;
    public final int value;
    public final String text;

    public RemoteCommand(String device, String action) {
        this(device, action, -1, null);
    }

    public RemoteCommand(String device, String action, int value) {
        this(device, action, value, null);
    }

    public RemoteCommand(String device, String action, String text) {
        this(device, action, -1, text);
    }

    public RemoteCommand(String device, String action, int value, String text) {
        this.device = device;
        this.action = action;
        this.value = value;
        this.text = text;
    }
}
