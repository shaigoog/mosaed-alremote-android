package com.shaigoog.voiceremote;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQUEST_SPEECH = 42;
    private static final int REQUEST_MICROPHONE = 43;
    private static final int REQUEST_BLUETOOTH = 44;

    private static final int BG_PAGE = Color.rgb(246, 248, 252);
    private static final int COLOR_PRIMARY = Color.rgb(23, 105, 224);
    private static final int COLOR_NAVY = Color.rgb(17, 24, 39);
    private static final int COLOR_MUTED = Color.rgb(91, 102, 120);
    private static final int COLOR_GREEN = Color.rgb(20, 132, 86);
    private static final int COLOR_WARN = Color.rgb(180, 83, 9);
    private static final int COLOR_ERROR = Color.rgb(190, 55, 45);
    private static final int COLOR_BORDER = Color.rgb(221, 228, 240);
    private static final int COLOR_SOFT_BLUE = Color.rgb(237, 243, 252);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private IrTransmitter transmitter;
    private AcRemote acRemote;
    private RemoteCommandExecutor commandExecutor;
    private TvConnectionHub tvHub;
    private Vibrator vibrator;

    // Transport UI
    private Button btnModeAuto;
    private Button btnModeWifi;
    private Button btnModeBt;
    private Button btnModeIr;
    private TextView connectionStatusText;
    private TextView imeFieldStatusText;

    // Phone Keyboard UI
    private EditText keyboardInput;
    private CheckBox liveTypingCheck;
    private CheckBox btArabicCheck;
    private boolean liveSyncSuspended;
    private String lastSyncedBtText = "";
    private Runnable pendingWifiLiveTask;

    // Touchpad UI
    private TextView touchpadHintText;

    // Voice & Status UI
    private Button continuousButton;
    private TextView listeningStatus;
    private TextView heardText;
    private TextView setupStatus;

    private boolean pinDialogShowing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(RemotePreferences.FILE, MODE_PRIVATE);
        commandExecutor = new RemoteCommandExecutor(this);
        transmitter = commandExecutor.getTransmitter();
        acRemote = commandExecutor.getAcRemote();
        tvHub = commandExecutor.getTvHub();
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);

        buildUi();
        bindHubListeners();
        updateAllStatuses();

        // Auto-reconnect saved connections smoothly
        if (tvHub.getAtvClient().hasPairedTv() && !tvHub.getAtvClient().isConnected()) {
            tvHub.getAtvClient().connectSavedTv();
        }
        if (BtHidController.isSupportedOnDevice() && tvHub.getBtHid().hasConnectPermission()
                && tvHub.getBtHid().isBluetoothEnabled()) {
            tvHub.getBtHid().start();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        VoiceListeningService.setListener((running, status, heard) -> mainHandler.post(() -> {
            updateListeningUi();
            if (heard != null && !heard.isEmpty()) {
                heardText.setText("المسموع: " + heard);
            }
            if (status != null && !status.isEmpty()) {
                listeningStatus.setText(status);
            }
        }));
        updateAllStatuses();
        updateListeningUi();
    }

    @Override
    protected void onPause() {
        VoiceListeningService.setListener(null);
        super.onPause();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG_PAGE);
        scroll.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(18), dp(16), dp(28));
        scroll.addView(root, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Header
        TextView title = new TextView(this);
        title.setText("مساعد الريموت TV");
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(COLOR_NAVY);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("كيبورد الهاتف والريموت الكامل للتلفزيون (واي فاي / بلوتوث / IR) + المكيف الصوتي");
        subtitle.setTextSize(13);
        subtitle.setTextColor(COLOR_MUTED);
        LinearLayout.LayoutParams subLp = lpMatchWrap();
        subLp.bottomMargin = dp(14);
        root.addView(subtitle, subLp);

        // Card 1: TV Connection Hub (Wi-Fi / Bluetooth / IR)
        root.addView(buildConnectionCard(), cardMarginLp());

        // Card 2: Phone Keyboard for TV
        root.addView(buildKeyboardCard(), cardMarginLp());

        // Card 3: Full TV Remote Keypad (D-pad + Numbers + Media + Channels)
        root.addView(buildRemoteKeypadCard(), cardMarginLp());

        // Card 4: Touchpad / Mouse Card
        root.addView(buildTouchpadCard(), cardMarginLp());

        // Card 5: Voice Assistant & Quick AC Controls
        root.addView(buildVoiceAndAcCard(), cardMarginLp());

        // Card 6: Setup & IR Calibration Status
        root.addView(buildSetupCard(), cardMarginLp());

        setContentView(scroll);
    }

    private LinearLayout buildConnectionCard() {
        LinearLayout card = makeCard();
        card.addView(makeSectionTitle("📡 توصيل الهاتف بالتلفزيون"));

        TextView modeHint = new TextView(this);
        modeHint.setText("اختر طريقة التحكم بالتلفزيون (دون الحاجة لتثبيت أي برنامج على التلفزيون):");
        modeHint.setTextSize(12);
        modeHint.setTextColor(COLOR_MUTED);
        LinearLayout.LayoutParams mhLp = lpMatchWrap();
        mhLp.bottomMargin = dp(8);
        card.addView(modeHint, mhLp);

        // Mode segmented pills
        LinearLayout modeRow = makeRow(dp(6));
        btnModeAuto = makePillButton("تلقائي", v -> selectTransportMode(TvConnectionHub.MODE_AUTO));
        btnModeWifi = makePillButton("واي فاي TV", v -> selectTransportMode(TvConnectionHub.MODE_WIFI));
        btnModeBt = makePillButton("بلوتوث", v -> selectTransportMode(TvConnectionHub.MODE_BT));
        btnModeIr = makePillButton("IR فقط", v -> selectTransportMode(TvConnectionHub.MODE_IR));
        modeRow.addView(btnModeAuto, weightLp(1));
        modeRow.addView(btnModeWifi, weightLp(1));
        modeRow.addView(btnModeBt, weightLp(1));
        modeRow.addView(btnModeIr, weightLp(1));
        card.addView(modeRow);

        connectionStatusText = new TextView(this);
        connectionStatusText.setTextSize(13);
        connectionStatusText.setPadding(dp(12), dp(10), dp(12), dp(10));
        connectionStatusText.setBackground(roundRect(COLOR_SOFT_BLUE, 14, COLOR_BORDER, 1));
        LinearLayout.LayoutParams csLp = lpMatchWrap();
        csLp.topMargin = dp(10);
        csLp.bottomMargin = dp(10);
        card.addView(connectionStatusText, csLp);

        LinearLayout actionRow = makeRow(dp(8));
        Button wifiPairBtn = makePrimaryButton("ربط واي فاي (Android TV)", v -> openWifiDiscoveryDialog());
        Button btPairBtn = makeOutlineButton("ربط بلوتوث (كيبورد/ماوس)", v -> ensureBtAndShowDialog());
        actionRow.addView(wifiPairBtn, weightLp(1));
        actionRow.addView(btPairBtn, weightLp(1));
        card.addView(actionRow);

        return card;
    }

    private LinearLayout buildKeyboardCard() {
        LinearLayout card = makeCard();
        card.addView(makeSectionTitle("⌨️ كيبورد الهاتف للكتابة على التلفزيون"));

        imeFieldStatusText = new TextView(this);
        imeFieldStatusText.setText("اكتب بأي لغة بكيبورد الهاتف (عربي / إنجليزي) للبحث في يوتيوب أو ملء مربعات النص");
        imeFieldStatusText.setTextSize(12);
        imeFieldStatusText.setTextColor(COLOR_MUTED);
        LinearLayout.LayoutParams imLp = lpMatchWrap();
        imLp.bottomMargin = dp(8);
        card.addView(imeFieldStatusText, imLp);

        keyboardInput = new EditText(this);
        keyboardInput.setHint("اكتب هنا النص أو كلمة البحث في يوتيوب...");
        keyboardInput.setTextColor(COLOR_NAVY);
        keyboardInput.setHintTextColor(Color.rgb(138, 148, 166));
        keyboardInput.setTextSize(15);
        keyboardInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        keyboardInput.setBackground(roundRect(Color.rgb(250, 252, 255), 14, COLOR_BORDER, 1));
        keyboardInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        keyboardInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        keyboardInput.setMaxLines(3);
        LinearLayout.LayoutParams kiLp = lpMatchWrap();
        kiLp.bottomMargin = dp(8);
        card.addView(keyboardInput, kiLp);

        keyboardInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                handleKeyboardSend(true);
                return true;
            }
            return false;
        });

        liveTypingCheck = new CheckBox(this);
        liveTypingCheck.setText("إرسال فوري أثناء الكتابة (Live Typing)");
        liveTypingCheck.setTextColor(COLOR_NAVY);
        liveTypingCheck.setTextSize(13);
        liveTypingCheck.setChecked(false);
        card.addView(liveTypingCheck);

        keyboardInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (liveSyncSuspended || !liveTypingCheck.isChecked()) {
                    lastSyncedBtText = s != null ? s.toString() : "";
                    return;
                }
                final String current = s != null ? s.toString() : "";
                handleLiveTextChanged(current);
            }
        });

        LinearLayout sendRow = makeRow(dp(8));
        Button sendTextBtn = makePrimaryButton("إرسال النص للتلفزيون", v -> handleKeyboardSend(false));
        Button youtubeSearchBtn = makeDarkButton("بحث في يوتيوب 🔎", v -> handleYouTubeSearch());
        sendRow.addView(sendTextBtn, weightLp(1));
        sendRow.addView(youtubeSearchBtn, weightLp(1));
        LinearLayout.LayoutParams srLp = lpMatchWrap();
        srLp.topMargin = dp(6);
        card.addView(sendRow, srLp);

        // Quick keyboard helper bar
        LinearLayout helperRow = makeRow(dp(6));
        Button spaceBtn = makeKeyButton("مسافة", v -> runHubAction(() -> tvHub.sendSpace()));
        Button bkspBtn = makeKeyButton("مسح ⌫", v -> {
            Editable ed = keyboardInput.getText();
            if (ed != null && ed.length() > 0 && keyboardInput.hasFocus()) {
                ed.delete(ed.length() - 1, ed.length());
            }
            runHubAction(() -> tvHub.sendBackspace());
        });
        Button langBtn = makeKeyButton("تبديل لغة", v -> runHubAction(() -> tvHub.sendLanguageSwitch()));
        Button clearBtn = makeKeyButton("تفريغ", v -> {
            liveSyncSuspended = true;
            keyboardInput.setText("");
            lastSyncedBtText = "";
            liveSyncSuspended = false;
            if (liveTypingCheck.isChecked() && tvHub.getAtvClient().isConnected()) {
                tvHub.getAtvClient().replaceText("");
            }
        });
        Button enterBtn = makeAccentKeyButton("إدخال ↵", v -> runHubAction(() -> tvHub.sendEnter()));
        helperRow.addView(spaceBtn, weightLp(1));
        helperRow.addView(bkspBtn, weightLp(1));
        helperRow.addView(langBtn, weightLp(1));
        helperRow.addView(clearBtn, weightLp(1));
        helperRow.addView(enterBtn, weightLp(1));
        LinearLayout.LayoutParams hrLp = lpMatchWrap();
        hrLp.topMargin = dp(8);
        card.addView(helperRow, hrLp);

        return card;
    }

    private LinearLayout buildRemoteKeypadCard() {
        LinearLayout card = makeCard();
        card.addView(makeSectionTitle("🎮 كيباد الريموت الكامل للتلفزيون"));

        // Power / Mute / Volume / Input row
        LinearLayout topStrip = makeRow(dp(6));
        topStrip.addView(makeDangerKeyButton("⏻ طاقة", v -> sendTvCommand("power")), weightLp(1));
        topStrip.addView(makeKeyButton("🔇 كتم", v -> sendTvCommand("mute")), weightLp(1));
        topStrip.addView(makeKeyButton("🔊 +", v -> sendTvCommand("volume_up")), weightLp(1));
        topStrip.addView(makeKeyButton("🔊 -", v -> sendTvCommand("volume_down")), weightLp(1));
        topStrip.addView(makeKeyButton("📺 مصدر", v -> sendTvCommand("input")), weightLp(1));
        card.addView(topStrip);

        // Symmetric D-pad grid
        LinearLayout dpadBox = new LinearLayout(this);
        dpadBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams dpadLp = lpMatchWrap();
        dpadLp.topMargin = dp(10);

        LinearLayout dRow1 = makeRow(dp(8));
        dRow1.addView(makeKeyButton("رجوع ↩", v -> sendTvCommand("back")), weightLp(1));
        dRow1.addView(makeAccentKeyButton("▲", v -> sendTvCommand("navigate_up")), weightLp(1));
        dRow1.addView(makeKeyButton("الرئيسية 🏠", v -> sendTvCommand("home")), weightLp(1));
        dpadBox.addView(dRow1);

        LinearLayout dRow2 = makeRow(dp(8));
        LinearLayout.LayoutParams dr2Lp = lpMatchWrap();
        dr2Lp.topMargin = dp(8);
        // Note: In RTL visual order, first child appears on right! Label visually or keep logical
        // Placing ▶ at right (first child in RTL) and ◀ at left (last child in RTL) feels intuitive!
        dRow2.addView(makeAccentKeyButton("▶", v -> sendTvCommand("navigate_right")), weightLp(1));
        dRow2.addView(makePrimaryButton("OK", v -> sendTvCommand("ok")), weightLp(1));
        dRow2.addView(makeAccentKeyButton("◀", v -> sendTvCommand("navigate_left")), weightLp(1));
        dpadBox.addView(dRow2, dr2Lp);

        LinearLayout dRow3 = makeRow(dp(8));
        LinearLayout.LayoutParams dr3Lp = lpMatchWrap();
        dr3Lp.topMargin = dp(8);
        dRow3.addView(makeKeyButton("القائمة ☰", v -> sendTvCommand("menu")), weightLp(1));
        dRow3.addView(makeAccentKeyButton("▼", v -> sendTvCommand("navigate_down")), weightLp(1));
        dRow3.addView(makeKeyButton("إعدادات ⚙", v -> sendTvCommand("settings")), weightLp(1));
        dpadBox.addView(dRow3, dr3Lp);

        card.addView(dpadBox, dpadLp);

        // Channels & Media playback strip
        LinearLayout mediaStrip = makeRow(dp(6));
        LinearLayout.LayoutParams msLp = lpMatchWrap();
        msLp.topMargin = dp(10);
        mediaStrip.addView(makeKeyButton("CH +", v -> sendTvCommand("channel_up")), weightLp(1));
        mediaStrip.addView(makeKeyButton("CH -", v -> sendTvCommand("channel_down")), weightLp(1));
        mediaStrip.addView(makeKeyButton("⏪", v -> sendTvCommand("media_rewind")), weightLp(1));
        mediaStrip.addView(makeKeyButton("⏯", v -> sendTvCommand("media_play_pause")), weightLp(1));
        mediaStrip.addView(makeKeyButton("⏩", v -> sendTvCommand("media_fast_forward")), weightLp(1));
        card.addView(mediaStrip, msLp);

        // Numeric Keypad 0-9 (Forced LTR order 1 2 3 left-to-right so dial pad layout matches standard physical remotes!)
        LinearLayout numPad = new LinearLayout(this);
        numPad.setOrientation(LinearLayout.VERTICAL);
        numPad.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout.LayoutParams npLp = lpMatchWrap();
        npLp.topMargin = dp(12);

        String[][] digits = {
            {"1", "2", "3"},
            {"4", "5", "6"},
            {"7", "8", "9"}
        };
        for (int r = 0; r < digits.length; r++) {
            LinearLayout row = makeRow(dp(8));
            if (r > 0) {
                LinearLayout.LayoutParams rl = lpMatchWrap();
                rl.topMargin = dp(6);
                row.setLayoutParams(rl);
            }
            for (final String d : digits[r]) {
                Button btn = makeKeyButton(d, v -> sendTvCommand("digit_" + d));
                row.addView(btn, weightLp(1));
            }
            numPad.addView(row);
        }
        LinearLayout lastNumRow = makeRow(dp(8));
        LinearLayout.LayoutParams lnrLp = lpMatchWrap();
        lnrLp.topMargin = dp(6);
        lastNumRow.addView(makeAccentKeyButton("▶ يوتيوب", v -> sendTvCommand("youtube")), weightLp(1));
        lastNumRow.addView(makeKeyButton("0", v -> sendTvCommand("digit_0")), weightLp(1));
        lastNumRow.addView(makeKeyButton("⌫ مسح", v -> sendTvCommand("backspace")), weightLp(1));
        numPad.addView(lastNumRow, lnrLp);

        card.addView(numPad, npLp);
        return card;
    }

    private LinearLayout buildTouchpadCard() {
        LinearLayout card = makeCard();
        card.addView(makeSectionTitle("🖱️ لوحة اللمس والماوس للتلفزيون"));

        touchpadHintText = new TextView(this);
        touchpadHintText.setText("اسحب لتحريك الماوس أو التنقل، واضغط للنقر");
        touchpadHintText.setTextSize(12);
        touchpadHintText.setTextColor(COLOR_MUTED);
        LinearLayout.LayoutParams thLp = lpMatchWrap();
        thLp.bottomMargin = dp(8);
        card.addView(touchpadHintText, thLp);

        FrameLayout pad = new FrameLayout(this);
        pad.setBackground(roundRect(COLOR_SOFT_BLUE, 18, COLOR_BORDER, 1));
        TextView padLabel = new TextView(this);
        padLabel.setText("اسحب هنا باللمس — واضغط للنقر (OK)");
        padLabel.setTextColor(COLOR_PRIMARY);
        padLabel.setTextSize(13);
        padLabel.setTypeface(Typeface.DEFAULT_BOLD);
        padLabel.setGravity(Gravity.CENTER);
        pad.addView(padLabel, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final float[] touchState = new float[5]; // downX, downY, lastMoveX, lastMoveY, accDist
        final long[] downTime = new long[1];
        final boolean[] movedStep = new boolean[1];

        pad.setOnTouchListener((v, event) -> {
            boolean useBtMouse = shouldUseBtMouse();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                    touchState[0] = event.getX();
                    touchState[1] = event.getY();
                    touchState[2] = event.getX();
                    touchState[3] = event.getY();
                    touchState[4] = 0f;
                    downTime[0] = System.currentTimeMillis();
                    movedStep[0] = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = event.getX() - touchState[2];
                    float dy = event.getY() - touchState[3];
                    touchState[2] = event.getX();
                    touchState[3] = event.getY();
                    touchState[4] += Math.abs(dx) + Math.abs(dy);

                    if (useBtMouse) {
                        int stepX = Math.round(dx * 1.4f);
                        int stepY = Math.round(dy * 1.4f);
                        if (stepX != 0 || stepY != 0) {
                            tvHub.getBtHid().sendMouseMove(stepX, stepY);
                            movedStep[0] = true;
                        }
                    } else if (!movedStep[0]) {
                        float totalX = event.getX() - touchState[0];
                        float totalY = event.getY() - touchState[1];
                        float threshold = dp(34);
                        if (Math.abs(totalX) > threshold || Math.abs(totalY) > threshold) {
                            movedStep[0] = true;
                            if (Math.abs(totalX) >= Math.abs(totalY)) {
                                sendTvCommand(totalX > 0 ? "navigate_right" : "navigate_left");
                            } else {
                                sendTvCommand(totalY > 0 ? "navigate_down" : "navigate_up");
                            }
                            touchState[0] = event.getX();
                            touchState[1] = event.getY();
                        }
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                    long elapsed = System.currentTimeMillis() - downTime[0];
                    if (event.getActionMasked() == MotionEvent.ACTION_UP && touchState[4] < dp(12) && elapsed < 320) {
                        hapticTick();
                        if (useBtMouse) {
                            tvHub.getBtHid().sendMouseClick(1);
                        } else {
                            sendTvCommand("ok");
                        }
                    }
                    return true;
                default:
                    return false;
            }
        });

        LinearLayout.LayoutParams padLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(142));
        padLp.bottomMargin = dp(8);
        card.addView(pad, padLp);

        LinearLayout mouseRow = makeRow(dp(6));
        mouseRow.addView(makeKeyButton("كليك أيسر", v -> {
            if (shouldUseBtMouse()) {
                hapticTick();
                tvHub.getBtHid().sendMouseClick(1);
            } else {
                sendTvCommand("ok");
            }
        }), weightLp(1));
        mouseRow.addView(makeKeyButton("كليك يمين", v -> {
            if (shouldUseBtMouse()) {
                hapticTick();
                tvHub.getBtHid().sendMouseClick(2);
            } else {
                sendTvCommand("back");
            }
        }), weightLp(1));
        mouseRow.addView(makeKeyButton("تمرير ↑", v -> {
            if (shouldUseBtMouse()) {
                tvHub.getBtHid().sendMouseScroll(2);
            } else {
                sendTvCommand("navigate_up");
            }
        }), weightLp(1));
        mouseRow.addView(makeKeyButton("تمرير ↓", v -> {
            if (shouldUseBtMouse()) {
                tvHub.getBtHid().sendMouseScroll(-2);
            } else {
                sendTvCommand("navigate_down");
            }
        }), weightLp(1));
        mouseRow.addView(makeKeyButton("مؤشر Geepas", v -> sendTvCommand("mouse_toggle")), weightLp(1));
        card.addView(mouseRow);

        return card;
    }

    private LinearLayout buildVoiceAndAcCard() {
        LinearLayout card = makeCard();
        card.addView(makeSectionTitle("🎙️ التحكم الصوتي والمكيف (IR)"));

        // Circular mic button + speak now
        LinearLayout micRow = makeRow(dp(12));
        micRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout micBtn = new FrameLayout(this);
        micBtn.setBackground(roundRect(COLOR_PRIMARY, 32, COLOR_PRIMARY, 0));
        ImageView micIcon = new ImageView(this);
        micIcon.setImageResource(R.drawable.ic_mic);
        micIcon.setPadding(dp(16), dp(16), dp(16), dp(16));
        micBtn.addView(micIcon, new FrameLayout.LayoutParams(dp(64), dp(64)));
        micBtn.setOnClickListener(v -> startSingleVoiceCommand());
        micRow.addView(micBtn, new LinearLayout.LayoutParams(dp(64), dp(64)));

        LinearLayout voiceTextCol = new LinearLayout(this);
        voiceTextCol.setOrientation(LinearLayout.VERTICAL);

        Button speakBtn = makePrimaryButton("تحدّث بأمر الآن", v -> startSingleVoiceCommand());
        voiceTextCol.addView(speakBtn, lpMatchWrap());

        continuousButton = makeOutlineButton("تشغيل الاستماع المستمر (يا ريموت)", v -> toggleContinuousListening());
        LinearLayout.LayoutParams cbLp = lpMatchWrap();
        cbLp.topMargin = dp(8);
        voiceTextCol.addView(continuousButton, cbLp);

        micRow.addView(voiceTextCol, weightLp(1));
        card.addView(micRow);

        listeningStatus = new TextView(this);
        listeningStatus.setText("جاهز للاستماع الصوتي");
        listeningStatus.setTextSize(13);
        listeningStatus.setTextColor(COLOR_NAVY);
        LinearLayout.LayoutParams lsLp = lpMatchWrap();
        lsLp.topMargin = dp(10);
        card.addView(listeningStatus, lsLp);

        heardText = new TextView(this);
        heardText.setText("أمثلة: \"يا ريموت شغّل المكيف 24\" • \"يا ريموت ابحث عن قرآن\" • \"يا ريموت ارفع الصوت\"");
        heardText.setTextSize(12);
        heardText.setTextColor(COLOR_MUTED);
        LinearLayout.LayoutParams htLp = lpMatchWrap();
        htLp.topMargin = dp(4);
        card.addView(heardText, htLp);

        // Quick AC control bar
        LinearLayout acRow = makeRow(dp(6));
        LinearLayout.LayoutParams arLp = lpMatchWrap();
        arLp.topMargin = dp(10);
        acRow.addView(makeKeyButton("❄️ حرارة -", v -> sendAcCommand("temp_down", -1)), weightLp(1));
        acRow.addView(makeKeyButton("🔥 حرارة +", v -> sendAcCommand("temp_up", -1)), weightLp(1));
        acRow.addView(makeKeyButton("⏻ تشغيل مكيف", v -> sendAcCommand("power_on", -1)), weightLp(1));
        acRow.addView(makeKeyButton("إطفاء مكيف", v -> sendAcCommand("power_off", -1)), weightLp(1));
        acRow.addView(makeKeyButton("🌀 مروحة", v -> sendAcCommand("fan", -1)), weightLp(1));
        card.addView(acRow, arLp);

        return card;
    }

    private LinearLayout buildSetupCard() {
        LinearLayout card = makeCard();
        card.addView(makeSectionTitle("⚙️ حالة الجهاز وضبط IR والبطارية"));

        setupStatus = new TextView(this);
        setupStatus.setTextSize(13);
        LinearLayout.LayoutParams ssLp = lpMatchWrap();
        ssLp.bottomMargin = dp(10);
        card.addView(setupStatus, ssLp);

        LinearLayout row1 = makeRow(dp(8));
        row1.addView(makeOutlineButton("ضبط كود المكيف (IR)", v -> showAcCalibration(0)), weightLp(1));
        row1.addView(makeOutlineButton("ضبط كود التلفزيون (IR)", v -> showTvCalibration(0)), weightLp(1));
        card.addView(row1);

        Button batteryBtn = makeKeyButton("إعدادات توفير البطارية للاستماع الخلفي", v -> openBatterySettings());
        LinearLayout.LayoutParams batLp = lpMatchWrap();
        batLp.topMargin = dp(8);
        card.addView(batteryBtn, batLp);

        return card;
    }

    // --- Actions & Transport Coordination ---

    private void bindHubListeners() {
        tvHub.getAtvClient().setListener(new AtvRemoteClient.Listener() {
            @Override
            public void onAtvStateChanged(boolean connected, boolean waitingPin, String tvName, String statusMessage) {
                updateAllStatuses();
                if (waitingPin && !pinDialogShowing) {
                    showAtvPinDialog(tvName, statusMessage);
                } else if (statusMessage != null && !statusMessage.isEmpty() && !waitingPin) {
                    // Feedback already reflects live state in connectionStatusText
                }
            }

            @Override
            public void onAtvImeFieldChanged(String fieldLabel, String currentValue) {
                String lbl = (fieldLabel != null && !fieldLabel.isEmpty()) ? " (" + fieldLabel + ")" : "";
                imeFieldStatusText.setText("حقل الكتابة على التلفزيون جاهز" + lbl + " ✓");
                imeFieldStatusText.setTextColor(COLOR_GREEN);
            }
        });

        tvHub.getBtHid().setListener((registered, connected, deviceName, statusMessage) -> updateAllStatuses());
    }

    private void selectTransportMode(String mode) {
        hapticTick();
        tvHub.setTransportMode(mode);
        updateAllStatuses();
        if (TvConnectionHub.MODE_WIFI.equals(mode) && !tvHub.getAtvClient().isConnected()) {
            if (tvHub.getAtvClient().hasPairedTv()) {
                tvHub.getAtvClient().connectSavedTv();
            } else {
                openWifiDiscoveryDialog();
            }
        } else if (TvConnectionHub.MODE_BT.equals(mode) && !tvHub.getBtHid().isConnected()) {
            ensureBtAndShowDialog();
        }
    }

    private void handleKeyboardSend(boolean withEnter) {
        hapticTick();
        String text = keyboardInput.getText() != null ? keyboardInput.getText().toString() : "";
        if (text.isEmpty() && !withEnter) {
            Toast.makeText(this, "اكتب النص أولاً ثم اضغط إرسال", Toast.LENGTH_SHORT).show();
            return;
        }
        runHubAction(() -> tvHub.sendText(text, withEnter));
    }

    private void handleYouTubeSearch() {
        hapticTick();
        String query = keyboardInput.getText() != null ? keyboardInput.getText().toString().trim() : "";
        tvHub.searchOnYouTube(query, new TvYouTubeLauncher.Callback() {
            @Override
            public void onSuccess(String message) {
                listeningStatus.setText(message);
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String message) {
                listeningStatus.setText(message);
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void handleLiveTextChanged(final String current) {
        if (tvHub.getAtvClient().isConnected() && !TvConnectionHub.MODE_BT.equals(tvHub.getTransportMode())) {
            if (pendingWifiLiveTask != null) {
                mainHandler.removeCallbacks(pendingWifiLiveTask);
            }
            pendingWifiLiveTask = () -> {
                if (tvHub.getAtvClient().isConnected()) {
                    tvHub.getAtvClient().replaceText(current);
                }
            };
            mainHandler.postDelayed(pendingWifiLiveTask, 45);
            lastSyncedBtText = current;
            return;
        }

        if (tvHub.getBtHid().isConnected()) {
            String prev = lastSyncedBtText;
            if (current.startsWith(prev)) {
                String added = current.substring(prev.length());
                if (!added.isEmpty()) {
                    tvHub.getBtHid().sendText(added, false, tvHub.isArabicBtLayout());
                }
            } else if (prev.startsWith(current)) {
                int delCount = prev.length() - current.length();
                for (int i = 0; i < delCount; i++) {
                    tvHub.getBtHid().sendKeyboardKey(0, HidKeyMap.KEY_BACKSPACE);
                }
            } else {
                // Arbitrary edit: clear old char count then type new
                for (int i = 0; i < prev.length(); i++) {
                    tvHub.getBtHid().sendKeyboardKey(0, HidKeyMap.KEY_BACKSPACE);
                }
                if (!current.isEmpty()) {
                    tvHub.getBtHid().sendText(current, false, tvHub.isArabicBtLayout());
                }
            }
            lastSyncedBtText = current;
        }
    }

    private void runHubAction(ActionSupplier supplier) {
        try {
            String msg = supplier.run();
            if (msg != null && !msg.isEmpty()) {
                listeningStatus.setText(msg);
            }
        } catch (Exception ex) {
            String err = ex.getMessage() != null ? ex.getMessage() : "تعذر تنفيذ الأمر";
            listeningStatus.setText(err);
            Toast.makeText(this, err, Toast.LENGTH_SHORT).show();
        }
    }

    private interface ActionSupplier {
        String run();
    }

    private void sendTvCommand(String action) {
        hapticTick();
        executeCommand(new RemoteCommand(RemoteCommand.TV, action));
    }

    private void sendAcCommand(String action, int value) {
        hapticTick();
        executeCommand(new RemoteCommand(RemoteCommand.AC, action, value));
    }

    private void executeCommand(RemoteCommand cmd) {
        commandExecutor.execute(cmd, new RemoteCommandExecutor.Callback() {
            @Override
            public void onSuccess(String message) {
                listeningStatus.setText(message);
            }

            @Override
            public void onError(String message) {
                listeningStatus.setText(message);
                Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private boolean shouldUseBtMouse() {
        String pref = tvHub.getTransportMode();
        if (TvConnectionHub.MODE_IR.equals(pref) || TvConnectionHub.MODE_WIFI.equals(pref)) {
            return false;
        }
        return tvHub.getBtHid().isConnected() && !tvHub.getAtvClient().isConnected();
    }

    // --- Wi-Fi Android TV Pairing & Discovery Dialogs ---

    private void openWifiDiscoveryDialog() {
        AlertDialog scanning = new AlertDialog.Builder(this)
            .setTitle("البحث عن التلفزيون عبر الواي فاي")
            .setMessage("جارٍ البحث عن تلفزيون Android TV / Google TV على نفس شبكة الواي فاي...")
            .setNegativeButton("إدخال IP يدوياً", (d, w) -> showManualIpDialog())
            .setNeutralButton("إلغاء", null)
            .show();

        tvHub.getDiscovery().discover(devices -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            if (scanning.isShowing()) {
                scanning.dismiss();
            }
            showWifiDevicesDialog(devices);
        });
    }

    private void showWifiDevicesDialog(List<TvDiscovery.DiscoveredTv> devices) {
        List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();

        if (tvHub.getAtvClient().hasPairedTv()) {
            String pairedName = tvHub.getAtvClient().getPairedTvName();
            labels.add("إعادة الاتصال بالمحفوظ: " + pairedName);
            actions.add(() -> tvHub.getAtvClient().connectSavedTv());
        }

        for (final TvDiscovery.DiscoveredTv tv : devices) {
            labels.add("📶 " + tv.name + "  (" + tv.host + ")");
            actions.add(() -> {
                tvHub.setTransportMode(TvConnectionHub.MODE_WIFI);
                updateAllStatuses();
                tvHub.getAtvClient().startPairing(tv.host, tv.port, tv.name);
            });
        }

        labels.add("✍️ إدخال عنوان IP للتلفزيون يدوياً");
        actions.add(this::showManualIpDialog);

        if (tvHub.getAtvClient().hasPairedTv()) {
            labels.add("🗑️ نسيان الاقتران المحفوظ");
            actions.add(() -> tvHub.getAtvClient().forgetPairing());
        }

        new AlertDialog.Builder(this)
            .setTitle(devices.isEmpty()
                ? "لم يتم العثور تلقائياً على تلفزيون"
                : "اختر التلفزيون للاقتران عبر Wi-Fi")
            .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
            .setNegativeButton("إغلاق", null)
            .show();
    }

    private void showManualIpDialog() {
        final EditText ipInput = new EditText(this);
        ipInput.setHint("مثال: 192.168.1.50");
        ipInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        ipInput.setPadding(dp(18), dp(14), dp(18), dp(14));
        String savedHost = prefs.getString(RemotePreferences.ATV_HOST, "");
        if (!savedHost.isEmpty()) {
            ipInput.setText(savedHost);
        }

        new AlertDialog.Builder(this)
            .setTitle("ربط تلفزيون Android TV بعنوان IP")
            .setMessage("تأكد أن الهاتف والتلفزيون على نفس الواي فاي. يمكنك معرفة عنوان IP من إعدادات الشبكة في التلفزيون.")
            .setView(ipInput)
            .setPositiveButton("اقتران الآن", (d, w) -> {
                String host = ipInput.getText().toString().trim();
                tvHub.setTransportMode(TvConnectionHub.MODE_WIFI);
                updateAllStatuses();
                tvHub.getAtvClient().startPairing(host, AtvRemoteClient.DEFAULT_CONTROL_PORT, host);
            })
            .setNegativeButton("إلغاء", null)
            .show();
    }

    private void showAtvPinDialog(String tvName, String hintMsg) {
        pinDialogShowing = true;
        final EditText pinInput = new EditText(this);
        pinInput.setHint("مثال: A1B2C3");
        pinInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
        pinInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        pinInput.setGravity(Gravity.CENTER);
        pinInput.setTextSize(20);

        String body = (hintMsg != null && !hintMsg.isEmpty() ? hintMsg + "\n\n" : "")
            + "أدخل الرمز المكوّن من 6 أرقام/حروف الظاهر الآن على شاشة التلفزيون (" + tvName + "):";

        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("رمز الاقتران من شاشة التلفزيون")
            .setMessage(body)
            .setView(pinInput)
            .setCancelable(false)
            .setPositiveButton("تأكيد الرمز", null)
            .setNegativeButton("إلغاء", (d, w) -> {
                pinDialogShowing = false;
                tvHub.getAtvClient().disconnect();
            })
            .create();

        dlg.setOnShowListener(dialog -> {
            Button okBtn = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            okBtn.setOnClickListener(v -> {
                String code = pinInput.getText().toString().trim().toUpperCase(Locale.US);
                if (!code.matches("^[0-9A-F]{6}$")) {
                    pinInput.setError("أدخل 6 خانات (أرقام 0-9 وحروف A-F)");
                    return;
                }
                pinDialogShowing = false;
                dlg.dismiss();
                tvHub.getAtvClient().submitPairingPin(code);
            });
        });
        dlg.show();
    }

    // --- Bluetooth HID Setup Dialogs ---

    private void ensureBtAndShowDialog() {
        if (!BtHidController.isSupportedOnDevice()) {
            Toast.makeText(this, "وضع كيبورد البلوتوث يتطلب Android 9 أو أحدث", Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            List<String> needed = new ArrayList<>();
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            }
            if (!needed.isEmpty()) {
                requestPermissions(needed.toArray(new String[0]), REQUEST_BLUETOOTH);
                return;
            }
        }
        if (!tvHub.getBtHid().isBluetoothEnabled()) {
            try {
                startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));
            } catch (Exception ex) {
                Toast.makeText(this, "شغّل البلوتوث من إعدادات الهاتف", Toast.LENGTH_SHORT).show();
            }
            return;
        }

        String regMsg = tvHub.getBtHid().start();
        listeningStatus.setText(regMsg);
        showBluetoothHidDialog();
    }

    private void showBluetoothHidDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(12), dp(20), dp(6));

        TextView guide = new TextView(this);
        guide.setText(
            "1) إذا لم تقترن بالتلفزيون من قبل: اضغط \"إظهار الهاتف\" ثم من التلفزيون افتح الإعدادات ← أجهزة التحكم ← إضافة ملحق ← اختر هاتفك.\n"
            + "2) إذا كان التلفزيون مقترناً بالفعل، اختره مباشرة من القائمة:"
        );
        guide.setTextSize(12);
        guide.setTextColor(COLOR_MUTED);
        content.addView(guide);

        btArabicCheck = new CheckBox(this);
        btArabicCheck.setText("دعم كتابة العربي عبر البلوتوث (يتطلب إضافة اللغة العربية للكيبورد في التلفزيون)");
        btArabicCheck.setTextSize(12);
        btArabicCheck.setTextColor(COLOR_NAVY);
        btArabicCheck.setChecked(tvHub.isArabicBtLayout());
        btArabicCheck.setOnCheckedChangeListener((b, checked) -> tvHub.setArabicBtLayout(checked));
        LinearLayout.LayoutParams acLp = lpMatchWrap();
        acLp.topMargin = dp(8);
        content.addView(btArabicCheck, acLp);

        final List<BtHidController.BondedTv> bonded = tvHub.getBtHid().listBondedDevices();
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle("كيبورد وماوس البلوتوث (HID)")
            .setView(content);

        if (!bonded.isEmpty()) {
            String[] names = new String[bonded.size()];
            for (int i = 0; i < bonded.size(); i++) {
                names[i] = "🔵 اتصال بـ: " + bonded.get(i).name;
            }
            builder.setItems(names, (d, which) -> {
                tvHub.setTransportMode(TvConnectionHub.MODE_BT);
                updateAllStatuses();
                tvHub.getBtHid().connectToDevice(bonded.get(which).device);
            });
        }

        builder.setPositiveButton("إظهار الهاتف (120 ث)", (d, w) -> requestBtDiscoverable())
            .setNeutralButton("إعدادات البلوتوث", (d, w) -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)))
            .setNegativeButton(tvHub.getBtHid().isConnected() ? "قطع الاتصال" : "إغلاق", (d, w) -> {
                if (tvHub.getBtHid().isConnected()) {
                    tvHub.getBtHid().disconnect();
                }
            })
            .show();
    }

    private void requestBtDiscoverable() {
        try {
            Intent intent = new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE);
            intent.putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120);
            startActivity(intent);
        } catch (Exception ex) {
            Toast.makeText(this, "تعذر طلب إظهار البلوتوث", Toast.LENGTH_SHORT).show();
        }
    }

    // --- Original IR Calibration & Voice Logic ---

    private boolean ensureIr() {
        if (transmitter.isAvailable()) {
            return true;
        }
        Toast.makeText(this, "منفذ الأشعة تحت الحمراء (IR) غير متاح في هذا الهاتف — استخدم واي فاي أو بلوتوث للتلفزيون", Toast.LENGTH_LONG).show();
        return false;
    }

    private void showAcCalibration(final int index) {
        if (!ensureIr()) {
            return;
        }
        if (index < 0 || index >= AcRemote.profileCount()) {
            Toast.makeText(this, "جرّبنا كل أكواد المكيف المتاحة", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle("إعداد المكيف (" + (index + 1) + "/" + AcRemote.profileCount() + ")")
            .setMessage("الكود: " + AcRemote.profileName(index) + "\n\nوجّه الهاتف نحو المكيف واضغط \"إرسال تجربة\". إذا استجاب المكيف فاختر \"نعم، يعمل\".")
            .setPositiveButton("إرسال تجربة", (d, w) -> {
                try {
                    String msg = acRemote.sendTest(index);
                    listeningStatus.setText(msg);
                    confirmAcWorks(index);
                } catch (Exception ex) {
                    Toast.makeText(this, ex.getMessage(), Toast.LENGTH_SHORT).show();
                }
            })
            .setNeutralButton("الكود التالي", (d, w) -> showAcCalibration(index + 1))
            .setNegativeButton("إغلاق", null)
            .show();
    }

    private void confirmAcWorks(final int index) {
        new AlertDialog.Builder(this)
            .setTitle("هل استجاب المكيف؟")
            .setMessage("الكود المختبر: " + AcRemote.profileName(index))
            .setPositiveButton("نعم، يعمل", (d, w) -> {
                prefs.edit().putInt(RemotePreferences.AC_PROFILE, index).apply();
                updateSetupStatus();
                Toast.makeText(this, "تم حفظ كود المكيف ✓", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("لا، جرّب التالي", (d, w) -> showAcCalibration(index + 1))
            .show();
    }

    private void showTvCalibration(final int index) {
        if (!ensureIr()) {
            return;
        }
        if (index < 0 || index >= TvProfiles.count()) {
            Toast.makeText(this, "جرّبنا كل أكواد التلفزيون المتاحة", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle("إعداد التلفزيون IR (" + (index + 1) + "/" + TvProfiles.count() + ")")
            .setMessage("النوع: " + TvProfiles.name(index) + "\n\nوجّه الهاتف نحو التلفزيون واضغط \"إرسال تجربة\".")
            .setPositiveButton("إرسال تجربة", (d, w) -> {
                try {
                    String msg = TvProfiles.sendTest(index, transmitter);
                    listeningStatus.setText(msg);
                    confirmTvWorks(index);
                } catch (Exception ex) {
                    Toast.makeText(this, ex.getMessage(), Toast.LENGTH_SHORT).show();
                }
            })
            .setNeutralButton("الكود التالي", (d, w) -> showTvCalibration(index + 1))
            .setNegativeButton("إغلاق", null)
            .show();
    }

    private void confirmTvWorks(final int index) {
        new AlertDialog.Builder(this)
            .setTitle("هل استجاب التلفزيون؟")
            .setMessage("النوع المختبر: " + TvProfiles.name(index))
            .setPositiveButton("نعم، يعمل", (d, w) -> {
                prefs.edit().putInt(RemotePreferences.TV_PROFILE, index).apply();
                updateSetupStatus();
                Toast.makeText(this, "تم حفظ كود التلفزيون ✓", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("لا، جرّب التالي", (d, w) -> showTvCalibration(index + 1))
            .show();
    }

    private void startSingleVoiceCommand() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SD");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "قل الأمر الآن (مثلاً: ابحث عن قرآن / شغّل المكيف 24)");
        try {
            startActivityForResult(intent, REQUEST_SPEECH);
        } catch (ActivityNotFoundException ex) {
            Toast.makeText(this, "خدمة التعرف على الكلام غير مثبتة على الهاتف", Toast.LENGTH_LONG).show();
        }
    }

    private void toggleContinuousListening() {
        if (VoiceListeningService.isRunning()) {
            VoiceListeningService.stop(this);
            updateListeningUi();
            return;
        }
        startContinuousListening();
    }

    private void startContinuousListening() {
        List<String> reqPerms = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            reqPerms.add(Manifest.permission.RECORD_AUDIO);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            reqPerms.add("android.permission.POST_NOTIFICATIONS");
        }
        if (!reqPerms.isEmpty()) {
            requestPermissions(reqPerms.toArray(new String[0]), REQUEST_MICROPHONE);
            return;
        }
        VoiceListeningService.start(this);
        updateListeningUi();
    }

    private void openBatterySettings() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
                return;
            }
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Exception ex) {
            Toast.makeText(this, "افتح إعدادات البطارية يدوياً واستثنِ التطبيق", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_SPEECH && resultCode == RESULT_OK && data != null) {
            ArrayList<String> matches = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (matches != null && !matches.isEmpty()) {
                String text = matches.get(0);
                heardText.setText("المسموع: " + text);
                RemoteCommand cmd = CommandParser.parse(text);
                if (cmd != null) {
                    executeCommand(cmd);
                } else {
                    listeningStatus.setText("لم أفهم الأمر: " + text);
                }
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_MICROPHONE) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startContinuousListening();
            } else {
                listeningStatus.setText("صلاحية الميكروفون مطلوبة للاستماع من بعيد.");
                Toast.makeText(this, "اسمح للتطبيق باستخدام الميكروفون ثم جرّب مرة أخرى", Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQUEST_BLUETOOTH) {
            if (tvHub.getBtHid().hasConnectPermission()) {
                ensureBtAndShowDialog();
            } else {
                Toast.makeText(this, "صلاحية الأجهزة القريبة (البلوتوث) مطلوبة", Toast.LENGTH_LONG).show();
            }
        }
    }

    // --- UI State Refresh ---

    private void updateAllStatuses() {
        updateTransportButtonsUi();
        updateConnectionStatusText();
        updateTouchpadHint();
        updateSetupStatus();
    }

    private void updateTransportButtonsUi() {
        String mode = tvHub.getTransportMode();
        stylePill(btnModeAuto, TvConnectionHub.MODE_AUTO.equals(mode));
        stylePill(btnModeWifi, TvConnectionHub.MODE_WIFI.equals(mode));
        stylePill(btnModeBt, TvConnectionHub.MODE_BT.equals(mode));
        stylePill(btnModeIr, TvConnectionHub.MODE_IR.equals(mode));
    }

    private void stylePill(Button btn, boolean active) {
        if (btn == null) return;
        btn.setBackground(roundRect(active ? COLOR_PRIMARY : Color.WHITE, 12, active ? COLOR_PRIMARY : COLOR_BORDER, 1));
        btn.setTextColor(active ? Color.WHITE : COLOR_NAVY);
    }

    private void updateConnectionStatusText() {
        if (connectionStatusText == null) return;
        AtvRemoteClient atv = tvHub.getAtvClient();
        BtHidController bt = tvHub.getBtHid();

        String wifiLine = atv.isConnected()
            ? "واي فاي (Android TV): متصل بـ " + atv.getPairedTvName() + " ✓"
            : (atv.hasPairedTv() ? "واي فاي: محفوظ (" + atv.getPairedTvName() + ") — غير متصل" : "واي فاي (Android TV): غير مقترن");

        String btLine;
        if (!BtHidController.isSupportedOnDevice()) {
            btLine = "بلوتوث (HID): يتطلب Android 9+";
        } else if (bt.isConnected()) {
            btLine = "بلوتوث (كيبورد/ماوس): متصل بـ " + bt.getConnectedDeviceName() + " ✓";
        } else if (bt.isRegistered()) {
            btLine = "بلوتوث (كيبورد/ماوس): جاهز — اختر التلفزيون للربط";
        } else {
            btLine = "بلوتوث (كيبورد/ماوس): غير مفعّل";
        }

        connectionStatusText.setText(wifiLine + "\n" + btLine);
        if (atv.isConnected() || bt.isConnected()) {
            connectionStatusText.setTextColor(COLOR_GREEN);
        } else {
            connectionStatusText.setTextColor(COLOR_NAVY);
        }
    }

    private void updateTouchpadHint() {
        if (touchpadHintText == null) return;
        if (shouldUseBtMouse()) {
            touchpadHintText.setText("وضع ماوس بلوتوث نشط ✓ — حرّك السهم باللمس واضغط للنقر");
            touchpadHintText.setTextColor(COLOR_GREEN);
        } else {
            touchpadHintText.setText("اسحب للاتجاهات (فوق / تحت / يمين / يسار) واضغط ضغطة واحدة لـ OK");
            touchpadHintText.setTextColor(COLOR_MUTED);
        }
    }

    private void updateListeningUi() {
        if (continuousButton == null) return;
        if (VoiceListeningService.isRunning()) {
            continuousButton.setText("إيقاف الاستماع المستمر (يعمل الآن)");
            continuousButton.setBackground(roundRect(COLOR_ERROR, 14, COLOR_ERROR, 0));
            continuousButton.setTextColor(Color.WHITE);
        } else {
            continuousButton.setText("تشغيل الاستماع المستمر (يا ريموت)");
            continuousButton.setBackground(roundRect(Color.WHITE, 14, COLOR_BORDER, 1));
            continuousButton.setTextColor(COLOR_NAVY);
        }
    }

    private void updateSetupStatus() {
        if (setupStatus == null) return;
        boolean irAvailable = transmitter.isAvailable();
        int acProfile = prefs.getInt(RemotePreferences.AC_PROFILE, -1);
        int tvProfile = prefs.getInt(RemotePreferences.TV_PROFILE, -1);

        String irLine = irAvailable ? "منفذ IR: جاهز ✓" : "منفذ IR: غير متاح في هذا الهاتف";
        String acLine = (acProfile >= 0 && acProfile < AcRemote.profileCount())
            ? "المكيف: مضبوط — الكود " + (acProfile + 1) + " ✓"
            : "المكيف: يحتاج اختبار كود";
        String tvLine = (tvProfile >= 0 && tvProfile < TvProfiles.count())
            ? "التلفزيون IR: مضبوط — الكود " + (tvProfile + 1) + " (" + TvProfiles.name(tvProfile) + ") ✓"
            : "التلفزيون IR: غير مضبوط (الواي فاي والبلوتوث يعملان بدونه)";

        setupStatus.setText(irLine + "\n" + acLine + "\n" + tvLine);
        if (irAvailable && acProfile >= 0 && tvProfile >= 0) {
            setupStatus.setTextColor(COLOR_GREEN);
        } else if (irAvailable) {
            setupStatus.setTextColor(COLOR_WARN);
        } else {
            setupStatus.setTextColor(COLOR_MUTED);
        }
    }

    // --- UI Construction Helpers ---

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(roundRect(Color.WHITE, 22, COLOR_BORDER, 1));
        card.setElevation(dp(3));
        return card;
    }

    private TextView makeSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(COLOR_NAVY);
        LinearLayout.LayoutParams lp = lpMatchWrap();
        lp.bottomMargin = dp(8);
        tv.setLayoutParams(lp);
        return tv;
    }

    private LinearLayout makeRow(int gapDp) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        GradientDrawable spacer = new GradientDrawable();
        spacer.setSize(gapDp, 1);
        spacer.setColor(Color.TRANSPARENT);
        row.setDividerDrawable(spacer);
        return row;
    }

    private Button makePrimaryButton(String text, View.OnClickListener click) {
        Button b = makeBaseButton(text, Color.WHITE, COLOR_PRIMARY, COLOR_PRIMARY, 14, click);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        return b;
    }

    private Button makeDarkButton(String text, View.OnClickListener click) {
        Button b = makeBaseButton(text, Color.WHITE, COLOR_NAVY, COLOR_NAVY, 14, click);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        return b;
    }

    private Button makeOutlineButton(String text, View.OnClickListener click) {
        return makeBaseButton(text, COLOR_NAVY, Color.WHITE, COLOR_BORDER, 14, click);
    }

    private Button makePillButton(String text, View.OnClickListener click) {
        Button b = makeBaseButton(text, COLOR_NAVY, Color.WHITE, COLOR_BORDER, 12, click);
        b.setTextSize(12);
        b.setMinimumHeight(dp(38));
        b.setPadding(dp(4), dp(6), dp(4), dp(6));
        return b;
    }

    private Button makeKeyButton(String text, View.OnClickListener click) {
        Button b = makeBaseButton(text, COLOR_NAVY, Color.rgb(248, 250, 253), COLOR_BORDER, 13, click);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinimumHeight(dp(46));
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        return b;
    }

    private Button makeAccentKeyButton(String text, View.OnClickListener click) {
        Button b = makeBaseButton(text, COLOR_PRIMARY, COLOR_SOFT_BLUE, COLOR_BORDER, 13, click);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinimumHeight(dp(46));
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        return b;
    }

    private Button makeDangerKeyButton(String text, View.OnClickListener click) {
        Button b = makeBaseButton(text, Color.WHITE, COLOR_ERROR, COLOR_ERROR, 13, click);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMinimumHeight(dp(46));
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        return b;
    }

    private Button makeBaseButton(String text, int textColor, int fillColor, int strokeColor, int radiusDp, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(13);
        b.setMinimumHeight(dp(44));
        b.setMinWidth(0);
        b.setPadding(dp(10), dp(8), dp(10), dp(8));
        b.setBackground(roundRect(fillColor, radiusDp, strokeColor, 1));
        b.setOnClickListener(click);
        return b;
    }

    private GradientDrawable roundRect(int fillColor, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) {
            gd.setStroke(dp(strokeDp), strokeColor);
        }
        return gd;
    }

    private LinearLayout.LayoutParams lpMatchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams cardMarginLp() {
        LinearLayout.LayoutParams lp = lpMatchWrap();
        lp.bottomMargin = dp(14);
        return lp;
    }

    private LinearLayout.LayoutParams weightLp(int weight) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
    }

    private void hapticTick() {
        if (vibrator == null) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(18, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(18);
            }
        } catch (Exception ignored) {
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
