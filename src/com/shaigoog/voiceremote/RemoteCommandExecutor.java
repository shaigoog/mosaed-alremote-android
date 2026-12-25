package com.shaigoog.voiceremote;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

public final class RemoteCommandExecutor {
    public interface Callback {
        void onSuccess(String message);
        void onError(String message);
    }

    private final SharedPreferences prefs;
    private final IrTransmitter transmitter;
    private final AcRemote acRemote;
    private final TvYouTubeLauncher youTubeLauncher;
    private final TvConnectionHub tvHub;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public RemoteCommandExecutor(Context context) {
        Context app = context.getApplicationContext();
        this.prefs = app.getSharedPreferences(RemotePreferences.FILE, Context.MODE_PRIVATE);
        this.transmitter = new IrTransmitter(app);
        this.acRemote = new AcRemote(prefs, transmitter);
        this.tvHub = TvConnectionHub.getInstance(app);
        this.youTubeLauncher = tvHub.getDialYouTube();
    }

    public IrTransmitter getTransmitter() {
        return transmitter;
    }

    public AcRemote getAcRemote() {
        return acRemote;
    }

    public TvConnectionHub getTvHub() {
        return tvHub;
    }

    public void execute(RemoteCommand cmd, Callback callback) {
        if (cmd == null) {
            postError(callback, "لم أفهم الأمر");
            return;
        }
        try {
            if (RemoteCommand.AC.equals(cmd.device)) {
                if (!transmitter.isAvailable()) {
                    postError(callback, "منفذ الأشعة تحت الحمراء (IR) غير متاح للمكيف");
                    return;
                }
                int acProfile = prefs.getInt(RemotePreferences.AC_PROFILE, -1);
                String msg = acRemote.execute(acProfile, cmd);
                postSuccess(callback, msg);
                return;
            }

            if (RemoteCommand.TV.equals(cmd.device)) {
                int tvProfile = prefs.getInt(RemotePreferences.TV_PROFILE, -1);
                if ("youtube".equals(cmd.action)) {
                    // Prefer Wi-Fi ATV deep link -> IR Geepas -> DIAL YouTube
                    if (tvHub.getAtvClient().isConnected() && !TvConnectionHub.MODE_IR.equals(tvHub.getTransportMode())) {
                        String msg = tvHub.executeRemoteAction(cmd, tvProfile, transmitter);
                        postSuccess(callback, msg);
                        return;
                    }
                    if (transmitter.isAvailable() && tvProfile == 0) {
                        String msg = TvProfiles.execute(tvProfile, cmd, transmitter);
                        postSuccess(callback, msg);
                        return;
                    }
                    youTubeLauncher.launch(new TvYouTubeLauncher.Callback() {
                        @Override
                        public void onSuccess(String message) {
                            postSuccess(callback, message);
                        }

                        @Override
                        public void onError(String message) {
                            postError(callback, message);
                        }
                    });
                    return;
                }

                String msg = tvHub.executeRemoteAction(cmd, tvProfile, transmitter);
                postSuccess(callback, msg);
                return;
            }

            postError(callback, "جهاز غير معروف");
        } catch (Exception ex) {
            postError(callback, ex.getMessage() != null ? ex.getMessage() : "تعذر تنفيذ الأمر");
        }
    }

    private void postSuccess(Callback cb, String msg) {
        if (cb != null) {
            mainHandler.post(() -> cb.onSuccess(msg));
        }
    }

    private void postError(Callback cb, String msg) {
        if (cb != null) {
            mainHandler.post(() -> cb.onError(msg));
        }
    }
}
