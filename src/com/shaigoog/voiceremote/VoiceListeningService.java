package com.shaigoog.voiceremote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import java.util.ArrayList;
import java.util.Locale;

public final class VoiceListeningService extends Service {
    public static final String ACTION_STOP = "com.shaigoog.voiceremote.tv.ACTION_STOP";
    private static final String CHANNEL_ID = "voice_remote_listening";
    private static final int NOTIF_ID = 2401;
    private static final long ACTIVE_WINDOW_MS = 10000L;
    private static final long WAKE_RETRIGGER_DEBOUNCE_MS = 1800L;

    public interface StateListener {
        void onVoiceServiceState(boolean running, String status, String heard);
    }

    private static volatile boolean running;
    private static volatile String lastStatus = "الاستماع الخلفي متوقف";
    private static volatile String lastHeard = "";
    private static StateListener listener;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private RemoteCommandExecutor executor;
    private PowerManager.WakeLock wakeLock;
    private TextToSpeech tts;
    private boolean ttsReady;
    private boolean destroyed;
    private boolean restartScheduled;
    private long activeUntilMs;
    private long lastWakeTriggerMs;

    public static boolean isRunning() {
        return running;
    }

    public static String getLastStatus() {
        return lastStatus;
    }

    public static String getLastHeard() {
        return lastHeard;
    }

    public static void setListener(StateListener l) {
        listener = l;
    }

    public static void start(Context context) {
        Intent intent = new Intent(context, VoiceListeningService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent);
        } else {
            context.startService(intent);
        }
    }

    public static void stop(Context context) {
        Intent intent = new Intent(context, VoiceListeningService.class);
        intent.setAction(ACTION_STOP);
        context.stopService(intent);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        destroyed = false;
        executor = new RemoteCommandExecutor(this);
        ensureNotificationChannel();
        acquireWakeLock();
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
                try {
                    tts.setLanguage(new Locale("ar"));
                } catch (Exception ignored) {
                }
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        Notification notif = buildNotification("يستمع لكلمة: يا ريموت...");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIF_ID, notif);
        }

        running = true;
        updateUi("يستمع في الخلفية: قل \"يا ريموت\"", lastHeard);
        startRecognizerSoon(150);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        running = false;
        mainHandler.removeCallbacksAndMessages(null);
        destroyRecognizer();
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (Exception ignored) {
            }
            tts = null;
        }
        releaseWakeLock();
        updateUi("تم إيقاف الاستماع المستمر", lastHeard);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startRecognizerSoon(long delayMs) {
        if (destroyed || !running || restartScheduled) {
            return;
        }
        restartScheduled = true;
        mainHandler.postDelayed(() -> {
            restartScheduled = false;
            if (!destroyed && running) {
                startListeningOnce();
            }
        }, delayMs);
    }

    private void startListeningOnce() {
        if (destroyed) {
            return;
        }
        destroyRecognizer();
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateUi("خدمة التعرف على الكلام غير متوفرة", "");
            return;
        }
        recognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}

            @Override
            public void onError(int error) {
                startRecognizerSoon(error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ? 800 : 350);
            }

            @Override
            public void onResults(Bundle results) {
                handleSpeechBundle(results, false);
                startRecognizerSoon(250);
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                handleSpeechBundle(partialResults, true);
            }

            @Override public void onEvent(int eventType, Bundle params) {}
        });

        Intent srIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        srIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        srIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SD");
        srIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        srIntent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        try {
            recognizer.startListening(srIntent);
        } catch (Exception ex) {
            startRecognizerSoon(700);
        }
    }

    private void handleSpeechBundle(Bundle bundle, boolean partial) {
        if (bundle == null) {
            return;
        }
        ArrayList<String> matches = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (matches == null || matches.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (String text : matches) {
            if (text == null || text.trim().isEmpty()) {
                continue;
            }
            boolean hasWake = CommandParser.hasWakeWord(text);
            if (partial) {
                if (hasWake && now > activeUntilMs && (now - lastWakeTriggerMs) > WAKE_RETRIGGER_DEBOUNCE_MS) {
                    lastWakeTriggerMs = now;
                    activeUntilMs = now + ACTIVE_WINDOW_MS;
                    speakPrompt();
                    updateUi("نعم، قل الأمر...", text);
                    updateNotification("تم سماع النداء — قل الأمر الآن...");
                }
                continue;
            }

            boolean windowActive = now <= activeUntilMs;
            if (!hasWake && !windowActive) {
                continue;
            }

            lastHeard = text;
            RemoteCommand cmd = CommandParser.parse(text);
            if (cmd != null) {
                activeUntilMs = 0L;
                executor.execute(cmd, new RemoteCommandExecutor.Callback() {
                    @Override
                    public void onSuccess(String message) {
                        updateUi(message, text);
                        updateNotification("يستمع لكلمة: يا ريموت...");
                    }

                    @Override
                    public void onError(String message) {
                        updateUi(message, text);
                        updateNotification("يستمع لكلمة: يا ريموت...");
                    }
                });
                return;
            } else if (hasWake) {
                activeUntilMs = now + ACTIVE_WINDOW_MS;
                speakPrompt();
                updateUi("نعم، قل الأمر...", text);
                return;
            }
        }
    }

    private void speakPrompt() {
        if (tts != null && ttsReady) {
            try {
                tts.speak("نعم، قل الأمر", TextToSpeech.QUEUE_FLUSH, null, "wake_prompt");
            } catch (Exception ignored) {
            }
        }
    }

    private void destroyRecognizer() {
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (Exception ignored) {
            }
            try {
                recognizer.destroy();
            } catch (Exception ignored) {
            }
            recognizer = null;
        }
    }

    private void ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "الاستماع الصوتي للتلفزيون والمكيف",
                    NotificationManager.IMPORTANCE_LOW
                );
                nm.createNotificationChannel(ch);
            }
        }
    }

    private Notification buildNotification(String text) {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent contentPi = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
        );
        Intent stopIntent = new Intent(this, VoiceListeningService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(
            this, 1, stopIntent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
        );

        Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? new Notification.Builder(this, CHANNEL_ID)
            : new Notification.Builder(this);
        return nb.setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("مساعد الريموت")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(contentPi)
            .addAction(new Notification.Action.Builder(0, "إيقاف", stopPi).build())
            .build();
    }

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && running) {
            nm.notify(NOTIF_ID, buildNotification(text));
        }
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MosaedAlRemote:VoiceListening");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire(60 * 60 * 1000L);
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Exception ignored) {
            }
        }
        wakeLock = null;
    }

    private void updateUi(String status, String heard) {
        lastStatus = status;
        if (heard != null) {
            lastHeard = heard;
        }
        StateListener l = listener;
        if (l != null) {
            mainHandler.post(() -> l.onVoiceServiceState(running, lastStatus, lastHeard));
        }
    }
}
