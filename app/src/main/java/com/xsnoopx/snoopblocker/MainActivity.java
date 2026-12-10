package com.xsnoopx.snoopblocker;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.IDN;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public class MainActivity extends Activity {

    private static final int REQ_VPN = 1001;
    private static final int REQ_NOTIFICATIONS = 1002;
    private static final int REQ_EXPORT = 1003;
    private static final int REQ_IMPORT = 1004;
    private static final String STATE_OPTIONS_EXPANDED = "options_expanded";
    private static final String KEY_BATTERY_PROMPTED = "battery_prompt_shown";
    private static final String KEY_NOTIFICATIONS_ASKED = "notifications_asked";
    private static final String KEY_PENDING_UPDATE_PATH = "pending_update_path";
    private static final int MAX_BACKUP_BYTES = 1024 * 1024;
    private static final int MAX_BACKUP_ITEMS = 10000;

    private static final int BG = Color.parseColor("#0E0A15");
    private static final int CARD = Color.parseColor("#191126");
    private static final String PIX_KEY = "xsnoopx@msn.com";
    private static final String PIX_PAYLOAD =
            "00020126370014br.gov.bcb.pix0115xsnoopx@msn.com5204000053039865802BR5916SNOOP RADIO ETS26006BRASIL62070503***6304BC64";
    private static final int CARD_2 = Color.parseColor("#140E1F");
    private static final int BORDER = Color.parseColor("#35264D");
    private static final int TEXT = Color.parseColor("#F4EEFF");
    private static final int MUTED = Color.parseColor("#A99ABF");
    private static final int ACCENT = Color.parseColor("#B57BFF");
    private static final int GREEN = Color.parseColor("#6EE7A8");
    private static final int RED = Color.parseColor("#FF7A8A");

    private FrameLayout powerButton;
    private ImageView powerIcon;
    private TextView powerLabel;
    private View powerRing;
    private TextView statusText;
    private TextView statusDetail;
    private TextView blockedValue;
    private TextView diagnosticsQueries;
    private TextView diagnosticsUpstream;
    private TextView diagnosticsPrivateDns;
    private TextView diagnosticsApps;
    private TextView diagnosticsBlockTest;
    private TextView blockTestAction;
    private TextView privateDnsAction;
    private TextView appsFilterAction;
    private TextView domainedValue;
    private TextView whitelistTitle;
    private EditText whitelistInput;
    private LinearLayout whitelistList;
    private TextView customTitle;
    private EditText customInput;
    private LinearLayout customList;
    private TextView appsSummary;
    private TextView exemptSummary;
    private TextView historyTitle;
    private LinearLayout historyList;
    private TextView historyBlockedTab;
    private TextView historyAllowedTab;
    private boolean historyFilterAllowed = true;
    private String historySignature = "";
    private View statusDot;
    private FrameLayout notifButton;
    private View notifPlate;
    private ImageView notifIcon;
    private SharedPreferences prefs;
    private boolean pendingStart;
    private boolean restartingVpn;
    private boolean optionsExpanded;
    private LinearLayout optionsContainer;
    private TextView optionsToggle;
    private TextView batteryStatusText;
    private TextView batteryActionButton;
    private boolean batteryPromptShowing;
    private TextView updateStatusText;
    private TextView updateActionButton;
    private Switch autoUpdateSwitch;
    private boolean updateCheckRunning;
    private boolean updateDialogShowing;
    private File pendingUpdateFile;
    private boolean wasRunningOnCreate;
    private AlertDialog batteryDialog;
    private AlertDialog updateDialog;
    private final List<AlertDialog> activeDialogs = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            refresh();
            handler.postDelayed(this, 800);
        }
    };
    private final Runnable batteryPromptTask = this::maybeShowBatteryPrompt;
    private final Runnable restoreVpnTask = () -> {
        if (isFinishing() || isDestroyed()) return;
        if (wasRunningOnCreate && !BlockerVpnService.isRunning()
                && !BlockerVpnService.isStarting() && !pendingStart) {
            requestVpn();
        }
    };
    private final Runnable updateCheckTask = () -> {
        if (!isFinishing() && !isDestroyed()) maybeCheckForUpdates(true);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        prefs = getSharedPreferences(BlockerVpnService.PREFS_NAME, MODE_PRIVATE);
        if (savedInstanceState != null) {
            optionsExpanded = savedInstanceState.getBoolean(STATE_OPTIONS_EXPANDED, false);
        }
        restorePendingUpdateFile();
        buildUi();
        // Se a proteção já estava ativa alguma vez, o app tenta religar sozinho ao abrir
        // (é o que recupera a VPN depois de uma atualização ou de o Android encerrar o serviço).
        wasRunningOnCreate = prefs.getBoolean("running", false)
                || prefs.getBoolean(BlockerVpnService.KEY_AUTO_START, false);
        boolean askedNotifications = maybeAskNotifications();
        if (!askedNotifications) {
            handler.postDelayed(batteryPromptTask, 650);
        }
        // O refresh periódico só roda enquanto a tela está visível (onResume).
        // Uma atualização do APK encerra o processo e a VPN. Se a proteção
        // estava ligada antes, restaure-a sem obrigar o usuário a tocar de novo.
        handler.postDelayed(restoreVpnTask, 700);
        handler.postDelayed(updateCheckTask, 2400);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing() || isDestroyed()) return;
        handler.removeCallbacks(refreshTask);
        handler.post(refreshTask);
        refresh();
        BlockerVpnService.ensureChannels(this);
        BlockerVpnService.cleanupLegacyChannel(this);
        BlockerVpnService.syncShortcut(this);
        if (pendingUpdateFile != null && UpdateManager.canInstall(this)) {
            File apk = pendingUpdateFile;
            setPendingUpdateFile(null);
            installUpdate(apk);
        }
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refreshTask);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(refreshTask);
        handler.removeCallbacks(batteryPromptTask);
        handler.removeCallbacks(restoreVpnTask);
        handler.removeCallbacks(updateCheckTask);
        handler.removeCallbacks(restartVpnTask);
        handler.removeCallbacksAndMessages(null);
        for (AlertDialog dialog : new ArrayList<>(activeDialogs)) {
            try {
                dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
        activeDialogs.clear();
        batteryDialog = null;
        updateDialog = null;
        batteryPromptShowing = false;
        updateDialogShowing = false;
        super.onDestroy();
    }

    private AlertDialog showTrackedDialog(AlertDialog dialog) {
        if (dialog == null || isFinishing() || isDestroyed()) return dialog;
        activeDialogs.add(dialog);
        dialog.setOnDismissListener(dismissed -> {
            activeDialogs.remove(dialog);
            if (dialog == batteryDialog) {
                batteryDialog = null;
                batteryPromptShowing = false;
            }
            if (dialog == updateDialog) {
                updateDialog = null;
                updateDialogShowing = false;
            }
        });
        try {
            dialog.show();
        } catch (Exception ignored) {
            activeDialogs.remove(dialog);
        }
        return dialog;
    }

    private void restorePendingUpdateFile() {
        String path = prefs.getString(KEY_PENDING_UPDATE_PATH, null);
        if (path == null || path.trim().isEmpty()) return;
        File apk = new File(path);
        if (apk.isFile()) {
            pendingUpdateFile = apk;
        } else {
            prefs.edit().remove(KEY_PENDING_UPDATE_PATH).apply();
        }
    }

    private void setPendingUpdateFile(File apk) {
        pendingUpdateFile = apk;
        if (prefs == null) return;
        if (apk == null) {
            prefs.edit().remove(KEY_PENDING_UPDATE_PATH).apply();
        } else {
            prefs.edit().putString(KEY_PENDING_UPDATE_PATH, apk.getAbsolutePath()).apply();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean(STATE_OPTIONS_EXPANDED, optionsExpanded);
        super.onSaveInstanceState(outState);
    }

    private boolean maybeAskNotifications() {
        if (Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        if (prefs.getBoolean(KEY_NOTIFICATIONS_ASKED, false)) return false;
        prefs.edit().putBoolean(KEY_NOTIFICATIONS_ASKED, true).apply();
        try {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIFICATIONS);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isIgnoringBatteryOptimizations() {
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        return power != null && power.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void maybeShowBatteryPrompt() {
        if (batteryPromptShowing || isFinishing() || isDestroyed()) return;
        if (isIgnoringBatteryOptimizations()) return;
        if (prefs.getBoolean(KEY_BATTERY_PROMPTED, false)) return;
        batteryPromptShowing = true;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Bateria e segundo plano")
                .setMessage("Para o bloqueio continuar em segundo plano e voltar sozinho depois de reiniciar, "
                        + "o Android precisa deixar o Snoop Blocker fora da otimização de bateria.\n\n"
                        + "Isso não desliga a bateria do aparelho: só evita que o sistema encerre a VPN. "
                        + "O sistema vai pedir sua confirmação.\n\n"
                        + "Você pode mudar isso depois em MOSTRAR + OPÇÕES > Bateria e segundo plano.")
                .setPositiveButton("PERMITIR", (d, which) -> {
                    batteryPromptShowing = false;
                    requestBatteryExemption();
                })
                .setNegativeButton("AGORA NÃO", (d, which) -> {
                    batteryPromptShowing = false;
                    refreshBatteryCard();
                })
                .create();
        dialog.setOnCancelListener(d -> batteryPromptShowing = false);
        batteryDialog = dialog;
        try {
            showTrackedDialog(dialog);
            if (dialog.isShowing()) {
                prefs.edit().putBoolean(KEY_BATTERY_PROMPTED, true).apply();
            } else {
                batteryPromptShowing = false;
                batteryDialog = null;
            }
        } catch (Exception ignored) {
            batteryPromptShowing = false;
            batteryDialog = null;
        }
    }

    private void requestBatteryExemption() {
        if (isIgnoringBatteryOptimizations()) {
            openBatteryOptimizationSettings();
            return;
        }
        Intent request = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
        request.setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(request);
        } catch (ActivityNotFoundException | SecurityException e) {
            openBatteryOptimizationSettings();
        }
    }

    private void openBatteryOptimizationSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this,
                    "Abra as configurações de bateria do Android e permita o Snoop Blocker.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, float sp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    private LinearLayout card(int color) {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), BORDER);
        view.setBackground(bg);
        return view;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private TextView pill(String label, int background, int foreground) {
        TextView button = text(label, 13, foreground, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setClickable(true);
        button.setFocusable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(background);
        bg.setCornerRadius(dp(12));
        button.setBackground(bg);
        return button;
    }

    private TextView gradientPill(String label, int startColor, int endColor, int foreground) {
        TextView button = text(label, 13, foreground, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(48));
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setClickable(true);
        button.setFocusable(true);
        button.setElevation(dp(3));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{startColor, endColor});
        bg.setCornerRadius(dp(12));
        button.setBackground(bg);
        return button;
    }

    private void addDonateCard(LinearLayout root) {
        LinearLayout donate = new LinearLayout(this);
        donate.setOrientation(LinearLayout.VERTICAL);
        donate.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Color.parseColor("#241335"), Color.parseColor("#141020")});
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), Color.parseColor("#3B2A58"));
        donate.setBackground(bg);
        LinearLayout.LayoutParams donateParams = matchWrap();
        donateParams.setMargins(0, dp(16), 0, 0);
        root.addView(donate, donateParams);

        TextView title = text("Apoie o projeto", 18, TEXT, true);
        donate.addView(title);

        TextView description = text(
                "Os apps são gratuitos. Se quiser ajudar a manter o servidor no ar, "
                        + "qualquer valor faz diferença.",
                13, MUTED, false);
        description.setPadding(0, dp(7), 0, 0);
        description.setLineSpacing(dp(2), 1f);
        donate.addView(description);

        LinearLayout pixRow = new LinearLayout(this);
        pixRow.setOrientation(LinearLayout.HORIZONTAL);
        pixRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams pixRowParams = matchWrap();
        pixRowParams.setMargins(0, dp(12), 0, 0);
        donate.addView(pixRow, pixRowParams);

        ImageView qr = new ImageView(this);
        qr.setImageResource(R.drawable.qr_pix);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qr.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable qrBg = new GradientDrawable();
        qrBg.setColor(Color.WHITE);
        qrBg.setCornerRadius(dp(14));
        qrBg.setStroke(dp(1), Color.parseColor("#29FFFFFF"));
        qr.setBackground(qrBg);
        qr.setElevation(dp(8));
        qr.setContentDescription("Abrir QR Code Pix da Snoop App's");
        qr.setClickable(true);
        qr.setFocusable(true);
        qr.setOnClickListener(v -> showPixQrDialog());
        pixRow.addView(qr, new LinearLayout.LayoutParams(dp(118), dp(118)));

        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sideParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sideParams.setMargins(dp(14), 0, 0, 0);
        pixRow.addView(side, sideParams);

        TextView donateButton = gradientPill("\uD83D\uDC9C Doar agora",
                Color.parseColor("#B57BFF"), Color.parseColor("#5A20C6"),
                Color.parseColor("#160B24"));
        donateButton.setContentDescription("Doar agora por Pix");
        donateButton.setOnClickListener(v -> showPixQrDialog());
        side.addView(donateButton, matchWrap());

        TextView copyButton = gradientPill("Copiar código Pix",
                Color.parseColor("#FFC42E"), Color.parseColor("#E09B00"),
                Color.parseColor("#231A00"));
        copyButton.setContentDescription("Copiar o código Pix");
        copyButton.setOnClickListener(v -> copyPixCode());
        LinearLayout.LayoutParams copyParams = matchWrap();
        copyParams.setMargins(0, dp(8), 0, 0);
        side.addView(copyButton, copyParams);

        String noteText = "Chave: " + PIX_KEY + " · qualquer valor · obrigado!";
        SpannableString note = new SpannableString(noteText);
        int keyStart = noteText.indexOf(PIX_KEY);
        note.setSpan(new StyleSpan(Typeface.BOLD), keyStart, keyStart + PIX_KEY.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView noteView = text(noteText, 11.5f, MUTED, false);
        noteView.setText(note);
        noteView.setPadding(0, dp(8), 0, 0);
        noteView.setLineSpacing(dp(2), 1f);
        donate.addView(noteView);

        TextView discord = text("\uD83D\uDCAC Falar no Discord", 13, TEXT, true);
        discord.setGravity(Gravity.CENTER);
        discord.setMinHeight(dp(48));
        discord.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable discordBg = new GradientDrawable();
        discordBg.setColor(Color.parseColor("#171021"));
        discordBg.setCornerRadius(dp(12));
        discordBg.setStroke(dp(1), BORDER);
        discord.setBackground(discordBg);
        discord.setClickable(true);
        discord.setFocusable(true);
        discord.setContentDescription("Falar no Discord");
        discord.setOnClickListener(v -> openDiscord());
        LinearLayout.LayoutParams discordParams = matchWrap();
        discordParams.setMargins(0, dp(10), 0, 0);
        donate.addView(discord, discordParams);
    }

    private void copyPixCode() {
        try {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (clipboard == null) throw new IllegalStateException("Área de transferência indisponível.");
            clipboard.setPrimaryClip(ClipData.newPlainText("Pix Snoop App's", PIX_PAYLOAD));
            Toast.makeText(this, "Código Pix copiado!", Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {
            Toast.makeText(this, "Não foi possível copiar o código Pix.", Toast.LENGTH_LONG).show();
        }
    }

    private void showPixQrDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(20), dp(4));

        TextView hint = text(
                "Escaneie com o app do seu banco ou copie o código Pix abaixo.",
                12, MUTED, false);
        hint.setLineSpacing(dp(2), 1f);
        content.addView(hint);

        ImageView qr = new ImageView(this);
        qr.setImageResource(R.drawable.qr_pix);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qr.setPadding(dp(10), dp(10), dp(10), dp(10));
        GradientDrawable qrBg = new GradientDrawable();
        qrBg.setColor(Color.WHITE);
        qrBg.setCornerRadius(dp(16));
        qr.setBackground(qrBg);
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(dp(240), dp(240));
        qrParams.gravity = Gravity.CENTER_HORIZONTAL;
        qrParams.setMargins(0, dp(14), 0, 0);
        content.addView(qr, qrParams);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("QR Code Pix")
                .setView(content)
                .setPositiveButton("Copiar código Pix", (d, which) -> copyPixCode())
                .setNegativeButton("Fechar", null)
                .create();
        showTrackedDialog(dialog);
    }

    private void openDiscord() {
        if (isFinishing() || isDestroyed()) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://discord.com/users/791789988315398165")));
        } catch (Exception e) {
            Toast.makeText(this, "Não foi possível abrir o Discord.", Toast.LENGTH_SHORT).show();
        }
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(18), dp(22), dp(28));
        scroll.addView(root, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(header, matchWrap());

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.snoop_blocker);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(dp(86), dp(86));
        logoParams.setMargins(0, 0, dp(14), 0);
        header.addView(logo, logoParams);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        header.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView title = text("Snoop Blocker", 25, TEXT, true);
        title.setSingleLine(true);
        title.setAutoSizeTextTypeUniformWithConfiguration(17, 25, 1, TypedValue.COMPLEX_UNIT_SP);
        titleBox.addView(title);
        TextView subtitle = text("Bloqueio por VPN local  •  sem root", 12, MUTED, false);
        subtitle.setSingleLine(true);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        subtitle.setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, TypedValue.COMPLEX_UNIT_SP);
        subtitle.setPadding(0, dp(4), 0, 0);
        titleBox.addView(subtitle);

        notifButton = new FrameLayout(this);
        LinearLayout.LayoutParams notifParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        notifParams.setMargins(dp(8), 0, 0, 0);
        header.addView(notifButton, notifParams);

        notifPlate = new View(this);
        notifButton.addView(notifPlate, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));

        notifIcon = new ImageView(this);
        notifIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        notifButton.addView(notifIcon, new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER));

        notifButton.setClickable(true);
        notifButton.setFocusable(true);
        notifButton.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            toggleNotificationSilence();
        });
        notifButton.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            openNotificationSettings();
            return true;
        });

        LinearLayout statusCard = card(CARD);
        LinearLayout.LayoutParams statusParams = matchWrap();
        statusParams.setMargins(0, dp(18), 0, 0);
        root.addView(statusCard, statusParams);

        TextView eyebrow = text("STATUS DA PROTEÇÃO", 10, ACCENT, true);
        eyebrow.setLetterSpacing(0.14f);
        eyebrow.setGravity(Gravity.CENTER);
        statusCard.addView(eyebrow);

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER);
        statusRow.setPadding(0, dp(9), 0, 0);
        statusCard.addView(statusRow, matchWrap());

        statusDot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.parseColor("#4A3A60"));
        statusDot.setBackground(dotBg);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(10), dp(10));
        dotParams.setMargins(0, 0, dp(9), 0);
        statusRow.addView(statusDot, dotParams);

        statusText = text("Desativado", 28, MUTED, true);
        statusRow.addView(statusText);

        statusDetail = text("Ative o bloqueio para o Android pedir autorização da VPN.", 12, MUTED, false);
        statusDetail.setPadding(0, dp(7), 0, 0);
        statusDetail.setGravity(Gravity.CENTER);
        statusDetail.setLineSpacing(dp(2), 1f);
        statusCard.addView(statusDetail);

        LinearLayout powerArea = new LinearLayout(this);
        powerArea.setOrientation(LinearLayout.VERTICAL);
        powerArea.setGravity(Gravity.CENTER_HORIZONTAL);
        powerArea.setPadding(0, dp(16), 0, dp(2));
        statusCard.addView(powerArea, matchWrap());

        FrameLayout powerShell = new FrameLayout(this);
        int shellSize = dp(150);
        powerArea.addView(powerShell, new LinearLayout.LayoutParams(shellSize, shellSize));

        powerRing = new View(this);
        powerRing.setBackground(powerRingBackground(ACCENT, false));
        powerShell.addView(powerRing, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        powerButton = new FrameLayout(this);
        FrameLayout.LayoutParams buttonParams = new FrameLayout.LayoutParams(
                dp(112), dp(112), Gravity.CENTER);
        powerButton.setClickable(true);
        powerButton.setFocusable(true);
        powerButton.setBackground(powerButtonBackground(ACCENT, false));
        powerButton.setOnClickListener(v -> onPowerPressed());
        powerShell.addView(powerButton, buttonParams);

        powerIcon = new ImageView(this);
        powerIcon.setImageResource(R.drawable.ic_power);
        powerIcon.setColorFilter(ACCENT);
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(
                dp(42), dp(42), Gravity.CENTER);
        powerButton.addView(powerIcon, iconParams);

        powerLabel = text("LIGAR PROTEÇÃO", 12, ACCENT, true);
        powerLabel.setLetterSpacing(0.08f);
        powerLabel.setGravity(Gravity.CENTER);
        powerLabel.setPadding(0, dp(11), 0, 0);
        powerArea.addView(powerLabel);

        TextView powerHint = text("Toque para ativar ou desativar", 10.5f, MUTED, false);
        powerHint.setGravity(Gravity.CENTER);
        powerHint.setPadding(0, dp(4), 0, 0);
        powerArea.addView(powerHint);

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams statsParams = matchWrap();
        statsParams.setMargins(0, dp(12), 0, 0);
        root.addView(stats, statsParams);

        LinearLayout blockedCard = card(CARD_2);
        LinearLayout.LayoutParams blockedParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blockedParams.setMargins(0, 0, dp(6), 0);
        stats.addView(blockedCard, blockedParams);
        TextView blockedLabel = text("CONSULTAS BLOQUEADAS", 9, MUTED, true);
        blockedLabel.setLetterSpacing(0.08f);
        blockedCard.addView(blockedLabel);
        blockedValue = text("0", 30, TEXT, true);
        blockedValue.setPadding(0, dp(5), 0, 0);
        blockedCard.addView(blockedValue);

        LinearLayout domainsCard = card(CARD_2);
        LinearLayout.LayoutParams domainsParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        domainsParams.setMargins(dp(6), 0, 0, 0);
        stats.addView(domainsCard, domainsParams);
        TextView domainsLabel = text("DOMÍNIOS NA LISTA", 9, MUTED, true);
        domainsLabel.setLetterSpacing(0.08f);
        domainsCard.addView(domainsLabel);
        domainedValue = text(NumberFormat.getIntegerInstance(new Locale("pt", "BR")).format(206534), 30, TEXT, true);
        domainedValue.setPadding(0, dp(5), 0, 0);
        domainsCard.addView(domainedValue);

        LinearLayout readerCard = card(CARD);
        LinearLayout.LayoutParams readerParams = matchWrap();
        readerParams.setMargins(0, dp(14), 0, 0);
        root.addView(readerCard, readerParams);

        TextView readerTitle = text("LEITOR SNOOP", 10, ACCENT, true);
        readerTitle.setLetterSpacing(0.14f);
        readerCard.addView(readerTitle);

        TextView readerBody = text(
                "Páginas com aviso de anti-adblock: abra o link no leitor e o muro é removido. "
                        + "A proteção DNS continua bloqueando os anúncios de verdade.",
                12.5f, MUTED, false);
        readerBody.setLineSpacing(dp(3), 1f);
        readerBody.setPadding(0, dp(7), 0, dp(10));
        readerCard.addView(readerBody);

        TextView readerButton = pill("ABRIR O LEITOR", ACCENT, Color.parseColor("#160B24"));
        readerButton.setContentDescription("Abrir o leitor");
        readerButton.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            try {
                startActivity(new Intent(this, ReaderActivity.class));
            } catch (Exception ignored) {
                Toast.makeText(this, "Não foi possível abrir o leitor.", Toast.LENGTH_LONG).show();
            }
        });
        readerCard.addView(readerButton, matchWrap());

        optionsToggle = text(optionsExpanded ? "OCULTAR OPÇÕES" : "MOSTRAR + OPÇÕES", 12, ACCENT, true);
        optionsToggle.setGravity(Gravity.CENTER);
        optionsToggle.setMinHeight(dp(48));
        optionsToggle.setPadding(dp(12), 0, dp(12), 0);
        optionsToggle.setClickable(true);
        optionsToggle.setFocusable(true);
        optionsToggle.setContentDescription("Mostrar ou ocultar as opções avançadas");
        GradientDrawable optionsBg = new GradientDrawable();
        optionsBg.setColor(Color.parseColor("#171021"));
        optionsBg.setCornerRadius(dp(14));
        optionsBg.setStroke(dp(1), BORDER);
        optionsToggle.setBackground(optionsBg);
        LinearLayout.LayoutParams optionsButtonParams = matchWrap();
        optionsButtonParams.setMargins(0, dp(14), 0, 0);
        root.addView(optionsToggle, optionsButtonParams);
        optionsToggle.setOnClickListener(v -> toggleOptions());

        optionsContainer = new LinearLayout(this);
        optionsContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(optionsContainer, matchWrap());

        addDonateCard(root);

        addWhitelistCard(optionsContainer);
        addCustomBlockCard(optionsContainer);
        addAppsCard(optionsContainer);
        addHistoryCard(optionsContainer);
        addDiagnosticsCard(optionsContainer);
        addBatteryCard(optionsContainer);
        addUpdateCard(optionsContainer);
        addBackupCard(optionsContainer);

        LinearLayout infoCard = card(CARD_2);
        LinearLayout.LayoutParams infoParams = matchWrap();
        infoParams.setMargins(0, dp(16), 0, 0);
        optionsContainer.addView(infoCard, infoParams);

        TextView infoTitle = text("COMO FUNCIONA", 10, ACCENT, true);
        infoTitle.setLetterSpacing(0.14f);
        infoCard.addView(infoTitle);
        TextView infoBody = text(
                "A VPN é local: só as consultas DNS passam pelo Snoop Blocker e nenhum tráfego vai para servidores do autor. Domínios da lista são respondidos como inexistentes no aparelho. Com o DNS reforçado ligado (padrão, em DIAGNÓSTICO), as consultas liberadas pela lista local são enviadas a um resolvedor público de filtragem para uma segunda filtragem; se ele falhar, o app usa o DNS da rede e reservas públicas. Desligando o reforçado, as consultas liberadas usam só o DNS da rede/reservas.\n\nO bloqueio continua em segundo plano e a VPN é reativada depois que o aparelho reinicia.\n\nWi-Fi com portal de login (hotel, aeroporto, faculdade): desligue a proteção, conclua o login e ligue de novo. O Android não abre a página do portal enquanto uma VPN está ativa.\n\nAnúncio dentro de app: se ele já estava carregado antes de ligar a proteção, force a parada do app e abra de novo; o DNS só bloqueia consultas novas.\n\nSe o anúncio continuar, abra ÚLTIMAS CONSULTAS > Liberadas e toque em Bloquear no domínio que o app consultou ao exibir o anúncio.\n\nSe ainda aparecer anúncio no navegador, desligue o DNS seguro dele nas configurações de privacidade e segurança.",
                13, TEXT, false);
        infoBody.setPadding(0, dp(7), 0, 0);
        infoBody.setLineSpacing(dp(3), 1f);
        infoCard.addView(infoBody);

        TextView batteryWarning = text(
                "NO CELULAR FÍSICO: alguns fabricantes com economia de bateria agressiva podem bloquear a VPN "
                        + "em segundo plano ou impedir a reativação após reiniciar. Permita o Snoop Blocker nas "
                        + "opções de bateria e inicialização automática do aparelho. O boot só é tratado depois "
                        + "que o aparelho é desbloqueado.",
                12, Color.parseColor("#FFD7B0"), false);
        batteryWarning.setPadding(dp(12), dp(10), dp(12), dp(10));
        batteryWarning.setLineSpacing(dp(2), 1f);
        GradientDrawable warningBg = new GradientDrawable();
        warningBg.setColor(Color.parseColor("#2A1A24"));
        warningBg.setCornerRadius(dp(14));
        warningBg.setStroke(dp(1), Color.parseColor("#6B3A42"));
        batteryWarning.setBackground(warningBg);
        LinearLayout.LayoutParams warningParams = matchWrap();
        warningParams.setMargins(0, dp(12), 0, 0);
        infoCard.addView(batteryWarning, warningParams);

        TextView limitTitle = text("LIMITAÇÕES DESTA VERSÃO", 10, ACCENT, true);
        limitTitle.setLetterSpacing(0.14f);
        limitTitle.setPadding(0, dp(16), 0, 0);
        infoCard.addView(limitTitle);
        TextView limitBody = text(
                "Bloqueio por domínio. Não remove anúncios internos de aplicativos de vídeo, nem anúncios servidos pelo mesmo domínio do site. Endpoints DoH públicos conhecidos são bloqueados, mas DoH com IP fixo ainda pode escapar. DNS privado do Android (Configurações > Rede > DNS privado) também pode passar por fora; use Automático ou Desativado. O Android mantém o ícone de VPN visível.",
                13, MUTED, false);
        limitBody.setPadding(0, dp(7), 0, 0);
        limitBody.setLineSpacing(dp(3), 1f);
        infoCard.addView(limitBody);

        TextView footer = text("VERSÃO " + BuildConfig.VERSION_NAME + "  •  ATUALIZAÇÃO AUTOMÁTICA", 9, ACCENT, true);
        footer.setLetterSpacing(0.08f);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(22), 0, 0);
        optionsContainer.addView(footer);

        setContentView(scroll);
        applyOptionsState();
    }

    private void toggleOptions() {
        optionsExpanded = !optionsExpanded;
        applyOptionsState();
    }

    private void applyOptionsState() {
        if (optionsContainer == null || optionsToggle == null) return;
        optionsContainer.setVisibility(optionsExpanded ? View.VISIBLE : View.GONE);
        optionsToggle.setText(optionsExpanded ? "OCULTAR OPÇÕES" : "MOSTRAR + OPÇÕES");
    }

    private void addWhitelistCard(LinearLayout root) {
        LinearLayout exceptionsCard = card(CARD_2);
        LinearLayout.LayoutParams cardParams = matchWrap();
        cardParams.setMargins(0, dp(16), 0, 0);
        root.addView(exceptionsCard, cardParams);

        whitelistTitle = text("EXCEÇÕES", 10, ACCENT, true);
        whitelistTitle.setLetterSpacing(0.14f);
        exceptionsCard.addView(whitelistTitle);

        TextView description = text(
                "Libere um domínio bloqueado. A exceção vale para ele e para subdomínios.",
                12, MUTED, false);
        description.setPadding(0, dp(6), 0, 0);
        description.setLineSpacing(dp(2), 1f);
        exceptionsCard.addView(description);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(0, dp(12), 0, 0);
        exceptionsCard.addView(inputRow, matchWrap());

        whitelistInput = new EditText(this);
        whitelistInput.setHint("exemplo.com");
        whitelistInput.setHintTextColor(Color.parseColor("#6D5A83"));
        whitelistInput.setTextColor(TEXT);
        whitelistInput.setTextSize(14);
        whitelistInput.setSingleLine(true);
        whitelistInput.setGravity(Gravity.CENTER_VERTICAL);
        whitelistInput.setMinHeight(dp(46));
        whitelistInput.setPadding(dp(12), 0, dp(12), 0);
        whitelistInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        whitelistInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        whitelistInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                whitelistInput.setError(null);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        GradientDrawable inputBackground = new GradientDrawable();
        inputBackground.setColor(Color.parseColor("#100B1A"));
        inputBackground.setCornerRadius(dp(12));
        inputBackground.setStroke(dp(1), BORDER);
        whitelistInput.setBackground(inputBackground);
        inputRow.addView(whitelistInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView addButton = text("Liberar", 13, Color.parseColor("#160B24"), true);
        addButton.setGravity(Gravity.CENTER);
        addButton.setMinHeight(dp(46));
        addButton.setMinWidth(dp(76));
        addButton.setPadding(dp(12), 0, dp(12), 0);
        addButton.setClickable(true);
        addButton.setFocusable(true);
        addButton.setContentDescription("Liberar domínio");
        GradientDrawable buttonBackground = new GradientDrawable();
        buttonBackground.setColor(ACCENT);
        buttonBackground.setCornerRadius(dp(12));
        addButton.setBackground(buttonBackground);
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addParams.setMargins(dp(8), 0, 0, 0);
        inputRow.addView(addButton, addParams);
        addButton.setOnClickListener(v -> addWhitelist());
        whitelistInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addWhitelist();
                return true;
            }
            return false;
        });

        whitelistList = new LinearLayout(this);
        whitelistList.setOrientation(LinearLayout.VERTICAL);
        whitelistList.setPadding(0, dp(6), 0, 0);
        exceptionsCard.addView(whitelistList, matchWrap());
        renderWhitelist();
    }

    private void addCustomBlockCard(LinearLayout root) {
        LinearLayout customCard = card(CARD_2);
        LinearLayout.LayoutParams cardParams = matchWrap();
        cardParams.setMargins(0, dp(16), 0, 0);
        root.addView(customCard, cardParams);

        customTitle = text("BLOQUEIOS PERSONALIZADOS", 10, ACCENT, true);
        customTitle.setLetterSpacing(0.14f);
        customCard.addView(customTitle);

        TextView description = text(
                "Bloqueie um domínio extra, além da lista principal. Vale para ele e para subdomínios.",
                12, MUTED, false);
        description.setPadding(0, dp(6), 0, 0);
        description.setLineSpacing(dp(2), 1f);
        customCard.addView(description);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(0, dp(12), 0, 0);
        customCard.addView(inputRow, matchWrap());

        customInput = new EditText(this);
        customInput.setHint("exemplo.com");
        customInput.setHintTextColor(Color.parseColor("#6D5A83"));
        customInput.setTextColor(TEXT);
        customInput.setTextSize(14);
        customInput.setSingleLine(true);
        customInput.setGravity(Gravity.CENTER_VERTICAL);
        customInput.setMinHeight(dp(46));
        customInput.setPadding(dp(12), 0, dp(12), 0);
        customInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        customInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        customInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                customInput.setError(null);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        GradientDrawable inputBackground = new GradientDrawable();
        inputBackground.setColor(Color.parseColor("#100B1A"));
        inputBackground.setCornerRadius(dp(12));
        inputBackground.setStroke(dp(1), BORDER);
        customInput.setBackground(inputBackground);
        inputRow.addView(customInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView addButton = text("Bloquear", 13, Color.parseColor("#160B24"), true);
        addButton.setGravity(Gravity.CENTER);
        addButton.setMinHeight(dp(46));
        addButton.setMinWidth(dp(76));
        addButton.setPadding(dp(12), 0, dp(12), 0);
        addButton.setClickable(true);
        addButton.setFocusable(true);
        addButton.setContentDescription("Bloquear domínio personalizado");
        GradientDrawable buttonBackground = new GradientDrawable();
        buttonBackground.setColor(RED);
        buttonBackground.setCornerRadius(dp(12));
        addButton.setBackground(buttonBackground);
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addParams.setMargins(dp(8), 0, 0, 0);
        inputRow.addView(addButton, addParams);
        addButton.setOnClickListener(v -> addCustomBlock());
        customInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                addCustomBlock();
                return true;
            }
            return false;
        });

        customList = new LinearLayout(this);
        customList.setOrientation(LinearLayout.VERTICAL);
        customList.setPadding(0, dp(6), 0, 0);
        customCard.addView(customList, matchWrap());
        renderCustomBlocks();
    }

    private void addAppsCard(LinearLayout root) {
        LinearLayout appsCard = card(CARD_2);
        LinearLayout.LayoutParams cardParams = matchWrap();
        cardParams.setMargins(0, dp(16), 0, 0);
        root.addView(appsCard, cardParams);

        TextView title = text("APPS NA VPN", 10, ACCENT, true);
        title.setLetterSpacing(0.14f);
        appsCard.addView(title);

        TextView description = text(
                "Marque os apps que devem passar pelo bloqueio. Sem seleção aqui, todos os apps são filtrados.",
                12, MUTED, false);
        description.setPadding(0, dp(6), 0, 0);
        description.setLineSpacing(dp(2), 1f);
        appsCard.addView(description);

        appsSummary = text("", 12, TEXT, false);
        appsSummary.setPadding(0, dp(8), 0, 0);
        appsCard.addView(appsSummary);

        TextView choose = pill("Escolher apps", ACCENT, Color.parseColor("#160B24"));
        choose.setContentDescription("Escolher apps que passam pela VPN");
        choose.setOnClickListener(v -> showAppPicker(false));
        LinearLayout.LayoutParams chooseParams = matchWrap();
        chooseParams.setMargins(0, dp(10), 0, 0);
        appsCard.addView(choose, chooseParams);

        View divider = new View(this);
        divider.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dividerParams.setMargins(0, dp(16), 0, dp(14));
        appsCard.addView(divider, dividerParams);

        TextView exemptTitle = text("APPS FORA DA VPN", 10, ACCENT, true);
        exemptTitle.setLetterSpacing(0.14f);
        appsCard.addView(exemptTitle);

        TextView exemptDescription = text(
                "Apps liberados aqui continuam sem bloqueio e o resto do aparelho não perde a proteção. "
                        + "É o caminho para um app que não funciona com a VPN ligada.",
                12, MUTED, false);
        exemptDescription.setPadding(0, dp(6), 0, 0);
        exemptDescription.setLineSpacing(dp(2), 1f);
        appsCard.addView(exemptDescription);

        exemptSummary = text("", 12, TEXT, false);
        exemptSummary.setPadding(0, dp(8), 0, 0);
        appsCard.addView(exemptSummary);

        TextView exemptChoose = pill("Liberar apps da VPN", Color.parseColor("#2B2038"), TEXT);
        exemptChoose.setContentDescription("Escolher apps que ficam fora da VPN");
        exemptChoose.setOnClickListener(v -> showAppPicker(true));
        LinearLayout.LayoutParams exemptParams = matchWrap();
        exemptParams.setMargins(0, dp(10), 0, 0);
        appsCard.addView(exemptChoose, exemptParams);
        renderAppsSummary();
    }

    private Set<String> loadSelectedApps() {
        return loadPackages(BlockerVpnService.KEY_APPS);
    }

    private Set<String> loadExemptApps() {
        return loadPackages(BlockerVpnService.KEY_APPS_EXEMPT);
    }

    private Set<String> loadPackages(String key) {
        Set<String> stored = prefs.getStringSet(key, Collections.emptySet());
        if (stored == null) stored = Collections.emptySet();
        Set<String> result = new TreeSet<>();
        for (String value : stored) {
            String packageName = validPackage(value);
            if (packageName != null) result.add(packageName);
        }
        return result;
    }

    private String validPackage(String value) {
        if (value == null) return null;
        String packageName = value.trim();
        if (packageName.isEmpty() || packageName.length() > 255) return null;
        if (!packageName.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")) return null;
        return packageName;
    }

    private void renderAppsSummary() {
        int exempt = loadExemptApps().size();
        int count = loadSelectedApps().size();
        if (appsSummary != null) {
            if (count == 0) {
                appsSummary.setText("Todos os apps passam pela VPN.");
            } else {
                appsSummary.setText(count + (count == 1
                        ? " app selecionado. O resto do aparelho fica fora do bloqueio."
                        : " apps selecionados. O resto do aparelho fica fora do bloqueio."));
            }
        }
        if (exemptSummary != null) {
            if (exempt == 0) {
                exemptSummary.setText("Nenhum app liberado. O bloqueio vale para todos.");
            } else {
                exemptSummary.setText(exempt + (exempt == 1
                        ? " app liberado da VPN. O resto continua bloqueado."
                        : " apps liberados da VPN. O resto continua bloqueado."));
            }
        }
    }

    private static final class AppPickerItem {
        final String packageName;
        final String label;
        final Drawable icon;

        AppPickerItem(String packageName, String label, Drawable icon) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
        }
    }

    private void showAppPicker(boolean exempt) {
        if (isFinishing() || isDestroyed()) return;
        Set<String> selectedAtOpen = exempt ? loadExemptApps() : loadSelectedApps();
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(8), dp(18), dp(8));

        TextView hint = text(exempt
                        ? "Marque os apps que ficam fora da VPN. Eles continuam sem bloqueio e o resto do aparelho segue protegido."
                        : "Nenhum app marcado = todos os apps. Marque os apps que devem passar pela VPN.",
                12, MUTED, false);
        hint.setLineSpacing(dp(2), 1f);
        hint.setPadding(0, 0, 0, dp(8));
        content.addView(hint, matchWrap());

        TextView loading = text("Carregando apps...", 13, MUTED, false);
        loading.setPadding(0, dp(8), 0, dp(8));
        content.addView(loading, matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Map<String, CheckBox> boxes = new LinkedHashMap<>();
        Set<String> displayedPackages = new HashSet<>();
        boolean[] loaded = {false};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(exempt ? "Apps fora da VPN" : "Apps na VPN")
                .setView(scroll)
                .setPositiveButton("Salvar", null)
                .setNegativeButton("Cancelar", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    if (!loaded[0]) {
                        Toast.makeText(this, "Aguarde os apps carregarem.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    // Preserva seleções que não aparecem no seletor (sem tela
                    // inicial, removidas temporariamente ou ocultas pela ROM).
                    Set<String> chosen = new TreeSet<>(selectedAtOpen);
                    chosen.removeAll(displayedPackages);
                    for (Map.Entry<String, CheckBox> entry : boxes.entrySet()) {
                        if (entry.getValue().isChecked()) chosen.add(entry.getKey());
                    }
                    dialog.dismiss();
                    if (exempt) {
                        saveExemptApps(chosen);
                    } else {
                        saveSelectedApps(chosen);
                    }
                }));
        showTrackedDialog(dialog);

        new Thread(() -> {
            List<AppPickerItem> apps = new ArrayList<>();
            try {
                PackageManager pm = getPackageManager();
                Intent launcherIntent = new Intent(Intent.ACTION_MAIN);
                launcherIntent.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> resolved = pm.queryIntentActivities(launcherIntent, 0);
                Map<String, ResolveInfo> unique = new LinkedHashMap<>();
                if (resolved != null) {
                    for (ResolveInfo info : resolved) {
                        if (info == null || info.activityInfo == null) continue;
                        String packageName = info.activityInfo.packageName;
                        if (packageName != null && !getPackageName().equals(packageName)
                                && !unique.containsKey(packageName)) {
                            unique.put(packageName, info);
                        }
                    }
                }
                for (ResolveInfo info : unique.values()) {
                    String packageName = info.activityInfo.packageName;
                    String label;
                    Drawable icon = null;
                    try {
                        CharSequence loadedLabel = info.loadLabel(pm);
                        label = loadedLabel == null ? packageName : String.valueOf(loadedLabel);
                    } catch (Exception ignored) {
                        label = packageName;
                    }
                    try {
                        icon = info.loadIcon(pm);
                    } catch (Exception ignored) {
                    }
                    apps.add(new AppPickerItem(packageName, label, icon));
                }
                Collections.sort(apps, (left, right) -> {
                    int byName = String.CASE_INSENSITIVE_ORDER.compare(left.label, right.label);
                    return byName != 0 ? byName : left.packageName.compareTo(right.packageName);
                });
            } catch (Exception ignored) {
                apps.clear();
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
                content.removeView(loading);
                loaded[0] = true;
                if (apps.isEmpty()) {
                    TextView empty = text("Nenhum app com tela inicial encontrado.", 13, MUTED, false);
                    empty.setPadding(0, dp(8), 0, dp(8));
                    content.addView(empty, matchWrap());
                    return;
                }
                for (AppPickerItem item : apps) {
                    displayedPackages.add(item.packageName);
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, dp(5), 0, dp(5));
                    row.setMinimumHeight(dp(48));
                    row.setClickable(true);
                    row.setFocusable(true);
                    row.setContentDescription(item.label);

                    ImageView icon = new ImageView(this);
                    if (item.icon != null) icon.setImageDrawable(item.icon);
                    icon.setContentDescription(null);
                    LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(34), dp(34));
                    iconParams.setMargins(0, 0, dp(10), 0);
                    row.addView(icon, iconParams);

                    CheckBox box = new CheckBox(this);
                    box.setText(item.label);
                    box.setTextColor(TEXT);
                    box.setTextSize(14);
                    box.setMinHeight(dp(48));
                    box.setChecked(selectedAtOpen.contains(item.packageName));
                    box.setTag(item.packageName);
                    box.setContentDescription(item.label + ", " + item.packageName);
                    row.addView(box, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    row.setOnClickListener(v -> box.toggle());
                    boxes.put(item.packageName, box);
                    content.addView(row, matchWrap());
                }
            });
        }, "snoop-app-picker").start();
    }

    private void saveSelectedApps(Set<String> packages) {
        Set<String> previous = loadSelectedApps();
        Set<String> copy = cleanPackages(packages);
        // O Android nao aceita addAllowedApplication e addDisallowedApplication na
        // mesma VPN. A ultima lista escolhida vale e a outra e limpa aqui.
        boolean clearedExempt = !copy.isEmpty() && !loadExemptApps().isEmpty();
        if (clearedExempt) {
            prefs.edit().putStringSet(BlockerVpnService.KEY_APPS_EXEMPT,
                    new HashSet<String>()).apply();
            BlockerVpnService.setExemptApps(new TreeSet<String>());
        }
        prefs.edit().putStringSet(BlockerVpnService.KEY_APPS, new HashSet<>(copy)).apply();
        BlockerVpnService.setSelectedApps(copy);
        renderAppsSummary();
        Toast.makeText(this, copy.isEmpty()
                ? "Todos os apps passam pela VPN."
                : copy.size() + (copy.size() == 1 ? " app na VPN." : " apps na VPN."),
                Toast.LENGTH_SHORT).show();
        if (clearedExempt) {
            Toast.makeText(this, "A lista de apps fora da VPN foi limpa: as duas não podem valer juntas.",
                    Toast.LENGTH_LONG).show();
        }
        if ((!copy.equals(previous) || clearedExempt)
                && (BlockerVpnService.isRunning() || BlockerVpnService.isStarting())) {
            restartVpnForApps();
        }
    }

    private void saveExemptApps(Set<String> packages) {
        Set<String> previous = loadExemptApps();
        Set<String> copy = cleanPackages(packages);
        boolean clearedAllowed = !copy.isEmpty() && !loadSelectedApps().isEmpty();
        if (clearedAllowed) {
            prefs.edit().putStringSet(BlockerVpnService.KEY_APPS, new HashSet<String>()).apply();
            BlockerVpnService.setSelectedApps(new TreeSet<String>());
        }
        prefs.edit().putStringSet(BlockerVpnService.KEY_APPS_EXEMPT, new HashSet<>(copy)).apply();
        BlockerVpnService.setExemptApps(copy);
        renderAppsSummary();
        Toast.makeText(this, copy.isEmpty()
                ? "Nenhum app liberado: o bloqueio vale para todos."
                : copy.size() + (copy.size() == 1
                        ? " app fora da VPN. O resto continua bloqueado."
                        : " apps fora da VPN. O resto continua bloqueado."),
                Toast.LENGTH_SHORT).show();
        if (clearedAllowed) {
            Toast.makeText(this, "A lista de apps na VPN foi limpa: as duas não podem valer juntas.",
                    Toast.LENGTH_LONG).show();
        }
        if ((!copy.equals(previous) || clearedAllowed)
                && (BlockerVpnService.isRunning() || BlockerVpnService.isStarting())) {
            restartVpnForApps();
        }
    }

    private Set<String> cleanPackages(Set<String> packages) {
        Set<String> copy = new TreeSet<>();
        if (packages == null) return copy;
        for (String value : packages) {
            String packageName = validPackage(value);
            if (packageName != null && !getPackageName().equals(packageName)) copy.add(packageName);
        }
        return copy;
    }

    private void restartVpnForApps() {
        restartingVpn = true;
        pendingStart = true;
        if (statusText != null) {
            statusText.setText("Reiniciando...");
            statusText.setTextColor(ACCENT);
            setStatusDot(ACCENT);
            if (statusDetail != null) {
                statusDetail.setText("Aplicando a seleção de apps na VPN.");
            }
        }
        // O reinicio acontece dentro do servico (ACTION_RESTART) e nao como
        // STOP seguido de START: parar por fora e religar 900 ms depois deixava
        // a VPN desligada quando o start chegava antes do servico terminar de sair.
        Intent intent = new Intent(this, BlockerVpnService.class);
        intent.setAction(BlockerVpnService.ACTION_RESTART);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            restartingVpn = false;
            pendingStart = false;
            Toast.makeText(this, "Não foi possível reiniciar a VPN: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
            refresh();
            return;
        }
        handler.removeCallbacks(restartVpnTask);
        handler.postDelayed(restartVpnTask, 12000);
    }

    /** Rede de seguranca: se a VPN nao voltou em 12 s, pede o start normal. */
    private final Runnable restartVpnTask = this::restartVpnTimeout;

    private void restartVpnTimeout() {
        if (isFinishing() || isDestroyed() || !restartingVpn) return;
        if (BlockerVpnService.isStarting()) {
            handler.postDelayed(restartVpnTask, 3000);
            refresh();
            return;
        }
        restartingVpn = false;
        if (BlockerVpnService.isRunning() || startingVpnRecently()) {
            refresh();
            return;
        }
        pendingStart = false;
        requestVpn();
    }

    /** true enquanto um start foi pedido e a VPN ainda pode subir sozinha. */
    private boolean startingVpnRecently() {
        return BlockerVpnService.isStarting() || BlockerVpnService.lastError() == null;
    }

    private Set<String> loadCustomBlocks() {
        Set<String> stored = prefs.getStringSet(BlockerVpnService.KEY_CUSTOM_BLOCKS, Collections.emptySet());
        if (stored == null) stored = Collections.emptySet();
        return new TreeSet<>(stored);
    }

    private void addCustomBlock() {
        String domain = normalizeDomain(customInput.getText().toString());
        if (domain == null) {
            customInput.setError("Domínio inválido. Use algo como exemplo.com.");
            return;
        }
        if (isCoveredBy(loadWhitelist(), domain)) {
            customInput.setError("Esse domínio está nas exceções. Remova a exceção primeiro.");
            return;
        }
        Set<String> domains = loadCustomBlocks();
        if (!domains.add(domain)) {
            Toast.makeText(this, "Esse domínio já está bloqueado manualmente.", Toast.LENGTH_SHORT).show();
            return;
        }
        saveCustomBlocks(domains);
        customInput.setText("");
        customInput.setError(null);
        customInput.clearFocus();
        hideKeyboard();
        Toast.makeText(this, "Bloqueio adicionado: " + domain, Toast.LENGTH_SHORT).show();
    }

    private void removeCustomBlock(String domain) {
        Set<String> domains = loadCustomBlocks();
        if (domains.remove(domain)) {
            saveCustomBlocks(domains);
            Toast.makeText(this, "Bloqueio removido: " + domain, Toast.LENGTH_SHORT).show();
        }
    }

    private void saveCustomBlocks(Set<String> domains) {
        Set<String> copy = new TreeSet<>(domains);
        prefs.edit().putStringSet(BlockerVpnService.KEY_CUSTOM_BLOCKS, new HashSet<>(copy)).apply();
        BlockerVpnService.setCustomBlocks(copy);
        renderCustomBlocks();
    }

    private void renderCustomBlocks() {
        if (customList == null) return;
        if (customInput != null) customInput.setError(null);
        Set<String> domains = loadCustomBlocks();
        customTitle.setText(domains.isEmpty()
                ? "BLOQUEIOS PERSONALIZADOS"
                : "BLOQUEIOS PERSONALIZADOS (" + domains.size() + ")");
        customList.removeAllViews();
        if (domains.isEmpty()) {
            TextView empty = text(
                    "Nenhum bloqueio personalizado. A lista principal continua ativa.",
                    12, MUTED, false);
            empty.setPadding(0, dp(8), 0, 0);
            customList.addView(empty);
            return;
        }
        for (String domain : domains) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(3), 0, dp(3));

            TextView name = text(domain, 14, TEXT, false);
            name.setPadding(0, dp(5), dp(8), dp(5));
            row.addView(name, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView remove = text("Remover", 12, ACCENT, true);
            remove.setPaintFlags(remove.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            remove.setPadding(dp(8), dp(7), dp(8), dp(7));
            remove.setMinHeight(dp(48));
            remove.setGravity(Gravity.CENTER_VERTICAL);
            remove.setClickable(true);
            remove.setFocusable(true);
            remove.setContentDescription("Remover " + domain);
            remove.setOnClickListener(v -> removeCustomBlock(domain));
            row.addView(remove);

            customList.addView(row, matchWrap());
        }
    }

    private boolean isCoveredBy(Set<String> domains, String host) {
        String current = host;
        while (current != null && !current.isEmpty()) {
            if (domains.contains(current)) return true;
            int dot = current.indexOf('.');
            if (dot < 0) break;
            current = current.substring(dot + 1);
        }
        return false;
    }

    private void addHistoryCard(LinearLayout root) {
        LinearLayout historyCard = card(CARD_2);
        LinearLayout.LayoutParams cardParams = matchWrap();
        cardParams.setMargins(0, dp(16), 0, 0);
        root.addView(historyCard, cardParams);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        historyCard.addView(header, matchWrap());

        historyTitle = text("ÚLTIMAS CONSULTAS", 10, ACCENT, true);
        historyTitle.setLetterSpacing(0.14f);
        header.addView(historyTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView clear = text("Limpar", 12, ACCENT, true);
        clear.setPaintFlags(clear.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
        clear.setPadding(dp(12), dp(2), dp(12), dp(2));
        clear.setMinHeight(dp(48));
        clear.setGravity(Gravity.CENTER_VERTICAL);
        clear.setClickable(true);
        clear.setFocusable(true);
        clear.setContentDescription("Limpar histórico de consultas");
        clear.setOnClickListener(v -> {
            BlockerVpnService.clearBlockedHistory();
            BlockerVpnService.clearAllowedHistory();
            historySignature = "";
            renderHistory();
        refreshDiagnostics();
            Toast.makeText(this, "Histórico limpo.", Toast.LENGTH_SHORT).show();
        });
        header.addView(clear);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(0, dp(10), 0, 0);
        historyBlockedTab = historyTab("Bloqueadas", false);
        historyAllowedTab = historyTab("Liberadas", true);
        LinearLayout.LayoutParams tabParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tabParams.setMargins(0, 0, dp(8), 0);
        tabs.addView(historyBlockedTab, tabParams);
        tabs.addView(historyAllowedTab);
        historyCard.addView(tabs, matchWrap());

        TextView description = text(
                "Na aba Liberadas, toque em Bloquear no domínio do anúncio. Fica só na memória do aparelho.",
                12, MUTED, false);
        description.setPadding(0, dp(8), 0, 0);
        description.setLineSpacing(dp(2), 1f);
        historyCard.addView(description);

        historyList = new LinearLayout(this);
        historyList.setOrientation(LinearLayout.VERTICAL);
        historyList.setPadding(0, dp(6), 0, 0);
        historyCard.addView(historyList, matchWrap());
        refreshHistoryTabs();
        renderHistory();
        refreshDiagnostics();
    }

    private TextView historyTab(String label, boolean allowed) {
        TextView tab = text(label, 12, MUTED, true);
        tab.setGravity(Gravity.CENTER);
        tab.setPadding(dp(16), dp(8), dp(16), dp(8));
        tab.setMinHeight(dp(48));
        tab.setClickable(true);
        tab.setFocusable(true);
        tab.setContentDescription("Mostrar consultas " + label.toLowerCase(Locale.ROOT));
        tab.setOnClickListener(v -> {
            if (historyFilterAllowed == allowed) return;
            historyFilterAllowed = allowed;
            historySignature = "";
            refreshHistoryTabs();
            renderHistory();
        refreshDiagnostics();
        });
        return tab;
    }

    private void refreshHistoryTabs() {
        if (historyBlockedTab != null) styleHistoryTab(historyBlockedTab, !historyFilterAllowed);
        if (historyAllowedTab != null) styleHistoryTab(historyAllowedTab, historyFilterAllowed);
    }

    private void styleHistoryTab(TextView tab, boolean selected) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(20));
        if (selected) {
            shape.setColor(Color.parseColor("#2DB57BFF"));
            shape.setStroke(dp(1), Color.parseColor("#8CB57BFF"));
            tab.setTextColor(ACCENT);
        } else {
            shape.setColor(Color.parseColor("#0AFFFFFF"));
            shape.setStroke(dp(1), Color.parseColor("#1FFFFFFF"));
            tab.setTextColor(MUTED);
        }
        tab.setBackground(shape);
    }

    private void renderHistory() {
        if (historyList == null) return;
        Map<String, Integer> history = historyFilterAllowed
                ? BlockerVpnService.allowedHistorySnapshot()
                : BlockerVpnService.blockedHistorySnapshot();
        String signature = historyFilterAllowed + "|" + history;
        if (signature.equals(historySignature)) return;
        historySignature = signature;

        historyTitle.setText(history.isEmpty()
                ? "ÚLTIMAS CONSULTAS"
                : "ÚLTIMAS CONSULTAS (" + history.size() + ")");
        refreshHistoryTabs();
        historyList.removeAllViews();

        if (history.isEmpty()) {
            TextView empty = text(historyFilterAllowed
                    ? "Nenhuma consulta liberada ainda. Use o aparelho com a proteção ligada."
                    : "Nenhum domínio bloqueado ainda.", 12, MUTED, false);
            empty.setPadding(0, dp(8), 0, 0);
            historyList.addView(empty);
            return;
        }

        List<Map.Entry<String, Integer>> entries = new ArrayList<>(history.entrySet());
        Collections.reverse(entries);
        int shown = Math.min(8, entries.size());
        for (int i = 0; i < shown; i++) {
            Map.Entry<String, Integer> entry = entries.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));

            TextView name = text(entry.getKey(), 13, TEXT, false);
            name.setPadding(0, dp(3), dp(8), dp(3));
            row.addView(name, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (historyFilterAllowed) {
                String host = entry.getKey();
                TextView block = text("Bloquear", 12, ACCENT, true);
                block.setPaintFlags(block.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
                block.setPadding(dp(10), dp(3), dp(10), dp(3));
                block.setMinHeight(dp(48));
                block.setGravity(Gravity.CENTER_VERTICAL);
                block.setClickable(true);
                block.setFocusable(true);
                block.setContentDescription("Bloquear " + host);
                block.setOnClickListener(v -> confirmBlockDomain(host));
                row.addView(block);
            }

            TextView count = text(entry.getValue() + "x", 12, MUTED, true);
            count.setPadding(dp(8), dp(3), 0, dp(3));
            row.addView(count);
            historyList.addView(row, matchWrap());
        }
        if (entries.size() > shown) {
            TextView more = text("+" + (entries.size() - shown) + " domínios anteriores", 11, MUTED, false);
            more.setPadding(0, dp(6), 0, 0);
            historyList.addView(more);
        }
    }

    private void confirmBlockDomain(String host) {
        if (isCoveredBy(loadWhitelist(), host)) {
            Toast.makeText(this, "Esse domínio está nas exceções. Remova a exceção primeiro.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        String parent = parentDomain(host);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Bloquear este domínio?")
                .setMessage(host + "\n\nBloquear o host exato é o mais seguro. "
                        + "Se o anúncio continuar, bloqueie também o domínio pai, "
                        + "sabendo que ele pode servir outros serviços do mesmo site.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Bloquear host", (dialog, which) -> blockDomain(host));
        if (parent != null) {
            builder.setNeutralButton("Pai: " + parent, (dialog, which) -> blockDomain(parent));
        }
        showTrackedDialog(builder.create());
    }

    private void blockDomain(String domain) {
        if (isCoveredBy(loadWhitelist(), domain)) {
            Toast.makeText(this, domain + " está nas exceções. Remova a exceção primeiro.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Set<String> domains = loadCustomBlocks();
        if (!domains.add(domain)) {
            Toast.makeText(this, "Já está bloqueado: " + domain, Toast.LENGTH_SHORT).show();
            return;
        }
        saveCustomBlocks(domains);
        historySignature = "";
        renderHistory();
        refreshDiagnostics();
        Toast.makeText(this, "Bloqueado: " + domain, Toast.LENGTH_SHORT).show();
    }

    private String parentDomain(String host) {
        if (host == null) return null;
        String[] labels = host.split("\\.");
        if (labels.length < 3) return null;
        String lastTwo = labels[labels.length - 2] + "." + labels[labels.length - 1];
        int keep = SECOND_LEVEL.contains(lastTwo) ? 3 : 2;
        if (labels.length <= keep) return null;
        StringBuilder parent = new StringBuilder();
        for (int i = labels.length - keep; i < labels.length; i++) {
            if (parent.length() > 0) parent.append('.');
            parent.append(labels[i]);
        }
        return parent.toString();
    }

    private static final Set<String> SECOND_LEVEL = buildSecondLevel();

    private static Set<String> buildSecondLevel() {
        Set<String> suffixes = new HashSet<>();
        String[] values = {"com.br", "net.br", "org.br", "co.uk", "org.uk", "com.au",
                "co.jp", "com.mx", "com.ar", "co.in", "com.pt"};
        for (String value : values) suffixes.add(value);
        return suffixes;
    }

    private Set<String> loadWhitelist() {
        Set<String> stored = prefs.getStringSet(BlockerVpnService.KEY_WHITELIST, Collections.emptySet());
        if (stored == null) stored = Collections.emptySet();
        return new TreeSet<>(stored);
    }

    private void addWhitelist() {
        String domain = normalizeDomain(whitelistInput.getText().toString());
        if (domain == null) {
            whitelistInput.setError("Domínio inválido. Use algo como exemplo.com.");
            return;
        }
        if (isCoveredBy(loadCustomBlocks(), domain)) {
            whitelistInput.setError("Esse domínio está bloqueado manualmente. Remova o bloqueio primeiro.");
            return;
        }
        Set<String> domains = loadWhitelist();
        if (!domains.add(domain)) {
            Toast.makeText(this, "Esse domínio já está liberado.", Toast.LENGTH_SHORT).show();
            return;
        }
        saveWhitelist(domains);
        whitelistInput.setText("");
        whitelistInput.setError(null);
        whitelistInput.clearFocus();
        hideKeyboard();
        Toast.makeText(this, "Exceção adicionada: " + domain, Toast.LENGTH_SHORT).show();
    }

    private void removeWhitelist(String domain) {
        Set<String> domains = loadWhitelist();
        if (domains.remove(domain)) {
            saveWhitelist(domains);
            Toast.makeText(this, "Exceção removida: " + domain, Toast.LENGTH_SHORT).show();
        }
    }

    private void saveWhitelist(Set<String> domains) {
        Set<String> copy = new TreeSet<>(domains);
        prefs.edit().putStringSet(BlockerVpnService.KEY_WHITELIST, new HashSet<>(copy)).apply();
        BlockerVpnService.setWhitelist(copy);
        renderWhitelist();
    }

    private void renderWhitelist() {
        if (whitelistList == null) return;
        if (whitelistInput != null) whitelistInput.setError(null);
        Set<String> domains = loadWhitelist();
        whitelistTitle.setText(domains.isEmpty() ? "EXCEÇÕES" : "EXCEÇÕES (" + domains.size() + ")");
        whitelistList.removeAllViews();
        if (domains.isEmpty()) {
            TextView empty = text(
                    "Nenhuma exceção. Domínios bloqueados continuam bloqueados.",
                    12, MUTED, false);
            empty.setPadding(0, dp(8), 0, 0);
            whitelistList.addView(empty);
            return;
        }
        for (String domain : domains) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(3), 0, dp(3));

            TextView name = text(domain, 14, TEXT, false);
            name.setPadding(0, dp(5), dp(8), dp(5));
            row.addView(name, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView remove = text("Remover", 12, ACCENT, true);
            remove.setPaintFlags(remove.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
            remove.setPadding(dp(8), dp(7), dp(8), dp(7));
            remove.setMinHeight(dp(48));
            remove.setGravity(Gravity.CENTER_VERTICAL);
            remove.setClickable(true);
            remove.setFocusable(true);
            remove.setContentDescription("Remover " + domain);
            remove.setOnClickListener(v -> removeWhitelist(domain));
            row.addView(remove);

            whitelistList.addView(row, matchWrap());
        }
    }

    private TextView diagnosticLine(LinearLayout card) {
        TextView line = text("", 12, TEXT, false);
        line.setPadding(0, dp(7), 0, 0);
        line.setLineSpacing(dp(2), 1f);
        card.addView(line);
        return line;
    }

    private void setDiagnostic(TextView view, String label, String value, int color) {
        String next = label + ": " + value;
        if (!next.contentEquals(view.getText())) view.setText(next);
        view.setTextColor(color);
    }

    private void addDiagnosticsCard(LinearLayout root) {
        LinearLayout diagCard = card(CARD_2);
        LinearLayout.LayoutParams cardParams = matchWrap();
        cardParams.setMargins(0, dp(16), 0, 0);
        root.addView(diagCard, cardParams);

        TextView title = text("DIAGNÓSTICO", 10, ACCENT, true);
        title.setLetterSpacing(0.14f);
        diagCard.addView(title);

        TextView description = text(
                "Estes números mostram se o DNS do aparelho está passando mesmo pelo bloqueador. "
                        + "Com a proteção ligada, as consultas recebidas precisam subir quando você navega.",
                12, MUTED, false);
        description.setPadding(0, dp(6), 0, 0);
        description.setLineSpacing(dp(2), 1f);
        diagCard.addView(description);

        Switch reinforcedSwitch = new Switch(this);
        reinforcedSwitch.setText("DNS reforçado");
        reinforcedSwitch.setTextColor(TEXT);
        reinforcedSwitch.setTextSize(14);
        reinforcedSwitch.setPadding(0, dp(12), 0, 0);
        ColorStateList reinforcedThumb = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                new int[]{ACCENT, Color.parseColor("#6D5A83")});
        ColorStateList reinforcedTrack = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                new int[]{Color.parseColor("#5B3C86"), Color.parseColor("#2B2038")});
        reinforcedSwitch.setThumbTintList(reinforcedThumb);
        reinforcedSwitch.setTrackTintList(reinforcedTrack);
        reinforcedSwitch.setChecked(prefs.getBoolean(
                BlockerVpnService.KEY_REINFORCED_DNS, true));
        reinforcedSwitch.setContentDescription(
                "Enviar consultas liberadas pela lista local a um resolvedor público de filtragem");
        diagCard.addView(reinforcedSwitch);

        TextView reinforcedHint = text(
                "Ligado: o que a lista local libera vai a um resolvedor público de filtragem, com "
                        + "fallback para o DNS da rede se ele falhar. Desligado: usa só "
                        + "o DNS da rede e as reservas públicas.",
                11, MUTED, false);
        reinforcedHint.setPadding(0, dp(6), 0, 0);
        reinforcedHint.setLineSpacing(dp(2), 1f);
        diagCard.addView(reinforcedHint);

        reinforcedSwitch.setMinHeight(dp(48));
        reinforcedSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            prefs.edit().putBoolean(BlockerVpnService.KEY_REINFORCED_DNS, checked).apply();
            if (BlockerVpnService.isRunning() || BlockerVpnService.isStarting()) {
                try {
                    startService(new Intent(this, BlockerVpnService.class)
                            .setAction(BlockerVpnService.ACTION_REFRESH_UPSTREAM));
                } catch (Exception ignored) {
                    Toast.makeText(this, "A opção foi salva e valerá na próxima ativação.",
                            Toast.LENGTH_LONG).show();
                }
                reinforcedSwitch.postDelayed(() -> {
                    if (!isFinishing() && !isDestroyed()) refreshDiagnostics();
                }, 350);
            }
            Toast.makeText(this, checked
                    ? "DNS reforçado ligado: consultas liberadas vão ao resolvedor de filtragem."
                    : "DNS reforçado desligado: usando o DNS da rede.",
                    Toast.LENGTH_SHORT).show();
        });

        diagnosticsQueries = diagnosticLine(diagCard);
        diagnosticsUpstream = diagnosticLine(diagCard);
        diagnosticsPrivateDns = diagnosticLine(diagCard);
        diagnosticsApps = diagnosticLine(diagCard);
        diagnosticsBlockTest = diagnosticLine(diagCard);

        blockTestAction = pill("TESTAR BLOQUEIO AGORA", Color.parseColor("#2B2038"), TEXT);
        blockTestAction.setContentDescription("Testar se um domínio de anúncio está bloqueado neste aparelho");
        blockTestAction.setOnClickListener(v -> runBlockTest());
        LinearLayout.LayoutParams blockTestParams = matchWrap();
        blockTestParams.setMargins(0, dp(12), 0, 0);
        diagCard.addView(blockTestAction, blockTestParams);

        privateDnsAction = pill("ABRIR AJUSTES DE DNS PRIVADO", Color.parseColor("#2B2038"), TEXT);
        privateDnsAction.setContentDescription("Abrir as configurações de DNS privado do Android");
        privateDnsAction.setOnClickListener(v -> openPrivateDnsSettings());
        LinearLayout.LayoutParams privateDnsParams = matchWrap();
        privateDnsParams.setMargins(0, dp(12), 0, 0);
        diagCard.addView(privateDnsAction, privateDnsParams);

        appsFilterAction = pill("FILTRAR TODOS OS APPS", Color.parseColor("#2B2038"), TEXT);
        appsFilterAction.setContentDescription("Voltar a passar o DNS de todos os aplicativos pelo bloqueador");
        appsFilterAction.setOnClickListener(v -> filterAllApps());
        LinearLayout.LayoutParams appsParams = matchWrap();
        appsParams.setMargins(0, dp(8), 0, 0);
        diagCard.addView(appsFilterAction, appsParams);

        TextView hint = text(
                "Se as consultas ficarem em 0 com a proteção ligada, o aparelho resolve nomes por fora do "
                        + "bloqueador: DNS privado ligado, DNS seguro do Chrome ou outro app de VPN. "
                        + "Enquanto isso, nenhum anúncio é bloqueado.",
                11, MUTED, false);
        hint.setPadding(0, dp(10), 0, 0);
        hint.setLineSpacing(dp(2), 1f);
        diagCard.addView(hint);

        refreshDiagnostics();
    }

    private void refreshDiagnostics() {
        if (diagnosticsQueries == null || isFinishing() || isDestroyed()) return;
        NumberFormat format = NumberFormat.getIntegerInstance(new Locale("pt", "BR"));
        boolean running = BlockerVpnService.isRunning();
        long received = BlockerVpnService.totalQueries();
        String queries = running
                ? format.format(received) + " recebidas · " + format.format(BlockerVpnService.blockedCount()) + " bloqueadas"
                : "proteção desligada";
        setDiagnostic(diagnosticsQueries, "Consultas DNS", queries,
                running && received == 0 ? Color.parseColor("#FFD7B0") : TEXT);
        String upstream = BlockerVpnService.upstreamLabel();
        setDiagnostic(diagnosticsUpstream, "DNS upstream", upstream == null ? "aguardando" : upstream, TEXT);
        String mode = privateDnsMode();
        setDiagnostic(diagnosticsPrivateDns, "DNS privado", privateDnsState(mode),
                "hostname".equals(mode) ? Color.parseColor("#FFD7B0") : TEXT);
        privateDnsAction.setVisibility("hostname".equals(mode) ? View.VISIBLE : View.GONE);
        int appCount = BlockerVpnService.selectedApps().size();
        int exemptCount = BlockerVpnService.exemptApps().size();
        String appsValue;
        if (exemptCount == 0) {
            appsValue = appCount == 0 ? "todos" : appCount + " app(s)";
        } else {
            appsValue = appCount == 0
                    ? "todos, menos " + exemptCount + " liberado(s)"
                    : appCount + " app(s), com exceções";
        }
        setDiagnostic(diagnosticsApps, "Apps filtrados", appsValue, TEXT);
        appsFilterAction.setVisibility(appCount == 0 && exemptCount == 0 ? View.GONE : View.VISIBLE);
    }

    private void runBlockTest() {
        if (blockTestAction == null || diagnosticsBlockTest == null) return;
        if (!BlockerVpnService.isRunning()) {
            setDiagnostic(diagnosticsBlockTest, "Teste de bloqueio",
                    "proteção desligada: ligue a VPN para testar", Color.parseColor("#FFD7B0"));
            return;
        }
        // Com a lista "APPS NA VPN" preenchida, o proprio Snoop fica fora do tunel
        // e o teste resolveria o dominio de anuncio por fora, acusando falso
        // negativo. Nesse caso o teste so vale para os apps marcados.
        if (BlockerVpnService.exemptApps().contains(getPackageName())
                || loadExemptApps().contains(getPackageName())) {
            setDiagnostic(diagnosticsBlockTest, "Teste de bloqueio",
                    "este app está fora da VPN: o teste só vale nos apps filtrados",
                    Color.parseColor("#FFD7B0"));
            return;
        }
        if (!BlockerVpnService.selectedApps().isEmpty()
                && !BlockerVpnService.selectedApps().contains(getPackageName())) {
            setDiagnostic(diagnosticsBlockTest, "Teste de bloqueio",
                    "filtro de apps ativo: o teste só vale dentro dos apps marcados",
                    Color.parseColor("#FFD7B0"));
            return;
        }
        blockTestAction.setText("TESTANDO...");
        blockTestAction.setEnabled(false);
        Thread thread = new Thread(() -> {
            boolean adBlocked;
            try {
                // Domínio de anúncio real: só resolve se o DNS estiver passando por fora da VPN.
                InetAddress.getAllByName("pagead2.googlesyndication.com");
                adBlocked = false;
            } catch (UnknownHostException blocked) {
                adBlocked = true;
            } catch (Exception error) {
                adBlocked = false;
            }
            boolean internetOk = isInternetValidated();
            boolean finalAdBlocked = adBlocked;
            runOnUiThread(() -> showBlockTestResult(finalAdBlocked, internetOk));
        }, "snoop-block-test");
        thread.start();
    }

    private boolean isInternetValidated() {
        try {
            ConnectivityManager manager = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (manager == null) return false;
            Network network = manager.getActiveNetwork();
            NetworkCapabilities capabilities = network == null ? null : manager.getNetworkCapabilities(network);
            return capabilities != null
                    && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Exception error) {
            return false;
        }
    }

    private void showBlockTestResult(boolean adBlocked, boolean internetOk) {
        if (blockTestAction == null || diagnosticsBlockTest == null
                || isFinishing() || isDestroyed()) return;
        blockTestAction.setText("TESTAR BLOQUEIO AGORA");
        blockTestAction.setEnabled(true);
        if (adBlocked && internetOk) {
            setDiagnostic(diagnosticsBlockTest, "Teste de bloqueio",
                    "anúncios bloqueados · internet ok", GREEN);
        } else if (adBlocked) {
            setDiagnostic(diagnosticsBlockTest, "Teste de bloqueio",
                    "bloqueando, mas sem internet agora", Color.parseColor("#FFD7B0"));
        } else if (internetOk) {
            setDiagnostic(diagnosticsBlockTest, "Teste de bloqueio",
                    "NÃO bloqueado: o DNS está passando por fora da VPN", RED);
        } else {
            setDiagnostic(diagnosticsBlockTest, "Teste de bloqueio",
                    "sem resposta: proteção desligada ou sem internet", Color.parseColor("#FFD7B0"));
        }
    }

    private String privateDnsMode() {
        if (Build.VERSION.SDK_INT < 28) return "off";
        try {
            String mode = Settings.Global.getString(getContentResolver(), "private_dns_mode");
            return mode == null ? "off" : mode;
        } catch (Exception e) {
            return "off";
        }
    }

    private String privateDnsState(String mode) {
        if (Build.VERSION.SDK_INT < 28) return "sem suporte neste Android";
        if ("off".equals(mode)) return "desligado";
        if ("opportunistic".equals(mode)) return "automático";
        if ("hostname".equals(mode)) {
            try {
                String host = Settings.Global.getString(getContentResolver(), "private_dns_specifier");
                return host == null || host.isEmpty() ? "nome do provedor" : host;
            } catch (Exception e) {
                return "nome do provedor";
            }
        }
        return mode;
    }

    private void openPrivateDnsSettings() {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                startActivity(new Intent("android.settings.PRIVATE_DNS_SETTINGS"));
            } else {
                startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            }
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
            } catch (Exception ignored) {
                Toast.makeText(this, "Abra Configurações > Rede > DNS privado.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void filterAllApps() {
        Set<String> empty = new TreeSet<>();
        prefs.edit()
                .putStringSet(BlockerVpnService.KEY_APPS, new HashSet<String>())
                .putStringSet(BlockerVpnService.KEY_APPS_EXEMPT, new HashSet<String>())
                .apply();
        BlockerVpnService.setSelectedApps(empty);
        BlockerVpnService.setExemptApps(empty);
        renderAppsSummary();
        refreshDiagnostics();
        if (BlockerVpnService.isRunning() || BlockerVpnService.isStarting()) {
            restartVpnForApps();
            Toast.makeText(this, "Filtro removido: o DNS de todos os apps passa pelo bloqueador.", Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, "Filtro removido: todos os apps serão bloqueados.", Toast.LENGTH_LONG).show();
        }
    }

    private void addBatteryCard(LinearLayout root) {
        LinearLayout batteryCard = card(CARD_2);
        LinearLayout.LayoutParams cardParams = matchWrap();
        cardParams.setMargins(0, dp(16), 0, 0);
        root.addView(batteryCard, cardParams);

        TextView title = text("BATERIA E SEGUNDO PLANO", 10, ACCENT, true);
        title.setLetterSpacing(0.14f);
        batteryCard.addView(title);

        TextView description = text(
                "Sem essa liberação, o Android pode encerrar a VPN em segundo plano e impedir que ela volte "
                        + "sozinha depois de reiniciar.",
                12, MUTED, false);
        description.setPadding(0, dp(6), 0, 0);
        description.setLineSpacing(dp(2), 1f);
        batteryCard.addView(description);

        batteryStatusText = text("", 12, MUTED, true);
        batteryStatusText.setPadding(0, dp(10), 0, 0);
        batteryCard.addView(batteryStatusText);

        batteryActionButton = pill("PERMITIR", ACCENT, Color.parseColor("#160B24"));
        batteryActionButton.setContentDescription("Permitir que o Snoop Blocker ignore a otimização de bateria");
        batteryActionButton.setOnClickListener(v -> {
            if (isIgnoringBatteryOptimizations()) {
                openBatteryOptimizationSettings();
            } else {
                requestBatteryExemption();
            }
        });
        LinearLayout.LayoutParams actionParams = matchWrap();
        actionParams.setMargins(0, dp(12), 0, 0);
        batteryCard.addView(batteryActionButton, actionParams);

        TextView hint = text("O Android pode pedir uma confirmação. Você pode reverter depois nas configurações do aparelho.",
                11, MUTED, false);
        hint.setPadding(0, dp(8), 0, 0);
        batteryCard.addView(hint);

        refreshBatteryCard();
    }

    private void refreshBatteryCard() {
        if (batteryStatusText == null || batteryActionButton == null) return;
        boolean ignoring = isIgnoringBatteryOptimizations();
        String status = ignoring
                ? "Sem restrição de bateria: a VPN pode continuar em segundo plano."
                : "Otimização de bateria ativa: a VPN pode ser encerrada em segundo plano.";
        if (!status.contentEquals(batteryStatusText.getText())) {
            batteryStatusText.setText(status);
            batteryStatusText.setTextColor(ignoring ? GREEN : RED);
        }
        String action = ignoring ? "ABRIR AJUSTES" : "PERMITIR";
        if (!action.contentEquals(batteryActionButton.getText())) {
            batteryActionButton.setText(action);
        }
        batteryActionButton.setContentDescription(ignoring
                ? "Abrir ajustes de otimização de bateria"
                : "Permitir que o Snoop Blocker ignore a otimização de bateria");
    }

    private void addUpdateCard(LinearLayout root) {
        LinearLayout updateCard = card(CARD_2);
        LinearLayout.LayoutParams cardParams = matchWrap();
        cardParams.setMargins(0, dp(16), 0, 0);
        root.addView(updateCard, cardParams);

        TextView title = text("ATUALIZAÇÕES", 10, ACCENT, true);
        title.setLetterSpacing(0.14f);
        updateCard.addView(title);

        TextView description = text(
                "O Snoop Blocker verifica se existe uma versão nova ao abrir o app. "
                        + "O Android sempre pede confirmação antes de instalar.",
                12, MUTED, false);
        description.setPadding(0, dp(6), 0, 0);
        description.setLineSpacing(dp(2), 1f);
        updateCard.addView(description);

        autoUpdateSwitch = new Switch(this);
        autoUpdateSwitch.setText("Atualização automática");
        autoUpdateSwitch.setTextColor(TEXT);
        autoUpdateSwitch.setTextSize(14);
        autoUpdateSwitch.setPadding(0, dp(12), 0, 0);
        ColorStateList thumb = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                new int[]{ACCENT, Color.parseColor("#6D5A83")});
        ColorStateList track = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {-android.R.attr.state_checked}},
                new int[]{Color.parseColor("#5B3C86"), Color.parseColor("#2B2038")});
        autoUpdateSwitch.setThumbTintList(thumb);
        autoUpdateSwitch.setTrackTintList(track);
        autoUpdateSwitch.setMinHeight(dp(48));
        autoUpdateSwitch.setContentDescription("Atualização automática");
        autoUpdateSwitch.setChecked(prefs.getBoolean(UpdateManager.KEY_AUTO_UPDATE, true));
        updateCard.addView(autoUpdateSwitch);
        autoUpdateSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            prefs.edit().putBoolean(UpdateManager.KEY_AUTO_UPDATE, checked).apply();
            if (checked) {
                setUpdateStatus("Atualização automática ativada.", MUTED);
                maybeCheckForUpdates(false);
            } else {
                setUpdateStatus("Atualização automática desligada.", MUTED);
            }
        });

        updateStatusText = text("Versão " + BuildConfig.VERSION_NAME + " instalada.", 11, MUTED, false);
        updateStatusText.setPadding(0, dp(8), 0, 0);
        updateStatusText.setLineSpacing(dp(2), 1f);
        updateCard.addView(updateStatusText);

        updateActionButton = pill("VERIFICAR AGORA", ACCENT, Color.parseColor("#160B24"));
        updateActionButton.setContentDescription("Verificar se há uma atualização do Snoop Blocker");
        updateActionButton.setOnClickListener(v -> maybeCheckForUpdates(false));
        LinearLayout.LayoutParams actionParams = matchWrap();
        actionParams.setMargins(0, dp(12), 0, 0);
        updateCard.addView(updateActionButton, actionParams);

        TextView hint = text(
                "A atualização é baixada do site oficial e conferida por SHA-256 antes de ser instalada. "
                        + "Não é possível instalar sem a confirmação do Android.",
                10.5f, MUTED, false);
        hint.setPadding(0, dp(8), 0, 0);
        hint.setLineSpacing(dp(2), 1f);
        updateCard.addView(hint);
    }

    private void maybeCheckForUpdates(boolean automatic) {
        if (updateCheckRunning || isFinishing() || isDestroyed()) return;
        if (automatic) {
            if (!prefs.getBoolean(UpdateManager.KEY_AUTO_UPDATE, true)) return;
            long last = prefs.getLong(UpdateManager.KEY_LAST_CHECK, 0L);
            if (System.currentTimeMillis() - last < UpdateManager.CHECK_INTERVAL_MS) return;
        }
        updateCheckRunning = true;
        setUpdateStatus("Verificando atualizações...", ACCENT);
        if (updateActionButton != null) {
            updateActionButton.setEnabled(false);
            updateActionButton.setAlpha(0.55f);
        }
        new Thread(() -> {
            try {
                UpdateManager.UpdateInfo info = UpdateManager.fetch(this);
                prefs.edit().putLong(UpdateManager.KEY_LAST_CHECK, System.currentTimeMillis()).apply();
                runOnUiThread(() -> finishUpdateCheck(info, null));
            } catch (Exception e) {
                runOnUiThread(() -> finishUpdateCheck(null, e));
            }
        }, "snoop-update-check").start();
    }

    private void finishUpdateCheck(UpdateManager.UpdateInfo info, Exception error) {
        updateCheckRunning = false;
        if (updateActionButton != null) {
            updateActionButton.setEnabled(true);
            updateActionButton.setAlpha(1f);
        }
        if (isFinishing() || isDestroyed()) return;
        if (error != null) {
            setUpdateStatus("Não foi possível verificar agora. Tente novamente.", RED);
            return;
        }
        if (info == null) return;
        if (info.versionCode > BuildConfig.VERSION_CODE) {
            setUpdateStatus("Versão " + info.versionName + " disponível.", GREEN);
            showUpdateDialog(info);
        } else {
            setUpdateStatus("Você está na versão mais recente (" + BuildConfig.VERSION_NAME + ").", GREEN);
        }
    }

    private void setUpdateStatus(String message, int color) {
        if (updateStatusText == null) return;
        updateStatusText.setText(message);
        updateStatusText.setTextColor(color);
    }

    private void showUpdateDialog(UpdateManager.UpdateInfo info) {
        if (updateDialogShowing || isFinishing() || isDestroyed()) return;
        updateDialogShowing = true;
        String notes = info.notes == null ? "" : info.notes.trim();
        String message = "A versão " + info.versionName + " está disponível."
                + (notes.isEmpty() ? "" : "\n\n" + notes)
                + "\n\nTamanho: " + UpdateManager.formatBytes(info.size)
                + "\nO download será conferido por SHA-256 antes da instalação."
                + "\n\nO Android vai pedir sua confirmação para instalar o APK.";
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Atualização disponível")
                .setMessage(message)
                .setPositiveButton("BAIXAR E INSTALAR", (d, which) -> {
                    updateDialogShowing = false;
                    downloadUpdate(info);
                })
                .setNegativeButton("DEPOIS", (d, which) -> updateDialogShowing = false)
                .create();
        dialog.setOnCancelListener(d -> updateDialogShowing = false);
        updateDialog = dialog;
        showTrackedDialog(dialog);
        if (!dialog.isShowing()) {
            updateDialog = null;
            updateDialogShowing = false;
        }
    }

    private void downloadUpdate(UpdateManager.UpdateInfo info) {
        if (isFinishing() || isDestroyed()) return;
        ProgressBar progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(8), dp(22), 0);
        TextView label = text("Baixando a versão " + info.versionName + "...", 13, TEXT, false);
        box.addView(label);
        LinearLayout.LayoutParams barParams = matchWrap();
        barParams.setMargins(0, dp(12), 0, 0);
        box.addView(progressBar, barParams);

        AlertDialog progressDialog = new AlertDialog.Builder(this)
                .setTitle("Atualização")
                .setView(box)
                .setCancelable(false)
                .create();
        showTrackedDialog(progressDialog);

        new Thread(() -> {
            try {
                File apk = UpdateManager.download(this, info, (downloaded, total) -> runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && progressDialog.isShowing() && total > 0) {
                        progressBar.setProgress((int) Math.min(100L, downloaded * 100L / total));
                    }
                }));
                runOnUiThread(() -> {
                    try { progressDialog.dismiss(); } catch (Exception ignored) {}
                    if (isFinishing() || isDestroyed()) return;
                    if (UpdateManager.canInstall(this)) {
                        installUpdate(apk);
                    } else {
                        showInstallPermissionDialog(apk);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    try { progressDialog.dismiss(); } catch (Exception ignored) {}
                    if (isFinishing() || isDestroyed()) return;
                    AlertDialog errorDialog = new AlertDialog.Builder(this)
                            .setTitle("Não foi possível atualizar")
                            .setMessage(e.getMessage() == null
                                    ? "Falha ao baixar a atualização."
                                    : e.getMessage())
                            .setPositiveButton("OK", null)
                            .create();
                    showTrackedDialog(errorDialog);
                });
            }
        }, "snoop-update-download").start();
    }

    private void showInstallPermissionDialog(File apk) {
        setPendingUpdateFile(apk);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Permitir instalação")
                .setMessage("Para instalar a atualização, permita que o Snoop Blocker instale apps desconhecidos. "
                        + "O Android vai abrir a tela de permissão; depois volte ao app.")
                .setPositiveButton("ABRIR AJUSTES", (d, which) -> UpdateManager.openInstallPermissionSettings(this))
                .setNegativeButton("AGORA NÃO", (d, which) -> setPendingUpdateFile(null))
                .create();
        showTrackedDialog(dialog);
    }

    private void installUpdate(File apk) {
        try {
            UpdateManager.install(this, apk);
        } catch (Exception e) {
            setPendingUpdateFile(apk);
            Toast.makeText(this, "Não foi possível abrir o instalador: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void addBackupCard(LinearLayout root) {
        LinearLayout backupCard = card(CARD_2);
        LinearLayout.LayoutParams cardParams = matchWrap();
        cardParams.setMargins(0, dp(16), 0, 0);
        root.addView(backupCard, cardParams);

        TextView title = text("BACKUP DAS LISTAS", 10, ACCENT, true);
        title.setLetterSpacing(0.14f);
        backupCard.addView(title);

        TextView description = text(
                "Exporte ou importe exceções, bloqueios personalizados e apps selecionados em um arquivo de texto.",
                12, MUTED, false);
        description.setPadding(0, dp(6), 0, 0);
        description.setLineSpacing(dp(2), 1f);
        backupCard.addView(description);

        TextView note = text("A importação mescla os itens novos com as listas atuais.", 11, MUTED, false);
        note.setPadding(0, dp(6), 0, 0);
        backupCard.addView(note);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(12), 0, 0);
        backupCard.addView(row, matchWrap());

        TextView export = pill("Exportar", ACCENT, Color.parseColor("#160B24"));
        export.setContentDescription("Exportar listas do Snoop Blocker");
        export.setOnClickListener(v -> exportLists());
        LinearLayout.LayoutParams exportParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        exportParams.setMargins(0, 0, dp(5), 0);
        row.addView(export, exportParams);

        TextView importButton = pill("Importar", Color.parseColor("#2B2038"), TEXT);
        importButton.setContentDescription("Importar listas para o Snoop Blocker");
        importButton.setOnClickListener(v -> importLists());
        LinearLayout.LayoutParams importParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        importParams.setMargins(dp(5), 0, 0, 0);
        row.addView(importButton, importParams);
    }

    private void exportLists() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "snoop-blocker-listas.txt");
        try {
            startActivityForResult(Intent.createChooser(intent, "Salvar backup"), REQ_EXPORT);
        } catch (Exception e) {
            Toast.makeText(this, "Nenhum app de arquivos disponível para exportar.", Toast.LENGTH_LONG).show();
        }
    }

    private void importLists() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        try {
            startActivityForResult(Intent.createChooser(intent, "Abrir backup"), REQ_IMPORT);
        } catch (Exception e) {
            Toast.makeText(this, "Nenhum app de arquivos disponível para importar.", Toast.LENGTH_LONG).show();
        }
    }

    private String buildBackupText() {
        StringBuilder out = new StringBuilder();
        out.append("# Snoop Blocker backup v1\n");
        out.append("[exceptions]\n");
        for (String domain : loadWhitelist()) out.append(domain).append('\n');
        out.append("[custom_blocks]\n");
        for (String domain : loadCustomBlocks()) out.append(domain).append('\n');
        out.append("[apps]\n");
        for (String packageName : loadSelectedApps()) out.append(packageName).append('\n');
        out.append("[apps_exempt]\n");
        for (String packageName : loadExemptApps()) out.append(packageName).append('\n');
        return out.toString();
    }

    private void writeBackup(Uri uri) {
        new Thread(() -> {
            String error = null;
            try {
                byte[] bytes = buildBackupText().getBytes(StandardCharsets.UTF_8);
                if (bytes.length > MAX_BACKUP_BYTES) {
                    throw new IllegalStateException("Backup maior que o limite permitido.");
                }
                try (OutputStream stream = getContentResolver().openOutputStream(uri)) {
                    if (stream == null) throw new IllegalStateException("Destino indisponível.");
                    stream.write(bytes);
                    stream.flush();
                }
            } catch (Exception e) {
                error = e.getMessage();
            }
            String finalError = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (finalError == null) {
                    Toast.makeText(this, "Listas exportadas.", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, "Não foi possível exportar: " + finalError,
                            Toast.LENGTH_LONG).show();
                }
            });
        }, "snoop-backup-export").start();
    }

    private void readBackup(Uri uri) {
        new Thread(() -> {
            BackupData data = null;
            String error = null;
            try (InputStream stream = getContentResolver().openInputStream(uri)) {
                if (stream == null) throw new IllegalStateException("Arquivo indisponível.");
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int read;
                while ((read = stream.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_BACKUP_BYTES) {
                        throw new IllegalStateException("Arquivo maior que o limite permitido.");
                    }
                    bytes.write(buffer, 0, read);
                }
                data = parseBackup(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                filterImportedPackages(data.apps);
                filterImportedPackages(data.exemptApps);
            } catch (Exception e) {
                error = e.getMessage();
            }
            BackupData finalData = data;
            String finalError = error;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (finalError != null || finalData == null) {
                    Toast.makeText(this, "Não foi possível importar: "
                            + (finalError == null ? "arquivo inválido." : finalError),
                            Toast.LENGTH_LONG).show();
                } else {
                    applyBackup(finalData);
                }
            });
        }, "snoop-backup-import").start();
    }

    private void filterImportedPackages(Set<String> packages) {
        Set<String> valid = new TreeSet<>();
        for (String raw : packages) {
            String packageName = validPackage(raw);
            if (packageName == null || getPackageName().equals(packageName)) continue;
            try {
                getPackageManager().getPackageInfo(packageName, 0);
                valid.add(packageName);
            } catch (Exception ignored) {
            }
        }
        packages.clear();
        packages.addAll(valid);
    }

    private BackupData parseBackup(String content) {
        BackupData data = new BackupData();
        String section = "";
        int items = 0;
        for (String raw : content.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length() - 1).trim().toLowerCase(Locale.ROOT);
                continue;
            }
            if (!"exceptions".equals(section) && !"custom_blocks".equals(section)
                    && !"apps".equals(section) && !"apps_exempt".equals(section)) {
                continue;
            }
            if (++items > MAX_BACKUP_ITEMS) {
                throw new IllegalArgumentException("Arquivo com itens demais.");
            }
            if ("exceptions".equals(section)) {
                data.exceptions.add(line);
            } else if ("custom_blocks".equals(section)) {
                data.customBlocks.add(line);
            } else if ("apps".equals(section)) {
                data.apps.add(line);
            } else {
                data.exemptApps.add(line);
            }
        }
        return data;
    }

    private void applyBackup(BackupData data) {
        Set<String> exceptions = loadWhitelist();
        Set<String> customs = loadCustomBlocks();
        Set<String> apps = loadSelectedApps();
        Set<String> exemptApps = loadExemptApps();
        Set<String> oldApps = new TreeSet<>(apps);
        Set<String> oldExemptApps = new TreeSet<>(exemptApps);
        int oldExceptions = exceptions.size();
        int oldCustoms = customs.size();

        for (String raw : data.exceptions) {
            String domain = normalizeDomain(raw);
            if (domain == null) continue;
            if (isCoveredBy(customs, domain)) continue;
            exceptions.add(domain);
        }
        for (String raw : data.customBlocks) {
            String domain = normalizeDomain(raw);
            if (domain == null) continue;
            if (isCoveredBy(exceptions, domain)) continue;
            customs.add(domain);
        }

        Set<String> importedApps = cleanPackages(data.apps);
        Set<String> importedExemptApps = cleanPackages(data.exemptApps);
        // As duas listas não convivem. Se o backup traz apps na VPN, esse modo
        // vence e limpa os liberados; se traz só liberados, limpa os da VPN.
        if (!importedApps.isEmpty()) {
            apps.addAll(importedApps);
            exemptApps.clear();
        } else if (!importedExemptApps.isEmpty()) {
            exemptApps.addAll(importedExemptApps);
            apps.clear();
        }

        int addedExceptions = exceptions.size() - oldExceptions;
        int addedCustoms = customs.size() - oldCustoms;
        int addedApps = 0;
        for (String packageName : apps) {
            if (!oldApps.contains(packageName)) addedApps++;
        }
        int addedExempt = 0;
        for (String packageName : exemptApps) {
            if (!oldExemptApps.contains(packageName)) addedExempt++;
        }
        boolean appsChanged = !apps.equals(oldApps);
        boolean exemptChanged = !exemptApps.equals(oldExemptApps);
        if (addedExceptions == 0 && addedCustoms == 0 && !appsChanged && !exemptChanged) {
            Toast.makeText(this, "Nenhum item novo para importar.", Toast.LENGTH_SHORT).show();
            return;
        }

        if (addedExceptions != 0) saveWhitelist(exceptions);
        if (addedCustoms != 0) saveCustomBlocks(customs);
        if (appsChanged || exemptChanged) {
            Set<String> copy = new TreeSet<>(apps);
            Set<String> exemptCopy = new TreeSet<>(exemptApps);
            prefs.edit()
                    .putStringSet(BlockerVpnService.KEY_APPS, new HashSet<>(copy))
                    .putStringSet(BlockerVpnService.KEY_APPS_EXEMPT, new HashSet<>(exemptCopy))
                    .apply();
            BlockerVpnService.setSelectedApps(copy);
            BlockerVpnService.setExemptApps(exemptCopy);
            renderAppsSummary();
            refreshDiagnostics();
        }

        Toast.makeText(this, "Importado: " + addedExceptions + " exceção(ões), "
                + addedCustoms + " bloqueio(s), " + addedApps + " app(s) na VPN, "
                + addedExempt + " app(s) liberado(s).", Toast.LENGTH_LONG).show();
        if ((appsChanged || exemptChanged)
                && (BlockerVpnService.isRunning() || BlockerVpnService.isStarting())) {
            restartVpnForApps();
        }
    }

    private static final class BackupData {
        final Set<String> exceptions = new TreeSet<>();
        final Set<String> customBlocks = new TreeSet<>();
        final Set<String> apps = new TreeSet<>();
        final Set<String> exemptApps = new TreeSet<>();
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        View focused = getCurrentFocus();
        if (imm != null && focused != null) {
            imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
        }
    }

    private String normalizeDomain(String raw) {
        if (raw == null) return null;
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) return null;
        if (value.startsWith("*.")) value = value.substring(2);

        int scheme = value.indexOf("://");
        if (scheme >= 0) value = value.substring(scheme + 3);

        int cut = value.length();
        int slash = value.indexOf('/');
        if (slash >= 0) cut = Math.min(cut, slash);
        int question = value.indexOf('?');
        if (question >= 0) cut = Math.min(cut, question);
        int hash = value.indexOf('#');
        if (hash >= 0) cut = Math.min(cut, hash);
        int colon = value.indexOf(':');
        if (colon >= 0) cut = Math.min(cut, colon);
        if (cut < value.length()) value = value.substring(0, cut);

        while (value.endsWith(".")) value = value.substring(0, value.length() - 1);
        if (value.isEmpty()) return null;

        try {
            value = IDN.toASCII(value).toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (value.isEmpty() || value.length() > 253) return null;

        String[] labels = value.split("\\.", -1);
        if (labels.length < 2) return null;
        for (String label : labels) {
            if (label.isEmpty() || label.length() > 63) return null;
            if (label.charAt(0) == '-' || label.charAt(label.length() - 1) == '-') return null;
            for (int i = 0; i < label.length(); i++) {
                char c = label.charAt(i);
                if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-')) return null;
            }
        }
        if (labels[labels.length - 1].length() < 2) return null;
        if (value.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return null;
        return value;
    }

    private void setStatusDot(int color) {
        if (statusDot == null) return;
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(color);
        statusDot.setBackground(background);
    }

    private void onPowerPressed() {
        if (powerButton != null) {
            powerButton.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        }
        if (BlockerVpnService.isRunning() || BlockerVpnService.isStarting()
                || pendingStart || restartingVpn) {
            stopVpn();
        } else {
            requestVpn();
        }
    }

    private void refreshPowerButton() {
        if (powerButton == null || powerLabel == null || powerIcon == null) return;
        boolean running = BlockerVpnService.isRunning();
        boolean busy = pendingStart || restartingVpn || BlockerVpnService.isStarting();
        boolean failed = !running && !busy && BlockerVpnService.lastError() != null;

        int accentColor;
        int iconRes;
        String label;
        if (running && restartingVpn) {
            accentColor = ACCENT;
            iconRes = R.drawable.ic_stop_big;
            label = "CANCELAR";
        } else if (running) {
            accentColor = GREEN;
            iconRes = R.drawable.ic_stop_big;
            label = "DESLIGAR PROTEÇÃO";
        } else if (busy) {
            accentColor = ACCENT;
            iconRes = R.drawable.ic_stop_big;
            label = "CANCELAR";
        } else if (failed) {
            accentColor = RED;
            iconRes = R.drawable.ic_power;
            label = "TENTAR NOVAMENTE";
        } else {
            accentColor = ACCENT;
            iconRes = R.drawable.ic_power;
            label = "LIGAR PROTEÇÃO";
        }

        powerButton.setBackground(powerButtonBackground(accentColor, running));
        powerRing.setBackground(powerRingBackground(accentColor, running));
        powerIcon.setImageResource(iconRes);
        powerIcon.setColorFilter(accentColor);
        powerLabel.setText(label);
        powerLabel.setTextColor(accentColor);
        powerButton.setContentDescription(label);
    }

    private void toggleNotificationSilence() {
        if (!notificationsAllowed()) {
            showNotificationsBlockedDialog();
            return;
        }
        boolean silent = !notificationsSilent();
        prefs.edit().putBoolean(BlockerVpnService.KEY_NOTIF_SILENT, silent).apply();
        BlockerVpnService.ensureChannels(this);
        if (BlockerVpnService.isRunning()) {
            try {
                Intent intent = new Intent(this, BlockerVpnService.class);
                intent.setAction(BlockerVpnService.ACTION_REFRESH_NOTIFICATION);
                startService(intent);
            } catch (Exception ignored) {
                // Nunca deixa o toque no sino derrubar o app; o canal ja esta pronto.
            }
        } else {
            BlockerVpnService.cleanupLegacyChannel(this);
        }
        BlockerVpnService.syncShortcut(this);
        refreshNotifButton();
        Toast.makeText(this, silent
                ? "Notificação da VPN silenciada"
                : "Notificação da VPN ativada", Toast.LENGTH_SHORT).show();
    }

    private boolean notificationsSilent() {
        return prefs != null && prefs.getBoolean(BlockerVpnService.KEY_NOTIF_SILENT, false);
    }

    private boolean notificationsAllowed() {
        try {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            return manager == null || manager.areNotificationsEnabled();
        } catch (Exception ignored) {
            return true;
        }
    }

    private void refreshNotifButton() {
        if (notifButton == null || notifIcon == null || notifPlate == null) return;
        boolean allowed = notificationsAllowed();
        boolean silent = notificationsSilent();
        int color;
        int iconRes;
        String description;
        if (!allowed) {
            color = RED;
            iconRes = R.drawable.ic_notif_bell_off;
            description = "Notificações bloqueadas no Android. Toque para abrir as configurações.";
        } else if (silent) {
            color = MUTED;
            iconRes = R.drawable.ic_notif_bell_off;
            description = "Notificação da VPN silenciada. Toque para ativar.";
        } else {
            color = ACCENT;
            iconRes = R.drawable.ic_notif_bell;
            description = "Notificação da VPN ativa. Toque para silenciar. Toque longo abre as configurações.";
        }
        notifIcon.setImageResource(iconRes);
        notifIcon.setColorFilter(color);
        notifPlate.setBackground(notifPlateBackground(color, allowed && !silent));
        notifButton.setContentDescription(description);
    }

    private GradientDrawable notifPlateBackground(int color, boolean active) {
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(withAlpha(color, active ? 32 : 16));
        background.setStroke(dp(1), withAlpha(color, active ? 96 : 44));
        return background;
    }

    private void showNotificationsBlockedDialog() {
        if (isFinishing() || isDestroyed()) return;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Notificações bloqueadas")
                .setMessage("O Android está bloqueando as notificações do Snoop Blocker. "
                        + "Libere o app nas configurações de notificação para poder silenciar ou reativar o aviso da VPN.")
                .setPositiveButton("Abrir configurações", (d, which) -> openNotificationSettings())
                .setNegativeButton("Agora não", null)
                .create();
        showTrackedDialog(dialog);
    }

    private void openNotificationSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            intent.putExtra(Settings.EXTRA_CHANNEL_ID, BlockerVpnService.channelIdFor(this));
            startActivity(intent);
            return;
        } catch (Exception ignored) {
            // Canal indisponível em algumas ROMs; cai para as configurações do app.
        }
        try {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(intent);
        } catch (Exception ignored) {
            Toast.makeText(this, "Não foi possível abrir as configurações de notificação.",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private GradientDrawable powerRingBackground(int color, boolean active) {
        GradientDrawable background = new GradientDrawable();
        background.setShape(GradientDrawable.OVAL);
        background.setColor(Color.TRANSPARENT);
        background.setStroke(dp(active ? 2 : 1),
                active ? withAlpha(color, 150) : Color.parseColor("#3A2A4F"));
        return background;
    }

    private GradientDrawable powerButtonBackground(int color, boolean active) {
        int start = active ? Color.parseColor("#1D3326") : Color.parseColor("#2A1A3D");
        int end = active ? Color.parseColor("#111C16") : Color.parseColor("#140D1E");
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{start, end});
        background.setShape(GradientDrawable.OVAL);
        background.setStroke(dp(1), withAlpha(color, active ? 120 : 80));
        return background;
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    private void requestVpn() {
        if (isFinishing() || isDestroyed()) return;
        restartingVpn = false;
        handler.removeCallbacks(restartVpnTask);
        pendingStart = true;
        try {
            Intent prepare = VpnService.prepare(this);
            if (prepare != null) {
                startActivityForResult(prepare, REQ_VPN);
            } else {
                startVpn();
            }
        } catch (Exception e) {
            pendingStart = false;
            Toast.makeText(this, "Não foi possível iniciar a VPN.", Toast.LENGTH_LONG).show();
            refresh();
        }
    }

    private void startVpn() {
        pendingStart = true;
        prefs.edit().putBoolean(BlockerVpnService.KEY_AUTO_START, true).apply();
        Intent intent = new Intent(this, BlockerVpnService.class);
        intent.setAction(BlockerVpnService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            pendingStart = false;
            Toast.makeText(this, "Não foi possível iniciar a VPN.", Toast.LENGTH_LONG).show();
            refresh();
            return;
        }
        if (statusText != null) {
            statusText.setText("Iniciando...");
            statusText.setTextColor(ACCENT);
        }
        if (statusDetail != null) statusDetail.setText("Aguardando a VPN local subir.");
    }

    private void stopVpn() {
        prefs.edit().putBoolean(BlockerVpnService.KEY_AUTO_START, false).apply();
        Intent intent = new Intent(this, BlockerVpnService.class);
        intent.setAction(BlockerVpnService.ACTION_STOP);
        try {
            startService(intent);
        } catch (Exception ignored) {
            Toast.makeText(this, "Não foi possível parar a VPN agora.", Toast.LENGTH_LONG).show();
        }
        restartingVpn = false;
        handler.removeCallbacks(restartVpnTask);
        pendingStart = false;
        if (statusText != null) {
            statusText.setText("Desativado");
            statusText.setTextColor(MUTED);
        }
        if (statusDetail != null) statusDetail.setText("O bloqueio foi desligado.");
        refreshPowerButton();
    }

    private boolean hasStrictPrivateDns() {
        if (Build.VERSION.SDK_INT < 28) return false;
        try {
            String mode = Settings.Global.getString(getContentResolver(), "private_dns_mode");
            return "hostname".equals(mode);
        } catch (Exception ignored) {
            return false;
        }
    }

    private void refresh() {
        if (statusText == null || isFinishing() || isDestroyed()) return;
        boolean running = BlockerVpnService.isRunning();
        boolean starting = BlockerVpnService.isStarting();
        if (running && restartingVpn && starting) {
            statusText.setText("Reiniciando...");
            statusText.setTextColor(ACCENT);
            setStatusDot(ACCENT);
            statusDetail.setText("Aplicando a seleção de apps na VPN.");
            statusDetail.setTextColor(MUTED);
        } else if (running) {
            // A VPN voltou: encerra o estado de reinicio e cancela a rede de seguranca.
            restartingVpn = false;
            pendingStart = false;
            handler.removeCallbacks(restartVpnTask);
            statusText.setText("Protegido");
            statusText.setTextColor(GREEN);
            setStatusDot(GREEN);
            Set<String> selectedApps = BlockerVpnService.selectedApps();
            Set<String> exemptApps = BlockerVpnService.exemptApps();
            String detail;
            if (!exemptApps.isEmpty()) {
                detail = "Bloqueando consultas DNS em todo o aparelho, menos "
                        + exemptApps.size() + " app(s) liberado(s).";
            } else if (!selectedApps.isEmpty()) {
                detail = "Bloqueando consultas DNS de " + selectedApps.size() + " app(s) selecionado(s).";
            } else {
                detail = "Bloqueando consultas DNS em todo o aparelho.";
            }
            int detailColor = MUTED;
            long received = BlockerVpnService.totalQueries();
            if (received > 0) {
                detail += " " + NumberFormat.getIntegerInstance(new Locale("pt", "BR")).format(received)
                        + " consultas DNS recebidas.";
            } else if (BlockerVpnService.startedAt() > 0
                    && SystemClock.elapsedRealtime() - BlockerVpnService.startedAt() > 40000) {
                detail = "Nenhuma consulta DNS chegou ao bloqueador. Veja o DIAGNÓSTICO em + Opções.";
                detailColor = Color.parseColor("#FFD7B0");
            }
            if (hasStrictPrivateDns()) {
                detail += " DNS privado ativo pode ignorar o bloqueio.";
            }
            statusDetail.setText(detail);
            statusDetail.setTextColor(detailColor);
        } else if (restartingVpn || pendingStart || starting) {
            statusText.setText("Iniciando...");
            statusText.setTextColor(ACCENT);
            setStatusDot(ACCENT);
            statusDetail.setText("Aguardando a VPN local subir.");
        } else if (BlockerVpnService.lastError() != null) {
            pendingStart = false;
            statusText.setText("Falha ao ativar");
            statusText.setTextColor(RED);
            setStatusDot(RED);
            statusDetail.setText(BlockerVpnService.lastError());
        } else {
            statusText.setText("Desativado");
            statusText.setTextColor(MUTED);
            setStatusDot(Color.parseColor("#4A3A60"));
            statusDetail.setText("Ative o bloqueio para o Android pedir autorização da VPN.");
        }
        refreshPowerButton();
        refreshNotifButton();
        if (blockedValue != null) {
            blockedValue.setText(NumberFormat.getIntegerInstance(new Locale("pt", "BR"))
                    .format(BlockerVpnService.blockedCount()));
        }
        // A contagem real da lista so existe depois que o servico carrega o arquivo:
        // antes disso o cartao mantem o valor publicado com o APK.
        int domains = BlockerVpnService.domainCount();
        if (domainedValue != null && domains > 0) {
            domainedValue.setText(NumberFormat.getIntegerInstance(new Locale("pt", "BR"))
                    .format(domains));
        }
        renderAppsSummary();
        renderHistory();
        refreshDiagnostics();
        refreshBatteryCard();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIFICATIONS && !isFinishing() && !isDestroyed()) {
            handler.removeCallbacks(batteryPromptTask);
            handler.postDelayed(batteryPromptTask, 350);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_EXPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                writeBackup(data.getData());
            }
            return;
        }
        if (requestCode == REQ_IMPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                readBackup(data.getData());
            }
            return;
        }
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) {
                startVpn();
            } else {
                pendingStart = false;
                refresh();
                if (statusDetail != null) statusDetail.setText("Autorização da VPN cancelada.");
            }
        }
    }
}