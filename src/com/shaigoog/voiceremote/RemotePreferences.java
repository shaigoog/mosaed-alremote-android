package com.shaigoog.voiceremote;

final class RemotePreferences {
    static final String FILE = "voice_remote";
    static final String AC_PROFILE = "direct_ac_profile";
    static final String TV_PROFILE = "direct_tv_profile";
    static final String YOUTUBE_APP_URL = "youtube_dial_app_url";

    // TV keyboard / keypad transport preferences (v1.7.0)
    static final String TV_TRANSPORT = "tv_transport_mode"; // "auto", "wifi", "bt", "ir"
    static final String ATV_HOST = "atv_paired_host";
    static final String ATV_PORT = "atv_paired_port";
    static final String ATV_NAME = "atv_paired_name";
    static final String ATV_CERT_B64 = "atv_client_cert_b64";
    static final String ATV_KEY_B64 = "atv_client_key_b64";
    static final String ATV_SERVER_FP = "atv_server_cert_fp";
    static final String BT_DEVICE_ADDR = "bt_hid_device_addr";
    static final String BT_DEVICE_NAME = "bt_hid_device_name";
    static final String BT_ARABIC_LAYOUT = "bt_hid_arabic_layout";

    private RemotePreferences() {
    }
}
