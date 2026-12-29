package com.finanzas.widget;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mis Finanzas v2.0.0 — "Norte" design system implementation.
 * Multi-user Cloud Run + 5-step Onboarding + Hardware Vault + Biometric/PIN Lock + OTA Updater.
 * Pure programmatic Android UI (no Activity XML), API 23+ & Java 8 compatible.
 */
public class MainActivity extends Activity {

    private static final int REQ_QUICK_CAPTURE = 4001;
    private static final int REQ_DEVICE_LOCK = 4009;
    private static final int REQ_POST_NOTIFS = 4012;
    private static final long LOCK_TIMEOUT_MS = 2L * 60L * 1000L;

    private static long lastUnlockedAtMs = 0L;
    private static boolean onboardingShownThisSession = false;
    private static boolean updateCheckedThisSession = false;
    private static boolean notifPermPromptedThisSession = false;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private NorteTheme theme;
    private JSONObject currentState;
    private int activeTab = 0; // 0 = Resumen, 1 = Créditos, 2 = Gráficos, 3 = Movs
    private int analyticsMode = 0; // 0 = Gastos, 1 = Ingresos

    private String filterType = "todos";
    private String filterCategory = "";
    private String filterQuery = "";
    private boolean isSyncing = false;
    private boolean isPromptingDeviceLock = false;
    private boolean lockCancelledByUser = false;
    private LinearLayout lockOverlay;

    // Header
    private TextView tvSubtitle;
    private TextView btnSheetPicker;
    private View bellDot;
    private TextView tvPullIndicator;
    private ScrollView mainScroll;

    // Tab panels
    private LinearLayout panelResumen;
    private LinearLayout panelCreditos;
    private LinearLayout panelGraficos;
    private LinearLayout panelMovs;

    // Bottom nav items
    private View[] navPillBgs = new View[4];
    private ImageView[] navIcons = new ImageView[4];
    private TextView[] navLabels = new TextView[4];

    // Resumen views
    private LinearLayout setupBanner;
    private TextView tvHeroBalance;
    private TextView tvHeroSub;
    private TextView tvHeroDelta;
    private ImageView ivEyeIcon;
    private ChartsView.SparklineView sparklineView;
    private LinearLayout accountPillsRow;
    private LinearLayout insightCard;
    private ImageView ivInsightIcon;
    private FrameLayout insightIconBox;
    private TextView tvInsightTitle;
    private TextView tvInsightSub;
    private TextView tvQuickAlertBadge;
    private TextView tvMonthSpent;
    private TextView tvMonthOf;
    private ProgressBar pbMonthPace;
    private TextView tvMonthLeft;
    private TextView tvMonthPct;
    private LinearLayout advisorCard;
    private TextView tvAdvisorSummary;
    private LinearLayout inversionesContainer;
    private LinearLayout goalsContainer;
    private ChartsView.DonutChartView donutChart;
    private LinearLayout donutLegend;
    private LinearLayout budgetListContainer;

    // Créditos views
    private TextView tvCredNoInteres;
    private TextView tvCredMeta;
    private ProgressBar pbCredGlobal;
    private LinearLayout creditCardsContainer;

    // Gráficos views
    private TextView segGastos;
    private TextView segIngresos;
    private TextView tvSumCardLabel;
    private TextView tvSumCardBig;
    private TextView tvSumCardDelta;
    private ChartsView.WeeklyBarChartView weeklyBarChart;
    private TextView tvWeekHint;
    private ChartsView.DailyBarChartView dailyBarChart;
    private TextView tvDailyHint;
    private LinearLayout topCatsContainer;

    // Movimientos views
    private EditText etSearch;
    private FrameLayout btnSearchClear;
    private LinearLayout movChipRow;
    private TextView tvMiniGastos;
    private TextView tvMiniIngresos;
    private LinearLayout movementsContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        theme = NorteTheme.of(this);
        setTheme(theme.dark
                ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(savedInstanceState);
        applyWindowPrivacyFlags();
        theme.applySystemBars(getWindow());

        currentState = FinanceStore.getCachedOrDemoJson(this);
        setContentView(buildRootLayout());
        renderState();
        switchTab(activeTab);

        CreditCutoffReceiver.schedulePeriodicChecks(this);
        ensurePostNotificationsPermissionIfNeeded(false);
        CreditCutoffReceiver.evaluateAndNotify(this);

        boolean authHandled = handleIncomingIntent(getIntent());
        if (!authHandled && FinanceStore.isConfigured(this)) {
            syncFromSheet(null, false);
        }

        if (!updateCheckedThisSession) {
            updateCheckedThisSession = true;
            mainHandler.postDelayed(() -> checkForAppUpdate(false), 2000);
        }
    }

    public void ensurePostNotificationsPermissionIfNeeded(boolean forcePrompt) {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        if (!FinanceStore.isCutoffAlertsEnabled(this) && !forcePrompt) return;
        if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return;
        }
        if (!forcePrompt && notifPermPromptedThisSession) return;
        notifPermPromptedThisSession = true;
        requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_POST_NOTIFS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIFS) {
            if (grantResults != null && grantResults.length > 0
                    && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                CreditCutoffReceiver.evaluateAndNotify(this);
            }
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    public void applyWindowPrivacyFlags() {
        if (getWindow() == null) return;
        if (FinanceStore.isHideRecentsEnabled(this)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    public void markUnlockedNow() {
        lastUnlockedAtMs = System.currentTimeMillis();
        lockCancelledByUser = false;
        if (lockOverlay != null) {
            lockOverlay.setVisibility(View.GONE);
        }
    }

    private boolean handleIncomingIntent(Intent intent) {
        if (intent == null) return false;
        Uri data = intent.getData();
        if (data != null
                && "misfinanzas".equalsIgnoreCase(data.getScheme())
                && "auth-callback".equalsIgnoreCase(data.getHost())) {
            String state = data.getQueryParameter("state");
            String expectedNonce = FinanceStore.getPendingAuthNonce(this);
            if (!TextUtils.isEmpty(expectedNonce)
                    && !TextUtils.isEmpty(state)
                    && !expectedNonce.equals(state)) {
                Toast.makeText(this, "Sesión no válida (state mismatch). Intenta de nuevo.", Toast.LENGTH_LONG).show();
                intent.setData(null);
                return false;
            }

            String uid = data.getQueryParameter("uid");
            String email = data.getQueryParameter("email");
            String name = data.getQueryParameter("name");
            String idToken = data.getQueryParameter("idToken");
            String refreshToken = data.getQueryParameter("refreshToken");
            String portalUrl = data.getQueryParameter("portalUrl");

            if (!TextUtils.isEmpty(idToken) || !TextUtils.isEmpty(refreshToken)) {
                FinanceStore.saveCloudSession(this, uid, email, name, idToken, refreshToken, portalUrl);
                intent.setData(null);
                onboardingShownThisSession = false;
                currentState = FinanceStore.getCachedOrDemoJson(this);
                renderState();
                FinanzasWidgetProvider.updateAllWidgetsFromCache(this);
                String who = !TextUtils.isEmpty(email) ? email : (!TextUtils.isEmpty(name) ? name : "tu cuenta");
                Toast.makeText(this, "Sesión iniciada como " + who, Toast.LENGTH_LONG).show();
                syncFromSheet("auto", false);
                return true;
            }
        }

        if (intent.getBooleanExtra(CreditCutoffReceiver.EXTRA_OPEN_CREDITOS_TAB, false)) {
            intent.removeExtra(CreditCutoffReceiver.EXTRA_OPEN_CREDITOS_TAB);
            switchTab(1);
        }

        if (intent.getBooleanExtra(FinanzasWidgetProvider.EXTRA_OPEN_NOTIFS, false)) {
            intent.removeExtra(FinanzasWidgetProvider.EXTRA_OPEN_NOTIFS);
            mainHandler.postDelayed(this::showNotificationsPanelDialog, 140);
        }
        return false;
    }

    private void startGoogleSignIn() {
        String nonce = UUID.randomUUID().toString().replace("-", "");
        FinanceStore.savePendingAuthNonce(this, nonce);
        String url = FinanceStore.DEFAULT_CLOUD_URL + "/auth/mobile?state=" + Uri.encode(nonce);
        try {
            Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(browser);
        } catch (Exception e) {
            Toast.makeText(this, "No se encontró navegador para abrir Google Sign-In", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyWindowPrivacyFlags();
        currentState = FinanceStore.getCachedOrDemoJson(this);
        renderState();
        CreditCutoffReceiver.evaluateAndNotify(this);
        enforceDeviceLockIfNeeded();
    }

    @SuppressWarnings("deprecation")
    private void enforceDeviceLockIfNeeded() {
        if (lockOverlay == null) return;
        if (!FinanceStore.isAppLockEnabled(this)) {
            lockOverlay.setVisibility(View.GONE);
            return;
        }
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (km == null || !km.isKeyguardSecure()) {
            lockOverlay.setVisibility(View.GONE);
            return;
        }
        long elapsed = System.currentTimeMillis() - lastUnlockedAtMs;
        if (elapsed > LOCK_TIMEOUT_MS) {
            lockOverlay.setVisibility(View.VISIBLE);
            if (!isPromptingDeviceLock && !lockCancelledByUser) {
                promptDeviceUnlock();
            }
        } else {
            lockOverlay.setVisibility(View.GONE);
        }
    }

    @SuppressWarnings("deprecation")
    private void promptDeviceUnlock() {
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (km == null || !km.isKeyguardSecure()) {
            markUnlockedNow();
            return;
        }
        Intent lockIntent = km.createConfirmDeviceCredentialIntent(
                "Mis Finanzas",
                "Confirma tu identidad para ver tus finanzas");
        if (lockIntent != null) {
            isPromptingDeviceLock = true;
            startActivityForResult(lockIntent, REQ_DEVICE_LOCK);
        } else {
            markUnlockedNow();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_DEVICE_LOCK) {
            isPromptingDeviceLock = false;
            if (resultCode == RESULT_OK) {
                markUnlockedNow();
            } else {
                lockCancelledByUser = true;
                if (lockOverlay != null) {
                    lockOverlay.setVisibility(View.VISIBLE);
                }
            }
            return;
        }
        if (requestCode == REQ_QUICK_CAPTURE && resultCode == RESULT_OK) {
            currentState = FinanceStore.getCachedOrDemoJson(this);
            renderState();
        }
    }

    private View buildRootLayout() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(theme.bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // 1. Norte Top Header (2 clean sub-rows for 360dp Samsung Galaxy S23 FE)
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(16), dp(12), dp(16), dp(8));

        // Header Row 1: Title + 3 compact circular 40x40dp buttons
        LinearLayout headerRow1 = new LinearLayout(this);
        headerRow1.setOrientation(LinearLayout.HORIZONTAL);
        headerRow1.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvAppTitle = makeText("Mis Finanzas", 21, theme.ink, true);
        applyAutoShrinkSingleLine(tvAppTitle, 15, 21);
        tvAppTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        headerRow1.addView(tvAppTitle);

        FrameLayout btnBell = makeCircleIconBtn(R.drawable.ic_norte_bell, theme.ink);
        LinearLayout.LayoutParams bellLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        bellLp.leftMargin = dp(6);
        btnBell.setLayoutParams(bellLp);
        bellDot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(theme.accent);
        dotBg.setStroke(dp(2), theme.surface);
        bellDot.setBackground(dotBg);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(dp(9), dp(9));
        dotLp.gravity = Gravity.TOP | Gravity.END;
        dotLp.topMargin = dp(7);
        dotLp.rightMargin = dp(7);
        bellDot.setLayoutParams(dotLp);
        bellDot.setVisibility(View.GONE);
        btnBell.addView(bellDot);
        btnBell.setOnClickListener(v -> showNotificationsPanelDialog());
        headerRow1.addView(btnBell);

        int themeIcon = theme.dark ? R.drawable.ic_norte_sun : R.drawable.ic_norte_moon;
        FrameLayout btnTheme = makeCircleIconBtn(themeIcon, theme.ink);
        LinearLayout.LayoutParams themeLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        themeLp.leftMargin = dp(6);
        btnTheme.setLayoutParams(themeLp);
        btnTheme.setOnClickListener(v -> {
            FinanceStore.setThemeMode(this, theme.dark ? "light" : "dark");
            FinanzasWidgetProvider.updateAllWidgetsFromCache(this);
            recreate();
        });
        headerRow1.addView(btnTheme);

        FrameLayout btnSettings = makeCircleIconBtn(R.drawable.ic_norte_settings, theme.ink);
        LinearLayout.LayoutParams setLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        setLp.leftMargin = dp(6);
        btnSettings.setLayoutParams(setLp);
        btnSettings.setOnClickListener(v -> showConfigDialog());
        headerRow1.addView(btnSettings);

        header.addView(headerRow1);

        // Header Row 2: Month picker pill + right-aligned sync subtitle
        LinearLayout headerRow2 = new LinearLayout(this);
        headerRow2.setOrientation(LinearLayout.HORIZONTAL);
        headerRow2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hr2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hr2Lp.topMargin = dp(8);
        headerRow2.setLayoutParams(hr2Lp);

        btnSheetPicker = makePill("Mes ▾", theme.surface, theme.ink, theme.line);
        btnSheetPicker.setSingleLine(true);
        btnSheetPicker.setEllipsize(TextUtils.TruncateAt.END);
        btnSheetPicker.setMaxWidth(dp(190));
        btnSheetPicker.setOnClickListener(v -> showSheetPickerDialog());
        headerRow2.addView(btnSheetPicker);

        tvSubtitle = makeText("Sincronizado", 11.5f, theme.muted, false);
        tvSubtitle.setSingleLine(true);
        tvSubtitle.setEllipsize(TextUtils.TruncateAt.END);
        tvSubtitle.setGravity(Gravity.END);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        subLp.leftMargin = dp(10);
        tvSubtitle.setLayoutParams(subLp);
        headerRow2.addView(tvSubtitle);

        header.addView(headerRow2);
        root.addView(header);

        // 1b. Minimalist Pull-to-Refresh Indicator
        tvPullIndicator = makeText("↓ Desliza para actualizar", 11.5f, theme.muted, true);
        tvPullIndicator.setGravity(Gravity.CENTER);
        tvPullIndicator.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));
        tvPullIndicator.setVisibility(View.GONE);
        root.addView(tvPullIndicator);

        // 2. Scrollable Tab Area
        mainScroll = new ScrollView(this);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout contentHost = new LinearLayout(this);
        contentHost.setOrientation(LinearLayout.VERTICAL);
        contentHost.setPadding(dp(16), dp(4), dp(16), dp(94));

        panelResumen = buildResumenTab();
        panelCreditos = buildCreditosTab();
        panelGraficos = buildGraficosTab();
        panelMovs = buildMovimientosTab();

        contentHost.addView(panelResumen);
        contentHost.addView(panelCreditos);
        contentHost.addView(panelGraficos);
        contentHost.addView(panelMovs);

        mainScroll.addView(contentHost);
        attachPullToRefresh(mainScroll);
        root.addView(mainScroll);

        // 3. Android Norte Bottom Navigation Bar (M3 pill 54x30dp, radius 16dp)
        View navBorder = new View(this);
        navBorder.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        navBorder.setBackgroundColor(theme.line);
        root.addView(navBorder);

        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(theme.surface);
        navBar.setPadding(dp(6), dp(8), dp(6), dp(14));

        navBar.addView(makeNavItem(0, "Resumen", R.drawable.ic_norte_home));
        navBar.addView(makeNavItem(1, "Créditos", R.drawable.ic_norte_card));
        navBar.addView(makeNavItem(2, "Gráficos", R.drawable.ic_norte_chart));
        navBar.addView(makeNavItem(3, "Movs", R.drawable.ic_norte_list));
        root.addView(navBar);

        frame.addView(root);

        // 4. Floating "+" Button launching QuickCaptureActivity
        FrameLayout fab = new FrameLayout(this);
        GradientDrawable fabBg = new GradientDrawable();
        fabBg.setShape(GradientDrawable.OVAL);
        fabBg.setColor(theme.primary);
        fab.setBackground(fabBg);
        ImageView fabIv = new ImageView(this);
        fabIv.setImageResource(R.drawable.ic_norte_plus);
        fabIv.setColorFilter(theme.onPrimary);
        fabIv.setLayoutParams(new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        fab.addView(fabIv);
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(56), dp(56));
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.rightMargin = dp(18);
        fabLp.bottomMargin = dp(78);
        fab.setLayoutParams(fabLp);
        fab.setOnClickListener(v -> openQuickCapture("gasto"));
        frame.addView(fab);

        // 5. Biometric / Device PIN Lock Overlay (hides financial data until unlocked)
        lockOverlay = new LinearLayout(this);
        lockOverlay.setOrientation(LinearLayout.VERTICAL);
        lockOverlay.setGravity(Gravity.CENTER);
        lockOverlay.setBackgroundColor(theme.bg);
        lockOverlay.setPadding(dp(26), dp(28), dp(26), dp(28));
        lockOverlay.setClickable(true);
        lockOverlay.setFocusable(true);
        lockOverlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout lockCard = makeCard(theme.surface, theme.line, 24);
        lockCard.setGravity(Gravity.CENTER_HORIZONTAL);
        lockCard.setPadding(dp(24), dp(28), dp(24), dp(26));
        LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lcLp.gravity = Gravity.CENTER;
        lockCard.setLayoutParams(lcLp);

        FrameLayout lockBadge = new FrameLayout(this);
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(dp(56), dp(56));
        lbLp.gravity = Gravity.CENTER_HORIZONTAL;
        lockBadge.setLayoutParams(lbLp);
        GradientDrawable lbBg = new GradientDrawable();
        lbBg.setCornerRadius(dp(18));
        lbBg.setColor(theme.primarySoft);
        lockBadge.setBackground(lbBg);
        ImageView lockIv = new ImageView(this);
        lockIv.setImageResource(R.drawable.ic_norte_spark);
        lockIv.setColorFilter(theme.primary);
        lockIv.setLayoutParams(new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        lockBadge.addView(lockIv);
        lockCard.addView(lockBadge);

        TextView lockTitle = makeText("Mis Finanzas bloqueado", 19, theme.ink, true);
        lockTitle.setGravity(Gravity.CENTER);
        lockTitle.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        lockTitle.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        lockTitle.setPadding(0, dp(14), 0, dp(6));
        lockCard.addView(lockTitle);

        TextView lockSub = makeText("Tu espacio financiero está protegido con la huella o PIN de tu dispositivo.", 13, theme.muted, false);
        lockSub.setGravity(Gravity.CENTER);
        lockSub.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        lockSub.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        lockSub.setPadding(0, 0, 0, dp(20));
        lockCard.addView(lockSub);

        TextView btnUnlock = makePill("Desbloquear", theme.primary, theme.onPrimary, Color.TRANSPARENT);
        btnUnlock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btnUnlock.setGravity(Gravity.CENTER);
        btnUnlock.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        btnUnlock.setMinWidth(dp(190));
        btnUnlock.setPadding(dp(28), dp(12), dp(28), dp(12));
        LinearLayout.LayoutParams unlockLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        unlockLp.gravity = Gravity.CENTER_HORIZONTAL;
        btnUnlock.setLayoutParams(unlockLp);
        btnUnlock.setOnClickListener(v -> {
            lockCancelledByUser = false;
            promptDeviceUnlock();
        });
        lockCard.addView(btnUnlock);

        lockOverlay.addView(lockCard);
        lockOverlay.setVisibility(View.GONE);
        frame.addView(lockOverlay);

        if (android.os.Build.VERSION.SDK_INT >= 21) {
            frame.setOnApplyWindowInsetsListener((v, insets) -> {
                int topInset = insets.getSystemWindowInsetTop();
                int bottomInset = insets.getSystemWindowInsetBottom();
                header.setPadding(dp(16), dp(12) + topInset, dp(16), dp(8));
                navBar.setPadding(dp(6), dp(8), dp(6), dp(14) + bottomInset);
                FrameLayout.LayoutParams fLp = (FrameLayout.LayoutParams) fab.getLayoutParams();
                fLp.bottomMargin = dp(78) + bottomInset;
                fab.setLayoutParams(fLp);
                lockOverlay.setPadding(dp(26), dp(28) + topInset, dp(26), dp(28) + bottomInset);
                return insets.consumeSystemWindowInsets();
            });
        }

        return frame;
    }

    private LinearLayout buildResumenTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // Setup Banner (when not signed in / configured yet)
        setupBanner = makeCard(theme.primarySoft, theme.alphaColor(theme.primary, 110), 18);
        setupBanner.setGravity(Gravity.CENTER_HORIZONTAL);
        setupBanner.setOnClickListener(v -> startGoogleSignIn());
        TextView sbTitle = makeText("Inicia sesión para crear tu espacio privado", 13.5f, theme.primary, true);
        sbTitle.setGravity(Gravity.CENTER);
        sbTitle.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        sbTitle.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setupBanner.addView(sbTitle);
        TextView bd = makeText("Conecta tu cuenta de Google en 1 toque y configura tu liquidez, presupuesto, créditos e inversiones.", 12, theme.ink2, false);
        bd.setGravity(Gravity.CENTER);
        bd.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        bd.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bd.setPadding(0, dp(4), 0, dp(10));
        setupBanner.addView(bd);
        TextView sbBtn = makePill("Continuar con Google", theme.primary, theme.onPrimary, Color.TRANSPARENT);
        sbBtn.setGravity(Gravity.CENTER);
        sbBtn.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        sbBtn.setPadding(dp(20), dp(9), dp(20), dp(9));
        LinearLayout.LayoutParams sbBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbBtnLp.gravity = Gravity.CENTER_HORIZONTAL;
        sbBtn.setLayoutParams(sbBtnLp);
        sbBtn.setOnClickListener(v -> startGoogleSignIn());
        setupBanner.addView(sbBtn);
        wrap.addView(setupBanner);

        // 1. Hero Balance Card (--hero, radius 22dp)
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(18), dp(14), dp(18), dp(16));
        GradientDrawable heroBg = new GradientDrawable();
        heroBg.setColor(theme.hero);
        heroBg.setCornerRadius(dp(22));
        hero.setBackground(heroBg);
        setTopMargin(hero, 8);

        LinearLayout heroTop = new LinearLayout(this);
        heroTop.setOrientation(LinearLayout.HORIZONTAL);
        heroTop.setGravity(Gravity.CENTER_VERTICAL);
        TextView heroLbl = makeText("Disponible total", 12.5f, theme.heroMuted, false);
        heroLbl.setTypeface(NorteTheme.sansMedium(this));
        heroLbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        heroTop.addView(heroLbl);

        FrameLayout eyeBtn = new FrameLayout(this);
        LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        eyeLp.rightMargin = -dp(10);
        eyeLp.topMargin = -dp(8);
        eyeLp.bottomMargin = -dp(8);
        eyeBtn.setLayoutParams(eyeLp);
        ivEyeIcon = new ImageView(this);
        ivEyeIcon.setColorFilter(theme.heroFg);
        ivEyeIcon.setLayoutParams(new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        eyeBtn.addView(ivEyeIcon);
        eyeBtn.setOnClickListener(v -> {
            FinanceStore.setBalanceHidden(this, !FinanceStore.isBalanceHidden(this));
            FinanzasWidgetProvider.updateAllWidgetsFromCache(this);
            renderHeroAndAccounts();
        });
        heroTop.addView(eyeBtn);
        hero.addView(heroTop);

        tvHeroBalance = makeText("$0.00", 32, theme.heroFg, true);
        NorteTheme.applyTabular(tvHeroBalance);
        applyAutoShrinkSingleLine(tvHeroBalance, 20, 32);
        tvHeroBalance.setPadding(0, dp(2), 0, dp(6));
        hero.addView(tvHeroBalance);

        LinearLayout heroFoot = new LinearLayout(this);
        heroFoot.setOrientation(LinearLayout.HORIZONTAL);
        heroFoot.setGravity(Gravity.CENTER_VERTICAL);

        tvHeroSub = makeText("Libre de presupuesto: $0", 12, theme.heroMuted, false);
        NorteTheme.applyTabular(tvHeroSub);
        tvHeroSub.setSingleLine(true);
        tvHeroSub.setEllipsize(TextUtils.TruncateAt.END);
        tvHeroSub.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        heroFoot.addView(tvHeroSub);

        tvHeroDelta = makeText("+0%", 11.5f, theme.heroUp, true);
        NorteTheme.applyTabular(tvHeroDelta);
        tvHeroDelta.setPadding(dp(8), dp(4), dp(8), dp(4));
        GradientDrawable dBg = new GradientDrawable();
        dBg.setColor(theme.heroUpBg);
        dBg.setCornerRadius(dp(999));
        tvHeroDelta.setBackground(dBg);
        heroFoot.addView(tvHeroDelta);
        hero.addView(heroFoot);

        sparklineView = new ChartsView.SparklineView(this);
        sparklineView.applyTheme(theme);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        spLp.topMargin = dp(10);
        sparklineView.setLayoutParams(spLp);
        hero.addView(sparklineView);

        HorizontalScrollView pillsScroll = new HorizontalScrollView(this);
        pillsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        psLp.topMargin = dp(12);
        pillsScroll.setLayoutParams(psLp);

        accountPillsRow = new LinearLayout(this);
        accountPillsRow.setOrientation(LinearLayout.HORIZONTAL);
        pillsScroll.addView(accountPillsRow);
        hero.addView(pillsScroll);
        wrap.addView(hero);

        // 2. Insight / Tip Card
        insightCard = makeCard(theme.surface, theme.line, 20);
        insightCard.setOrientation(LinearLayout.HORIZONTAL);
        insightCard.setGravity(Gravity.CENTER_VERTICAL);
        insightCard.setPadding(dp(12), dp(11), dp(14), dp(11));
        setTopMargin(insightCard, 10);

        insightIconBox = new FrameLayout(this);
        LinearLayout.LayoutParams iiLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        iiLp.rightMargin = dp(11);
        insightIconBox.setLayoutParams(iiLp);
        ivInsightIcon = new ImageView(this);
        ivInsightIcon.setLayoutParams(new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        insightIconBox.addView(ivInsightIcon);
        insightCard.addView(insightIconBox);

        LinearLayout insTextCol = new LinearLayout(this);
        insTextCol.setOrientation(LinearLayout.VERTICAL);
        insTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvInsightTitle = makeText("Todo en orden este mes", 13.5f, theme.ink, true);
        tvInsightSub = makeText("Desliza hacia abajo para actualizar tu ritmo.", 12, theme.muted, false);
        insTextCol.addView(tvInsightTitle);
        insTextCol.addView(tvInsightSub);
        insightCard.addView(insTextCol);
        wrap.addView(insightCard);

        // 3. 3 Key Quick Actions Grid (Gasto | Ingreso | Alertas — centered 50x50dp tiles)
        LinearLayout quickGrid = new LinearLayout(this);
        quickGrid.setOrientation(LinearLayout.HORIZONTAL);
        quickGrid.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams qgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qgLp.topMargin = dp(14);
        quickGrid.setLayoutParams(qgLp);

        quickGrid.addView(makeQuickAction("Gasto", R.drawable.ic_norte_minus, false, v -> openQuickCapture("gasto")));
        quickGrid.addView(makeQuickAction("Ingreso", R.drawable.ic_norte_plus, false, v -> openQuickCapture("ingreso")));
        quickGrid.addView(makeQuickAction("Alertas", R.drawable.ic_norte_bell, true, v -> showNotificationsPanelDialog()));
        wrap.addView(quickGrid);

        // 4. Ritmo del mes card (10dp progress bar) + Histórico 2 años / Asesor de Parámetros
        wrap.addView(makeSectionHeader("Ritmo del mes", "Histórico 2 años", v -> showHistoryAndAdvisorDialog()));
        LinearLayout monthCard = makeCard(theme.surface, theme.line, 20);
        LinearLayout mTop = new LinearLayout(this);
        mTop.setOrientation(LinearLayout.HORIZONTAL);
        mTop.setGravity(Gravity.BOTTOM);
        tvMonthSpent = makeText("$0", 22, theme.ink, true);
        NorteTheme.applyTabular(tvMonthSpent);
        applyAutoShrinkSingleLine(tvMonthSpent, 15, 22);
        tvMonthSpent.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvMonthOf = makeText("de $0", 12, theme.muted, false);
        NorteTheme.applyTabular(tvMonthOf);
        tvMonthOf.setSingleLine(true);
        mTop.addView(tvMonthSpent);
        mTop.addView(tvMonthOf);
        monthCard.addView(mTop);

        pbMonthPace = makeBar(theme.primary, 10);
        setTopMargin(pbMonthPace, 10);
        monthCard.addView(pbMonthPace);

        LinearLayout mFoot = new LinearLayout(this);
        mFoot.setOrientation(LinearLayout.HORIZONTAL);
        setTopMargin(mFoot, 9);
        tvMonthLeft = makeText("Libre: $0", 12, theme.ink, true);
        NorteTheme.applyTabular(tvMonthLeft);
        tvMonthLeft.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvMonthPct = makeText("0% usado", 12, theme.muted, false);
        NorteTheme.applyTabular(tvMonthPct);
        mFoot.addView(tvMonthLeft);
        mFoot.addView(tvMonthPct);
        monthCard.addView(mFoot);
        wrap.addView(monthCard);

        // 4b. Smart Budget Parameter Advisor Card (appears automatically when adjustments are suggested)
        advisorCard = makeCard(theme.primarySoft, theme.alphaColor(theme.primary, 105), 18);
        setTopMargin(advisorCard, 10);
        advisorCard.setOnClickListener(v -> showHistoryAndAdvisorDialog());
        TextView advHdr = makeText("Sugerencia para equilibrar tu presupuesto", 13.5f, theme.primary, true);
        advisorCard.addView(advHdr);
        tvAdvisorSummary = makeText("", 12, theme.ink2, false);
        tvAdvisorSummary.setPadding(0, dp(4), 0, dp(10));
        advisorCard.addView(tvAdvisorSummary);
        TextView btnOpenAdv = makePill("Revisar y ajustar parámetros", theme.primary, theme.onPrimary, Color.TRANSPARENT);
        LinearLayout.LayoutParams advBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        advBtnLp.gravity = Gravity.START;
        btnOpenAdv.setLayoutParams(advBtnLp);
        btnOpenAdv.setOnClickListener(v -> showHistoryAndAdvisorDialog());
        advisorCard.addView(btnOpenAdv);
        advisorCard.setVisibility(View.GONE);
        wrap.addView(advisorCard);

        // 5. Metas de ahorro (ProgressRingView 72x72dp)
        wrap.addView(makeSectionHeader("Metas de ahorro", "+ Nueva", v -> showGoalDialog(null)));
        goalsContainer = new LinearLayout(this);
        goalsContainer.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(goalsContainer);

        // 6. Inversiones Projection Card
        wrap.addView(makeSectionHeader("Inversiones proyectadas", "+ Agregar / Ajustar", v -> showInvestmentDialog(null)));
        LinearLayout invCard = makeCard(theme.surface, theme.line, 20);
        inversionesContainer = new LinearLayout(this);
        inversionesContainer.setOrientation(LinearLayout.VERTICAL);
        invCard.addView(inversionesContainer);
        wrap.addView(invCard);

        // 7. Donut Chart Card
        wrap.addView(makeSectionHeader("Distribución de gastos", null, null));
        LinearLayout donutCard = makeCard(theme.surface, theme.line, 20);
        LinearLayout donutRow = new LinearLayout(this);
        donutRow.setOrientation(LinearLayout.HORIZONTAL);
        donutRow.setGravity(Gravity.CENTER_VERTICAL);

        donutChart = new ChartsView.DonutChartView(this);
        donutChart.applyTheme(theme);
        donutChart.setLayoutParams(new LinearLayout.LayoutParams(dp(136), dp(136)));
        donutRow.addView(donutChart);

        donutLegend = new LinearLayout(this);
        donutLegend.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dlLp.leftMargin = dp(14);
        donutLegend.setLayoutParams(dlLp);
        donutRow.addView(donutLegend);
        donutCard.addView(donutRow);
        wrap.addView(donutCard);

        // 8. Monthly Budget Progress Card
        wrap.addView(makeSectionHeader("Presupuesto mensual", null, null));
        LinearLayout presCard = makeCard(theme.surface, theme.line, 20);
        budgetListContainer = new LinearLayout(this);
        budgetListContainer.setOrientation(LinearLayout.VERTICAL);
        presCard.addView(budgetListContainer);
        wrap.addView(presCard);

        return wrap;
    }

    private LinearLayout buildCreditosTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable heroBg = new GradientDrawable();
        heroBg.setColor(theme.hero);
        heroBg.setCornerRadius(dp(22));
        hero.setBackground(heroBg);
        setTopMargin(hero, 8);

        hero.addView(makeText("Pago para no generar intereses", 12.5f, theme.heroMuted, false));
        tvCredNoInteres = makeText("$0.00", 29, theme.heroFg, true);
        NorteTheme.applyTabular(tvCredNoInteres);
        applyAutoShrinkSingleLine(tvCredNoInteres, 18, 29);
        tvCredNoInteres.setPadding(0, dp(4), 0, dp(4));
        hero.addView(tvCredNoInteres);

        tvCredMeta = makeText("Deuda total: $0 · Disponible: $0", 12, theme.heroMuted, false);
        NorteTheme.applyTabular(tvCredMeta);
        hero.addView(tvCredMeta);

        pbCredGlobal = makeBar(theme.primary, 8);
        setTopMargin(pbCredGlobal, 12);
        hero.addView(pbCredGlobal);
        wrap.addView(hero);

        wrap.addView(makeSectionHeader("Tus tarjetas", "+ Agregar tarjeta", v -> showUpsertCreditCardDialog(null)));
        creditCardsContainer = new LinearLayout(this);
        creditCardsContainer.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(creditCardsContainer);

        return wrap;
    }

    private LinearLayout buildGraficosTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // Android pill segmented control (Gastos | Ingresos)
        LinearLayout segWrap = new LinearLayout(this);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setPadding(dp(3), dp(3), dp(3), dp(3));
        GradientDrawable segBg = new GradientDrawable();
        segBg.setColor(Color.TRANSPARENT);
        segBg.setCornerRadius(dp(999));
        segBg.setStroke(dp(1), theme.line);
        segWrap.setBackground(segBg);
        setTopMargin(segWrap, 8);

        segGastos = makeSegButton("Gastos");
        segGastos.setOnClickListener(v -> {
            analyticsMode = 0;
            renderChartsTab(currentState.optJSONObject("presupuesto"));
        });
        segIngresos = makeSegButton("Ingresos");
        segIngresos.setOnClickListener(v -> {
            analyticsMode = 1;
            renderChartsTab(currentState.optJSONObject("presupuesto"));
        });
        segWrap.addView(segGastos);
        segWrap.addView(segIngresos);
        wrap.addView(segWrap);

        // Summary card (sum-card)
        LinearLayout sumCard = makeCard(theme.surface, theme.line, 20);
        setTopMargin(sumCard, 12);
        tvSumCardLabel = makeMonoLabel("TOTAL DE GASTOS DEL MES");
        sumCard.addView(tvSumCardLabel);
        tvSumCardBig = makeText("$0.00", 27, theme.ink, true);
        NorteTheme.applyTabular(tvSumCardBig);
        applyAutoShrinkSingleLine(tvSumCardBig, 18, 27);
        tvSumCardBig.setPadding(0, dp(3), 0, dp(3));
        sumCard.addView(tvSumCardBig);
        tvSumCardDelta = makeText("", 12, theme.muted, false);
        NorteTheme.applyTabular(tvSumCardDelta);
        sumCard.addView(tvSumCardDelta);
        wrap.addView(sumCard);

        // 4-Week Bar Chart
        wrap.addView(makeSectionHeader("Últimas 4 semanas", null, null));
        LinearLayout weekCard = makeCard(theme.surface, theme.line, 20);
        weeklyBarChart = new ChartsView.WeeklyBarChartView(this);
        weeklyBarChart.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(138)));
        weekCard.addView(weeklyBarChart);
        tvWeekHint = makeText("La barra ámbar indica la semana actual", 11.5f, theme.muted, false);
        tvWeekHint.setPadding(0, dp(6), 0, 0);
        weekCard.addView(tvWeekHint);
        wrap.addView(weekCard);

        // Daily 7-Day Bar Chart
        wrap.addView(makeSectionHeader("Ritmo diario (últimos 7 días activos)", null, null));
        LinearLayout barCard = makeCard(theme.surface, theme.line, 20);
        dailyBarChart = new ChartsView.DailyBarChartView(this);
        dailyBarChart.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(168)));
        barCard.addView(dailyBarChart);
        tvDailyHint = makeText("La barra en ámbar resalta el día pico", 11.5f, theme.muted, false);
        tvDailyHint.setPadding(0, dp(4), 0, 0);
        barCard.addView(tvDailyHint);
        wrap.addView(barCard);

        // Top Categories with %
        wrap.addView(makeSectionHeader("Por categoría", null, null));
        LinearLayout rankCard = makeCard(theme.surface, theme.line, 20);
        topCatsContainer = new LinearLayout(this);
        topCatsContainer.setOrientation(LinearLayout.VERTICAL);
        rankCard.addView(topCatsContainer);
        wrap.addView(rankCard);

        return wrap;
    }

    private LinearLayout buildMovimientosTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // Pill Search Bar (radius 999dp, --surface-2, height 44dp) with clear 'x'
        FrameLayout searchWrap = new FrameLayout(this);
        GradientDrawable sBg = new GradientDrawable();
        sBg.setColor(theme.surface2);
        sBg.setCornerRadius(dp(999));
        searchWrap.setBackground(sBg);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        swLp.topMargin = dp(8);
        searchWrap.setLayoutParams(swLp);

        ImageView searchIv = new ImageView(this);
        searchIv.setImageResource(R.drawable.ic_norte_search);
        searchIv.setColorFilter(theme.muted);
        FrameLayout.LayoutParams siLp = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER_VERTICAL | Gravity.START);
        siLp.leftMargin = dp(14);
        searchIv.setLayoutParams(siLp);
        searchWrap.addView(searchIv);

        etSearch = new EditText(this);
        etSearch.setHint("Buscar movimiento...");
        etSearch.setHintTextColor(theme.muted);
        etSearch.setTextColor(theme.ink);
        etSearch.setTypeface(NorteTheme.sansRegular(this));
        etSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        etSearch.setSingleLine(true);
        etSearch.setBackgroundColor(Color.TRANSPARENT);
        etSearch.setPadding(dp(40), 0, dp(44), 0);
        etSearch.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.US);
                btnSearchClear.setVisibility(filterQuery.isEmpty() ? View.GONE : View.VISIBLE);
                renderMovementsOnly();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        searchWrap.addView(etSearch);

        btnSearchClear = new FrameLayout(this);
        btnSearchClear.setLayoutParams(new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER_VERTICAL | Gravity.END));
        ImageView clearIv = new ImageView(this);
        clearIv.setImageResource(R.drawable.ic_norte_close);
        clearIv.setColorFilter(theme.muted);
        clearIv.setLayoutParams(new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        btnSearchClear.addView(clearIv);
        btnSearchClear.setVisibility(View.GONE);
        btnSearchClear.setOnClickListener(v -> etSearch.setText(""));
        searchWrap.addView(btnSearchClear);
        wrap.addView(searchWrap);

        // Scrollable Horizontal Filter Chips
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        csLp.topMargin = dp(10);
        chipScroll.setLayoutParams(csLp);
        movChipRow = new LinearLayout(this);
        movChipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipScroll.addView(movChipRow);
        wrap.addView(chipScroll);

        // Mini-stats grid (Gastos | Ingresos)
        LinearLayout miniGrid = new LinearLayout(this);
        miniGrid.setOrientation(LinearLayout.HORIZONTAL);
        setTopMargin(miniGrid, 12);

        LinearLayout miniG = makeCard(theme.surface, theme.line, 18);
        miniG.setPadding(dp(12), dp(10), dp(12), dp(10));
        miniG.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        miniG.addView(makeDotLabel("Gastos", theme.ink));
        tvMiniGastos = makeText("$0.00", 16, theme.ink, true);
        NorteTheme.applyTabular(tvMiniGastos);
        applyAutoShrinkSingleLine(tvMiniGastos, 12, 16);
        tvMiniGastos.setPadding(0, dp(2), 0, 0);
        miniG.addView(tvMiniGastos);

        LinearLayout miniI = makeCard(theme.surface, theme.line, 18);
        miniI.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams miLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        miLp.leftMargin = dp(8);
        miniI.setLayoutParams(miLp);
        miniI.addView(makeDotLabel("Ingresos", theme.positive));
        tvMiniIngresos = makeText("$0.00", 16, theme.positive, true);
        NorteTheme.applyTabular(tvMiniIngresos);
        applyAutoShrinkSingleLine(tvMiniIngresos, 12, 16);
        tvMiniIngresos.setPadding(0, dp(2), 0, 0);
        miniI.addView(tvMiniIngresos);

        miniGrid.addView(miniG);
        miniGrid.addView(miniI);
        wrap.addView(miniGrid);

        movementsContainer = new LinearLayout(this);
        movementsContainer.setOrientation(LinearLayout.VERTICAL);
        setTopMargin(movementsContainer, 6);
        wrap.addView(movementsContainer);

        return wrap;
    }

    private void switchTab(int idx) {
        activeTab = idx;
        panelResumen.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        panelCreditos.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        panelGraficos.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);
        panelMovs.setVisibility(idx == 3 ? View.VISIBLE : View.GONE);

        for (int i = 0; i < 4; i++) {
            boolean sel = (i == idx);
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(dp(14));
            pill.setColor(sel ? theme.primarySoft : Color.TRANSPARENT);
            navPillBgs[i].setBackground(pill);
            navIcons[i].setColorFilter(sel ? theme.primary : theme.muted);
            navLabels[i].setTextColor(sel ? theme.primary : theme.muted);
            navLabels[i].setTypeface(sel ? NorteTheme.sansSemiBold(this) : NorteTheme.sansMedium(this));
        }
        if (mainScroll != null) {
            mainScroll.scrollTo(0, 0);
        }
    }

    private void renderState() {
        if (currentState == null) return;
        boolean configured = FinanceStore.isConfigured(this);
        setupBanner.setVisibility(configured ? View.GONE : View.VISIBLE);

        String activeSheet = currentState.optString("activeSheet", "Datos");
        String updatedAt = currentState.optString("updatedAt", "");
        btnSheetPicker.setText(activeSheet + " ▾");
        if (FinanceStore.hasCloudSession(this)) {
            int outbox = FinanceStore.getOfflineOutboxCount(this);
            tvSubtitle.setText(outbox > 0
                    ? ("Cola offline (" + outbox + ") · " + updatedAt)
                    : ("Nube · " + updatedAt));
        } else {
            tvSubtitle.setText(configured ? ("Actualizado " + updatedAt) : "Vista previa · Inicia sesión");
        }

        JSONObject pres = currentState.optJSONObject("presupuesto");
        renderHeroAndAccounts();
        renderInsightCard(pres);
        renderMonthPace(pres);
        renderAdvisorCard();
        renderSavingsGoals();
        renderInversionesCard();
        renderDonutAndBudget(pres);
        renderCreditosTab();
        renderChartsTab(pres);
        renderMovChips();
        renderMovementsOnly();
        updateNotifIndicators();
    }

    private void renderAdvisorCard() {
        if (advisorCard == null) return;
        JSONObject adv = currentState != null ? currentState.optJSONObject("asesorPresupuesto") : null;
        if (adv != null && adv.optBoolean("tieneSugerencias", false)) {
            String resumen = adv.optString("resumen", "");
            tvAdvisorSummary.setText(resumen);
            advisorCard.setVisibility(View.VISIBLE);
        } else {
            advisorCard.setVisibility(View.GONE);
        }
    }

    private void showHistoryAndAdvisorDialog() {
        if (currentState == null) return;
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(10));
        sv.addView(box);

        final AlertDialog[] holder = new AlertDialog[1];
        JSONObject adv = currentState.optJSONObject("asesorPresupuesto");
        JSONArray sugs = adv != null ? adv.optJSONArray("sugerencias") : null;
        final JSONArray proposedCats = adv != null ? adv.optJSONArray("categoriasPropuestas") : null;

        // 1. Sección: Asesor de Parámetros (sin afectar tu economía)
        box.addView(makeMonoLabel("ASESOR DE PARÁMETROS · ECONOMÍA SALUDABLE"));
        LinearLayout advBox = makeCard(theme.surface2, theme.line, 16);
        setTopMargin(advBox, 6);

        if (adv != null) {
            double pAct = adv.optDouble("presupuestoActual", 0);
            double pSug = adv.optDouble("presupuestoSugerido", pAct);
            double ingProm = adv.optDouble("ingresoPromedio", 0);
            String resTxt = adv.optString("resumen", "Tus parámetros actuales cubren tu ritmo mensual.");
            advBox.addView(makeText(resTxt, 12.5f, theme.ink, false));

            String kpiLine = "Presupuesto actual: " + FinanceStore.formatMxn(pAct)
                    + " → Sugerido: " + FinanceStore.formatMxn(pSug);
            if (ingProm > 0) {
                kpiLine += "\nIngreso promedio: " + FinanceStore.formatMxn(ingProm)
                        + " (margen libre protegido: " + FinanceStore.formatMxn(Math.max(0, ingProm - pSug)) + ")";
            }
            TextView tvKpi = makeText(kpiLine, 11.5f, theme.muted, false);
            NorteTheme.applyTabular(tvKpi);
            tvKpi.setPadding(0, dp(6), 0, dp(4));
            advBox.addView(tvKpi);

            if (sugs != null && sugs.length() > 0) {
                for (int i = 0; i < sugs.length(); i++) {
                    JSONObject s = sugs.optJSONObject(i);
                    if (s == null) continue;
                    LinearLayout sRow = makeCard(theme.surface, theme.line, 12);
                    sRow.setPadding(dp(11), dp(9), dp(11), dp(9));
                    setTopMargin(sRow, 7);

                    double dif = s.optDouble("diferencia", 0);
                    String sign = dif >= 0 ? "+" : "";
                    TextView sTitle = makeText(
                            s.optString("categoria", "") + "  (" + sign + FinanceStore.formatMxn(dif) + ")",
                            12.5f, dif > 0 ? theme.primary : theme.positive, true);
                    NorteTheme.applyTabular(sTitle);
                    sRow.addView(sTitle);

                    TextView sNums = makeText(
                            "Actual: " + FinanceStore.formatMxn(s.optDouble("actual", 0))
                                    + " → Sugerido: " + FinanceStore.formatMxn(s.optDouble("sugerido", 0)),
                            11.5f, theme.ink2, false);
                    NorteTheme.applyTabular(sNums);
                    sRow.addView(sNums);

                    TextView sWhy = makeText(s.optString("motivo", ""), 11f, theme.muted, false);
                    sWhy.setPadding(0, dp(2), 0, 0);
                    sRow.addView(sWhy);
                    advBox.addView(sRow);
                }

                if (proposedCats != null && proposedCats.length() > 0 && FinanceStore.hasCloudSession(this)) {
                    TextView btnApply = makePill("Aplicar parámetros sugeridos", theme.primary, theme.onPrimary, Color.TRANSPARENT);
                    btnApply.setPadding(dp(18), dp(10), dp(18), dp(10));
                    LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    apLp.topMargin = dp(10);
                    btnApply.setLayoutParams(apLp);
                    btnApply.setOnClickListener(v -> {
                        if (holder[0] != null) holder[0].dismiss();
                        sendApplyBudgetAdjustments(proposedCats);
                    });
                    advBox.addView(btnApply);
                }
            }
        } else {
            advBox.addView(makeText("Al cerrar cada mes y acumular historial en tu cuenta en la nube, aquí recibirás sugerencias automáticas para ajustar tus categorías sin comprometer tu liquidez.", 12, theme.muted, false));
        }
        box.addView(advBox);

        // 2. Sección: Histórico Mensual (Retención automática máxima de 2 años / 24 meses)
        TextView histHdr = makeMonoLabel("HISTÓRICO MENSUAL (MÁX. 2 AÑOS · 24 MESES)");
        histHdr.setPadding(0, dp(14), 0, 0);
        box.addView(histHdr);

        TextView histNote = makeText("Al cambiar de mes tu presupuesto arranca limpio en $0 conservando tu liquidez real, tarjetas e inversiones. Se guardan automáticamente hasta 24 meses y lo más antiguo se depura solo.", 11.5f, theme.muted, false);
        histNote.setPadding(0, dp(4), 0, dp(6));
        box.addView(histNote);

        JSONArray hist = currentState.optJSONArray("historialMensual");
        if (hist != null && hist.length() > 0) {
            String activeLabel = currentState.optString("activeSheet", "");
            for (int i = 0; i < hist.length(); i++) {
                JSONObject h = hist.optJSONObject(i);
                if (h == null) continue;
                final String label = h.optString("label", "");
                boolean cerrado = h.optBoolean("cerrado", false);
                double ing = h.optDouble("ingresos", 0);
                double gas = h.optDouble("gastosOperativos", 0);
                double aho = h.optDouble("ahorroNeto", ing - gas);
                int nMovs = h.optInt("numMovimientos", 0);

                boolean isSelected = label.equalsIgnoreCase(activeLabel);
                LinearLayout hCard = makeCard(theme.surface2, isSelected ? theme.primary : theme.line, 14);
                hCard.setPadding(dp(13), dp(10), dp(13), dp(10));
                setTopMargin(hCard, 7);

                LinearLayout topRow = new LinearLayout(this);
                topRow.setOrientation(LinearLayout.HORIZONTAL);
                topRow.setGravity(Gravity.CENTER_VERTICAL);
                TextView mTitle = makeText(label, 13.5f, theme.ink, true);
                mTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                topRow.addView(mTitle);

                TextView badge = makePill(
                        cerrado ? "Cerrado ✓" : "Mes en curso",
                        cerrado ? theme.surface : theme.primarySoft,
                        cerrado ? theme.muted : theme.primary,
                        theme.line);
                badge.setPadding(dp(10), dp(4), dp(10), dp(4));
                badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                topRow.addView(badge);
                hCard.addView(topRow);

                TextView mStats = makeText(
                        "Gastos: " + FinanceStore.formatMxn(gas)
                                + "  ·  Ingresos: " + FinanceStore.formatMxn(ing)
                                + "\nBalance mensual: " + (aho >= 0 ? "+" : "") + FinanceStore.formatMxn(aho)
                                + " (" + nMovs + " movs) · Toca para abrir",
                        11.5f, aho >= 0 ? theme.ink2 : theme.negative, false);
                NorteTheme.applyTabular(mStats);
                mStats.setPadding(0, dp(4), 0, 0);
                hCard.addView(mStats);

                hCard.setOnClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    FinanceStore.setSelectedSheet(this, label);
                    if (FinanceStore.isConfigured(this)) {
                        syncFromSheet(label, true);
                    }
                });
                box.addView(hCard);
            }
        } else {
            JSONArray sheets = currentState.optJSONArray("sheets");
            int total = sheets != null ? Math.min(24, sheets.length()) : 0;
            for (int i = 0; i < total; i++) {
                final String label = sheets.optString(i, "");
                if (label.isEmpty()) continue;
                LinearLayout hCard = makeCard(theme.surface2, theme.line, 14);
                setTopMargin(hCard, 6);
                hCard.addView(makeText(label + " · Toca para consultar", 13, theme.ink, true));
                hCard.setOnClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    FinanceStore.setSelectedSheet(this, label);
                    if (FinanceStore.isConfigured(this)) syncFromSheet(label, true);
                });
                box.addView(hCard);
            }
        }

        holder[0] = showStyledDialog(makeDialogBuilder()
                .setTitle("Histórico 2 años y Asesor")
                .setView(sv)
                .setNegativeButton("Cerrar", null));
    }

    private void sendApplyBudgetAdjustments(final JSONArray proposedCats) {
        final String sheet = currentState != null ? currentState.optString("activeSheet", "auto") : "auto";
        tvSubtitle.setText("Actualizando parámetros...");
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("action", "applyBudgetAdjustments");
                payload.put("sheet", sheet);
                payload.put("categories", proposedCats);
                final JSONObject res = FinanceStore.sendAction(getApplicationContext(), payload);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(getApplicationContext());
                mainHandler.post(() -> {
                    if (res.optBoolean("ok", false)) {
                        currentState = res;
                        renderState();
                        Toast.makeText(MainActivity.this,
                                res.optString("message", "Parámetros actualizados ✓"), Toast.LENGTH_LONG).show();
                    } else {
                        renderState();
                        Toast.makeText(MainActivity.this,
                                res.optString("error", "No se pudieron aplicar los parámetros"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> {
                    renderState();
                    Toast.makeText(MainActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void renderHeroAndAccounts() {
        boolean hidden = FinanceStore.isBalanceHidden(this);
        ivEyeIcon.setImageResource(hidden ? R.drawable.ic_norte_eye_off : R.drawable.ic_norte_eye);

        JSONObject liq = currentState.optJSONObject("liquidez");
        double liqTotal = liq != null ? liq.optDouble("total", 0) : 0;
        tvHeroBalance.setText(hidden ? "••••••" : FinanceStore.formatMxn(liqTotal));

        JSONObject pres = currentState.optJSONObject("presupuesto");
        double pRest = pres != null ? pres.optDouble("restante", 0) : 0;
        tvHeroSub.setText(hidden ? "Saldos ocultos" : ("Libre este mes: " + FinanceStore.formatMxn(pRest)));

        // Delta % pill: net savings rate if incomes > 0, else remaining budget %
        double ingMes = computeMonthlyTotal("ingreso");
        double gasMes = computeMonthlyTotal("gasto");
        String deltaTxt;
        if (ingMes > 0) {
            double rate = ((ingMes - gasMes) / ingMes) * 100.0;
            deltaTxt = String.format(Locale.US, "%s%.0f%% neto", rate >= 0 ? "+" : "", rate);
        } else if (pres != null && pres.optDouble("inicial", 0) > 0) {
            double leftPct = (pRest / pres.optDouble("inicial", 1)) * 100.0;
            deltaTxt = String.format(Locale.US, "%.0f%% libre", leftPct);
        } else {
            deltaTxt = "Sin flujo";
        }
        tvHeroDelta.setText(deltaTxt);

        // Sparkline from daily cumulative balance flow of movimientos
        sparklineView.setData(buildSparklineSeries(liqTotal));

        // Account pills inside hero
        accountPillsRow.removeAllViews();
        if (liq != null) {
            JSONArray cuentas = liq.optJSONArray("cuentas");
            if (cuentas != null) {
                for (int i = 0; i < cuentas.length(); i++) {
                    JSONObject c = cuentas.optJSONObject(i);
                    if (c == null) continue;
                    LinearLayout pill = new LinearLayout(this);
                    pill.setOrientation(LinearLayout.VERTICAL);
                    pill.setPadding(dp(12), dp(8), dp(12), dp(8));
                    GradientDrawable pg = new GradientDrawable();
                    pg.setColor(Color.argb(24, 248, 250, 252));
                    pg.setCornerRadius(dp(12));
                    pill.setBackground(pg);
                    if (i > 0) {
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        lp.leftMargin = dp(8);
                        pill.setLayoutParams(lp);
                    }
                    pill.addView(makeText(c.optString("nombre", ""), 10.5f, theme.heroMuted, false));
                    TextView amt = makeText(hidden ? "••••" : FinanceStore.formatMxn(c.optDouble("monto", 0)),
                            13, theme.heroFg, true);
                    NorteTheme.applyTabular(amt);
                    pill.addView(amt);
                    accountPillsRow.addView(pill);
                }
            }
        }
    }

    private double[] buildSparklineSeries(double currentTotal) {
        JSONArray movs = currentState.optJSONArray("movimientos");
        TreeMap<String, Double> netByDay = new TreeMap<>();
        if (movs != null) {
            for (int i = 0; i < movs.length(); i++) {
                JSONObject m = movs.optJSONObject(i);
                if (m == null) continue;
                String day = normalizeDayKey(m.optString("fechaIso", m.optString("fecha", "")));
                if (day.isEmpty()) continue;
                double amt = m.optDouble("monto", 0);
                boolean isInc = "ingreso".equalsIgnoreCase(m.optString("tipo"));
                Double prev = netByDay.get(day);
                netByDay.put(day, (prev == null ? 0 : prev) + (isInc ? amt : -amt));
            }
        }
        if (netByDay.isEmpty()) {
            return new double[]{currentTotal, currentTotal};
        }
        List<Double> deltas = new ArrayList<>(netByDay.values());
        double totalDelta = 0;
        for (double d : deltas) totalDelta += d;
        double running = currentTotal - totalDelta;
        double[] series = new double[deltas.size() + 1];
        series[0] = running;
        for (int i = 0; i < deltas.size(); i++) {
            running += deltas.get(i);
            series[i + 1] = running;
        }
        return series;
    }

    private void renderInsightCard(JSONObject pres) {
        boolean warn = false;
        String title = "Buen ritmo financiero";
        String sub = "Tus categorías están bajo control este mes.";

        // Check nearest credit card due within 5 days
        JSONObject cred = currentState.optJSONObject("creditos");
        if (cred != null && cred.optBoolean("disponible", false)) {
            JSONArray tarjetas = cred.optJSONArray("tarjetas");
            if (tarjetas != null) {
                for (int i = 0; i < tarjetas.length(); i++) {
                    JSONObject t = tarjetas.optJSONObject(i);
                    if (t == null) continue;
                    double due = t.optDouble("saldoFecha", 0);
                    int days = t.optInt("diasParaPago", 99);
                    if (due > 0 && days <= 5) {
                        warn = true;
                        title = t.optString("nombre", "Tarjeta") + " vence en " + days + "d";
                        sub = "No generar intereses: " + FinanceStore.formatMxn(due);
                        break;
                    }
                }
            }
        }

        // Check budget alerts if no urgent credit alert
        if (!warn && pres != null) {
            JSONArray alerts = pres.optJSONArray("alertas");
            if (alerts != null && alerts.length() > 0) {
                JSONObject top = alerts.optJSONObject(0);
                if (top != null) {
                    warn = true;
                    String st = top.optString("status", "warning");
                    String name = top.optString("concepto", "");
                    double pct = top.optDouble("pct", 0);
                    title = "exceeded".equals(st)
                            ? (name + " excedió su presupuesto")
                            : (name + " va al " + Math.round(pct) + "% del límite");
                    sub = "Gastado: " + FinanceStore.formatMxn(top.optDouble("actual", 0))
                            + " de " + FinanceStore.formatMxn(top.optDouble("inicial", 0));
                }
            }
        }

        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setCornerRadius(dp(12));
        boxBg.setColor(warn ? theme.accentSoft : theme.positiveSoft);
        insightIconBox.setBackground(boxBg);
        ivInsightIcon.setImageResource(warn ? R.drawable.ic_norte_alert : R.drawable.ic_norte_spark);
        ivInsightIcon.setColorFilter(warn ? theme.accent : theme.positive);
        tvInsightTitle.setText(title);
        tvInsightSub.setText(sub);
    }

    private void renderMonthPace(JSONObject pres) {
        double ini = pres != null ? pres.optDouble("inicial", 0) : 0;
        double act = pres != null ? pres.optDouble("actual", 0) : 0;
        double rest = pres != null ? pres.optDouble("restante", 0) : 0;
        double pct = pres != null ? pres.optDouble("pct", 0) : 0;

        tvMonthSpent.setText(FinanceStore.formatMxn(act));
        tvMonthOf.setText("de " + FinanceStore.formatMxn(ini));
        tvMonthLeft.setText("Libre: " + FinanceStore.formatMxn(rest));
        tvMonthLeft.setTextColor(rest < 0 ? theme.negative : theme.ink);
        tvMonthPct.setText(Math.round(pct) + "% usado");

        int barColor = rest < 0 ? theme.negative : (pct >= 80 ? theme.accent : theme.primary);
        setBarProgress(pbMonthPace, (int) Math.round(Math.max(0, Math.min(100, pct))), barColor);
    }

    private void renderSavingsGoals() {
        goalsContainer.removeAllViews();
        JSONArray goals = FinanceStore.getSavingsGoals(this);
        for (int i = 0; i < goals.length(); i++) {
            final JSONObject g = goals.optJSONObject(i);
            if (g == null) continue;
            final int index = i;
            String nombre = g.optString("nombre", "Meta");
            double actual = g.optDouble("actual", 0);
            double meta = Math.max(1, g.optDouble("meta", 1));
            String nota = g.optString("nota", "Toca para actualizar");
            float pct = (float) Math.min(100.0, Math.max(0.0, (actual / meta) * 100.0));

            LinearLayout card = makeCard(theme.surface, theme.line, 20);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            if (i > 0) setTopMargin(card, 8);

            ChartsView.ProgressRingView ring = new ChartsView.ProgressRingView(this);
            ring.applyTheme(theme, pct >= 100f ? theme.positive : theme.primary);
            ring.setProgressPct(pct);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(dp(72), dp(72));
            rLp.rightMargin = dp(14);
            ring.setLayoutParams(rLp);
            card.addView(ring);

            LinearLayout main = new LinearLayout(this);
            main.setOrientation(LinearLayout.VERTICAL);
            main.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            main.addView(makeText(nombre, 14.5f, theme.ink, true));
            TextView vals = makeText(FinanceStore.formatMxn(actual) + " / " + FinanceStore.formatMxn(meta),
                    13, theme.ink2, false);
            NorteTheme.applyTabular(vals);
            vals.setPadding(0, dp(3), 0, dp(2));
            main.addView(vals);
            main.addView(makeText(nota + " · Toca para editar", 11.5f, theme.muted, false));
            card.addView(main);

            card.setOnClickListener(v -> showGoalDialog(index));
            goalsContainer.addView(card);
        }
    }

    private void showGoalDialog(final Integer editIndex) {
        final JSONArray goals = FinanceStore.getSavingsGoals(this);
        JSONObject existing = (editIndex != null && editIndex >= 0 && editIndex < goals.length())
                ? goals.optJSONObject(editIndex) : null;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));

        box.addView(makeText("Nombre de la meta:", 12, theme.ink2, true));
        final EditText etName = makeDialogInput(
                "Nombre de la meta (ej. Viaje, Fondo)",
                existing != null ? existing.optString("nombre", "") : "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
                true);
        box.addView(etName);

        TextView lblAct = makeText("Monto ahorrado actual ($ MXN):", 12, theme.ink2, true);
        lblAct.setPadding(0, dp(8), 0, 0);
        box.addView(lblAct);
        final EditText etActual = makeDialogInput(
                "0",
                existing != null ? String.format(Locale.US, "%.0f", existing.optDouble("actual", 0)) : "",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                true);
        box.addView(etActual);

        TextView lblMeta = makeText("Monto objetivo ($ MXN):", 12, theme.ink2, true);
        lblMeta.setPadding(0, dp(8), 0, 0);
        box.addView(lblMeta);
        final EditText etMeta = makeDialogInput(
                "10000",
                existing != null ? String.format(Locale.US, "%.0f", existing.optDouble("meta", 10000)) : "",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                true);
        box.addView(etMeta);

        AlertDialog.Builder b = makeDialogBuilder()
                .setTitle(existing == null ? "Nueva meta de ahorro" : "Editar meta")
                .setView(box)
                .setPositiveButton("Guardar", (d, w) -> {
                    String name = etName.getText().toString().trim();
                    if (name.isEmpty()) name = "Meta de ahorro";
                    double act = parseSafeDouble(etActual.getText().toString());
                    double tgt = Math.max(1, parseSafeDouble(etMeta.getText().toString()));
                    try {
                        JSONObject obj = new JSONObject()
                                .put("id", existing != null ? existing.optString("id") : ("goal-" + System.currentTimeMillis()))
                                .put("nombre", name)
                                .put("actual", act)
                                .put("meta", tgt)
                                .put("nota", act >= tgt ? "Meta completada ✓" : (FinanceStore.hasCloudSession(this) ? "Sincronizada en tu cuenta" : "Meta local"));
                        if (editIndex != null && editIndex >= 0 && editIndex < goals.length()) {
                            goals.put(editIndex, obj);
                        } else {
                            goals.put(obj);
                        }
                        FinanceStore.saveSavingsGoals(this, goals);
                        renderSavingsGoals();
                        syncSavingsGoalsIfCloud(goals);
                    } catch (JSONException ignored) {
                    }
                })
                .setNegativeButton("Cancelar", null);
        if (existing != null) {
            b.setNeutralButton("Eliminar", (d, w) -> {
                JSONArray next = new JSONArray();
                for (int i = 0; i < goals.length(); i++) {
                    if (i != editIndex) next.put(goals.opt(i));
                }
                FinanceStore.saveSavingsGoals(this, next);
                renderSavingsGoals();
                syncSavingsGoalsIfCloud(next);
            });
        }
        showStyledDialog(b);
    }

    private void syncSavingsGoalsIfCloud(final JSONArray goals) {
        if (!FinanceStore.hasCloudSession(this)) return;
        final android.content.Context appCtx = getApplicationContext();
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("action", "saveSavingsGoals");
                payload.put("goals", goals);
                final JSONObject res = FinanceStore.sendAction(appCtx, payload);
                mainHandler.post(() -> {
                    if (res.optBoolean("ok", false)) {
                        currentState = res;
                        renderState();
                    }
                });
            } catch (Exception ignored) {
            }
        });
    }

    private void renderInversionesCard() {
        inversionesContainer.removeAllViews();
        JSONObject inv = currentState.optJSONObject("inversiones");
        JSONArray cuentas = inv != null ? inv.optJSONArray("cuentas") : null;

        if (cuentas == null || cuentas.length() == 0) {
            String msg = (FinanceStore.hasCloudSession(this) || !FinanceStore.isConfigured(this))
                    ? "Aún no tienes inversiones registradas. Toca '+ Agregar / Ajustar' para proyectar rendimientos de Cetes, GBM, Nu u otro instrumento."
                    : "Actualiza Code.gs en Apps Script para ver la proyección automática de Cetes y GBM.";
            inversionesContainer.addView(makeText(msg, 12, theme.muted, false));
            return;
        }

        for (int i = 0; i < cuentas.length(); i++) {
            final JSONObject c = cuentas.optJSONObject(i);
            if (c == null) continue;
            final String nombre = c.optString("nombre", "");
            double tasa = c.optDouble("tasaAnualPct", 0);
            double base = c.optDouble("saldoBase", 0);
            double proyHoy = c.optDouble("saldoProyectadoHoy", base);
            double ganancia = c.optDouble("gananciaAcumulada", 0);
            double mensual = c.optDouble("interesMensual", 0);
            double diario = c.optDouble("interesDiario", 0);
            int dias = c.optInt("diasTranscurridos", 0);
            String fechaBase = c.optString("fechaBase", "");

            LinearLayout row = makeCard(theme.surface2, Color.TRANSPARENT, 14);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            if (i > 0) setTopMargin(row, 8);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = makeText(nombre + " · " + tasa + "% anual", 13, theme.ink, true);
            title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView val = makeText(FinanceStore.formatMxn(proyHoy), 14, theme.positive, true);
            NorteTheme.applyTabular(val);
            top.addView(title);
            top.addView(val);
            row.addView(top);

            TextView tvSub = makeText("Base: " + FinanceStore.formatMxn(base) + " (" + fechaBase + ") · +"
                    + FinanceStore.formatMxn(ganancia) + " en " + dias + "d", 11.5f, theme.muted, false);
            NorteTheme.applyTabular(tvSub);
            tvSub.setPadding(0, dp(3), 0, 0);
            row.addView(tvSub);

            TextView tvRates = makeText("Diario: +" + FinanceStore.formatMxn(diario)
                    + " · Mensual est.: +" + FinanceStore.formatMxn(mensual) + " · Toca para ajustar",
                    11, theme.muted, false);
            NorteTheme.applyTabular(tvRates);
            tvRates.setPadding(0, dp(2), 0, 0);
            row.addView(tvRates);

            row.setOnClickListener(v -> showInvestmentDialog(c));
            inversionesContainer.addView(row);
        }
    }

    private void renderDonutAndBudget(JSONObject pres) {
        donutLegend.removeAllViews();
        budgetListContainer.removeAllViews();

        List<ChartsView.Slice> slices = new ArrayList<>();
        List<JSONObject> activeCats = new ArrayList<>();
        double totalSpentOp = 0;

        if (pres != null) {
            totalSpentOp = pres.optDouble("actual", 0);
            JSONArray cats = pres.optJSONArray("categorias");
            if (cats != null) {
                for (int i = 0; i < cats.length(); i++) {
                    JSONObject c = cats.optJSONObject(i);
                    if (c == null) continue;
                    boolean op = c.optBoolean("operativo", true);
                    double act = c.optDouble("actual", 0);
                    double ini = c.optDouble("inicial", 0);
                    if (op && act > 0) activeCats.add(c);

                    if (ini > 0 || act > 0) {
                        LinearLayout row = new LinearLayout(this);
                        row.setOrientation(LinearLayout.VERTICAL);
                        if (budgetListContainer.getChildCount() > 0) setTopMargin(row, 11);

                        LinearLayout head = new LinearLayout(this);
                        head.setOrientation(LinearLayout.HORIZONTAL);
                        TextView nameTv = makeText(c.optString("concepto", "") + (op ? "" : " · info"), 13, theme.ink, true);
                        nameTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        String right = FinanceStore.formatMxn(act) + (ini > 0 ? " / " + FinanceStore.formatMxn(ini) : "");
                        TextView valTv = makeText(right, 11.5f, theme.muted, false);
                        NorteTheme.applyTabular(valTv);
                        head.addView(nameTv);
                        head.addView(valTv);
                        row.addView(head);

                        if (ini > 0) {
                            String st = c.optString("status", "ok");
                            int color = "exceeded".equals(st) ? theme.negative
                                    : ("warning".equals(st) ? theme.accent : theme.primary);
                            ProgressBar bar = makeBar(color, 6);
                            setTopMargin(bar, 6);
                            setBarProgress(bar, (int) Math.round(Math.min(100, Math.max(0, c.optDouble("pct", 0)))), color);
                            row.addView(bar);
                        }
                        budgetListContainer.addView(row);
                    }
                }
            }
        }

        Collections.sort(activeCats, (a, b) -> Double.compare(b.optDouble("actual", 0), a.optDouble("actual", 0)));
        double otrosSum = 0;
        for (int i = 0; i < activeCats.size(); i++) {
            JSONObject c = activeCats.get(i);
            double v = c.optDouble("actual", 0);
            if (i < 4) {
                slices.add(new ChartsView.Slice(c.optString("concepto", ""), v, theme.chartPalette[i]));
            } else {
                otrosSum += v;
            }
        }
        if (otrosSum > 0) {
            slices.add(new ChartsView.Slice("Otros", otrosSum, theme.chartPalette[4]));
        }

        String centerFmt = totalSpentOp >= 1000
                ? String.format(Locale.US, "$%.1fk", totalSpentOp / 1000.0)
                : String.format(Locale.US, "$%.0f", totalSpentOp);
        donutChart.setData(slices, centerFmt, "GASTADO");

        double sliceTotal = 0;
        for (ChartsView.Slice s : slices) sliceTotal += s.value;
        for (int i = 0; i < slices.size(); i++) {
            ChartsView.Slice s = slices.get(i);
            LinearLayout lr = new LinearLayout(this);
            lr.setOrientation(LinearLayout.HORIZONTAL);
            lr.setGravity(Gravity.CENTER_VERTICAL);
            if (i > 0) setTopMargin(lr, 7);

            View dot = new View(this);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(8), dp(8));
            dLp.rightMargin = dp(8);
            dot.setLayoutParams(dLp);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(s.color);
            dot.setBackground(dg);
            lr.addView(dot);

            TextView name = makeText(s.label, 12.5f, theme.ink, false);
            name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            lr.addView(name);

            int pct = sliceTotal > 0 ? (int) Math.round((s.value / sliceTotal) * 100.0) : 0;
            TextView pctTv = makeText(pct + "%", 12, theme.muted, true);
            NorteTheme.applyTabular(pctTv);
            lr.addView(pctTv);
            donutLegend.addView(lr);
        }
        if (slices.isEmpty()) {
            donutLegend.addView(makeText("Sin gastos registrados aún", 12, theme.muted, false));
        }
    }

    private void renderCreditosTab() {
        creditCardsContainer.removeAllViews();
        JSONObject cred = currentState.optJSONObject("creditos");
        if (cred == null || !cred.optBoolean("disponible", false)) {
            tvCredNoInteres.setText("$0.00");
            tvCredMeta.setText("Actualiza Code.gs en Apps Script para sincronizar la pestaña Creditos.");
            setBarProgress(pbCredGlobal, 0, theme.primary);
            LinearLayout empty = makeCard(theme.surface, theme.line, 20);
            empty.addView(makeText("Cuando actualices Code.gs, aquí verás tus tarjetas, fechas de corte/pago y el pago para no generar intereses.",
                    12.5f, theme.muted, false));
            creditCardsContainer.addView(empty);
            return;
        }

        double noInt = cred.optDouble("totalPagoNoIntereses", 0);
        double deuda = cred.optDouble("totalDeuda", 0);
        double disp = cred.optDouble("totalDisponible", 0);
        double usoPct = cred.optDouble("usoGlobalPct", 0);

        tvCredNoInteres.setText(FinanceStore.formatMxn(noInt));
        tvCredNoInteres.setTextColor(noInt > 0 ? theme.heroFg : theme.heroUp);
        tvCredMeta.setText("Deuda total: " + FinanceStore.formatMxn(deuda)
                + " · Disp.: " + FinanceStore.formatMxn(disp)
                + " (" + Math.round(usoPct) + "% uso)");
        int barColor = usoPct >= 70 ? theme.negative : (usoPct >= 40 ? theme.accent : theme.heroUp);
        setBarProgress(pbCredGlobal, (int) Math.round(Math.min(100, Math.max(0, usoPct))), barColor);

        JSONArray tarjetas = cred.optJSONArray("tarjetas");
        if (tarjetas == null || tarjetas.length() == 0) {
            LinearLayout empty = makeCard(theme.surface, theme.line, 20);
            String emptyMsg = (FinanceStore.hasCloudSession(this) || !FinanceStore.isConfigured(this))
                    ? "Aún no tienes tarjetas registradas. Toca '+ Agregar tarjeta' arriba para configurar tus fechas de corte, pago y línea de crédito."
                    : "No se encontraron tarjetas en la pestaña Creditos de tu Google Sheet.";
            empty.addView(makeText(emptyMsg, 12.5f, theme.muted, false));
            creditCardsContainer.addView(empty);
            return;
        }

        for (int i = 0; i < tarjetas.length(); i++) {
            final JSONObject t = tarjetas.optJSONObject(i);
            if (t == null) continue;

            LinearLayout card = makeCard(theme.surface, theme.line, 20);
            if (i > 0) setTopMargin(card, 10);

            String nombre = t.optString("nombre", "");
            double sFecha = t.optDouble("saldoFecha", 0);
            double sTotal = t.optDouble("saldoTotal", 0);
            double sDisp = t.optDouble("saldoDisponible", 0);
            double sFuturo = t.optDouble("saldoFuturo", 0);
            double tLinea = t.optDouble("lineaCredito", 0);
            double tUso = t.optDouble("usoPct", 0);
            int dPago = t.optInt("diasParaPago", 99);
            String fCorte = t.optString("fechaCorte", "");
            String fPago = t.optString("fechaPago", "");

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView nameTv = makeText(nombre, 15, theme.ink, true);
            nameTv.setSingleLine(true);
            nameTv.setEllipsize(TextUtils.TruncateAt.END);
            nameTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(nameTv);

            String badgeTxt = dPago == 0 ? "Paga hoy" : (dPago == 1 ? "Mañana" : (dPago + "d"));
            int badgeCol = (sFecha > 0 && dPago <= 5) ? theme.negative
                    : ((sFecha > 0 && dPago <= 10) ? theme.accent : theme.muted);
            int badgeBgCol = (sFecha > 0 && dPago <= 5) ? theme.negativeSoft
                    : ((sFecha > 0 && dPago <= 10) ? theme.accentSoft : theme.surface2);
            TextView badge = makeText(badgeTxt, 11, badgeCol, true);
            NorteTheme.applyTabular(badge);
            badge.setSingleLine(true);
            badge.setPadding(dp(9), dp(4), dp(9), dp(4));
            GradientDrawable bBg = new GradientDrawable();
            bBg.setCornerRadius(dp(999));
            bBg.setColor(badgeBgCol);
            badge.setBackground(bBg);
            top.addView(badge);

            TextView btnAbonar = makePill("Abonar +", theme.primarySoft, theme.primary, theme.alphaColor(theme.primary, 90));
            btnAbonar.setSingleLine(true);
            setLeftMargin(btnAbonar, 6);
            btnAbonar.setOnClickListener(v -> showCreditPaymentDialog(t));
            top.addView(btnAbonar);
            card.addView(top);

            // 2-column grid: Disponible | Saldo final
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.HORIZONTAL);
            setTopMargin(grid, 10);

            LinearLayout colDisp = makeCard(theme.surface2, Color.TRANSPARENT, 14);
            colDisp.setPadding(dp(11), dp(9), dp(11), dp(9));
            colDisp.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            colDisp.addView(makeMonoLabel("DISPONIBLE"));
            TextView tvDisp = makeText(FinanceStore.formatMxn(sDisp), 15, theme.positive, true);
            NorteTheme.applyTabular(tvDisp);
            applyAutoShrinkSingleLine(tvDisp, 11, 15);
            tvDisp.setPadding(0, dp(2), 0, 0);
            colDisp.addView(tvDisp);

            LinearLayout colFinal = makeCard(theme.surface2, Color.TRANSPARENT, 14);
            colFinal.setPadding(dp(11), dp(9), dp(11), dp(9));
            LinearLayout.LayoutParams cfLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            cfLp.leftMargin = dp(8);
            colFinal.setLayoutParams(cfLp);
            colFinal.addView(makeMonoLabel("SALDO FINAL"));
            TextView tvFinal = makeText(FinanceStore.formatMxn(sTotal), 15, theme.ink, true);
            NorteTheme.applyTabular(tvFinal);
            applyAutoShrinkSingleLine(tvFinal, 11, 15);
            tvFinal.setPadding(0, dp(2), 0, 0);
            colFinal.addView(tvFinal);

            grid.addView(colDisp);
            grid.addView(colFinal);
            card.addView(grid);

            TextView dueLabel = makeText("No generar intereses: " + FinanceStore.formatMxn(sFecha),
                    12.5f, sFecha > 0 ? theme.ink : theme.positive, true);
            NorteTheme.applyTabular(dueLabel);
            dueLabel.setSingleLine(true);
            dueLabel.setEllipsize(TextUtils.TruncateAt.END);
            dueLabel.setPadding(0, dp(9), 0, dp(2));
            card.addView(dueLabel);

            TextView datesTv = makeText("Corte: " + fCorte + " · Pago: " + fPago + " · Línea: " + FinanceStore.formatMxn(tLinea),
                    11.5f, theme.muted, false);
            datesTv.setSingleLine(true);
            datesTv.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(datesTv);

            int tcColor = tUso >= 70 ? theme.negative : (tUso >= 40 ? theme.accent : theme.primary);
            ProgressBar tBar = makeBar(tcColor, 6);
            setTopMargin(tBar, 9);
            setBarProgress(tBar, (int) Math.round(Math.min(100, Math.max(0, tUso))), tcColor);
            card.addView(tBar);

            if (sFuturo != 0) {
                TextView fut = makeText("Saldo futuro: " + FinanceStore.formatMxn(sFuturo), 11, theme.muted, false);
                NorteTheme.applyTabular(fut);
                fut.setPadding(0, dp(5), 0, 0);
                card.addView(fut);
            }
            if (FinanceStore.hasCloudSession(this) || FinanceStore.getScriptUrl(this).isEmpty()) {
                card.setOnClickListener(v -> showUpsertCreditCardDialog(t));
            }
            creditCardsContainer.addView(card);
        }
    }

    private void showCreditPaymentDialog(final JSONObject tarjeta) {
        final String nombre = tarjeta.optString("nombre", "Tarjeta");
        final double sDisp = tarjeta.optDouble("saldoDisponible", 0);
        final double sTotal = tarjeta.optDouble("saldoTotal", 0);
        final double sFecha = tarjeta.optDouble("saldoFecha", 0);

        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));
        sv.addView(box);

        TextView summary = makeText(
                "Disponible: " + FinanceStore.formatMxn(sDisp)
                        + "\nSaldo final: " + FinanceStore.formatMxn(sTotal)
                        + "\nNo intereses: " + FinanceStore.formatMxn(sFecha),
                12.5f, theme.ink2, false);
        NorteTheme.applyTabular(summary);
        box.addView(summary);

        final EditText etMonto = makeDialogInput(
                "Monto del abono o pago",
                sFecha > 0 ? String.format(Locale.US, "%.2f", sFecha) : "",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                true);
        box.addView(etMonto);

        // Quick amount chips
        LinearLayout quickRow = new LinearLayout(this);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        quickRow.setPadding(0, dp(6), 0, dp(6));
        if (sFecha > 0) {
            TextView qNoInt = makePill("No int. " + FinanceStore.formatMxn(sFecha), theme.primarySoft, theme.primary, Color.TRANSPARENT);
            qNoInt.setOnClickListener(v -> etMonto.setText(String.format(Locale.US, "%.2f", sFecha)));
            quickRow.addView(qNoInt);
        }
        if (sTotal > 0) {
            TextView qTot = makePill("Total " + FinanceStore.formatMxn(sTotal), theme.surface2, theme.ink, theme.line);
            if (quickRow.getChildCount() > 0) setLeftMargin(qTot, 6);
            qTot.setOnClickListener(v -> etMonto.setText(String.format(Locale.US, "%.2f", sTotal)));
            quickRow.addView(qTot);
        }
        if (quickRow.getChildCount() > 0) {
            HorizontalScrollView qScroll = new HorizontalScrollView(this);
            qScroll.setHorizontalScrollBarEnabled(false);
            qScroll.addView(quickRow);
            box.addView(qScroll);
        }

        TextView origLbl = makeText("\nOrigen del abono:", 12.5f, theme.ink, true);
        box.addView(origLbl);

        final String[] origenKeys = new String[]{"Nomina", "Efectivo", "directo"};
        final String[] origenLabels = new String[]{"Nómina", "Efectivo", "Solo abono"};
        final String[] selectedOrigen = new String[]{"Nomina"};
        final TextView[] origBtns = new TextView[3];

        LinearLayout origRow = new LinearLayout(this);
        origRow.setOrientation(LinearLayout.HORIZONTAL);
        origRow.setPadding(0, dp(6), 0, dp(4));
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            boolean sel = (i == 0);
            TextView tv = makePill(origenLabels[i],
                    sel ? theme.primarySoft : theme.surface2,
                    sel ? theme.primary : theme.muted,
                    sel ? theme.alphaColor(theme.primary, 90) : theme.line);
            if (i > 0) setLeftMargin(tv, 6);
            tv.setOnClickListener(v -> {
                selectedOrigen[0] = origenKeys[idx];
                for (int j = 0; j < 3; j++) {
                    boolean active = (j == idx);
                    GradientDrawable gd = new GradientDrawable();
                    gd.setCornerRadius(dp(999));
                    gd.setColor(active ? theme.primarySoft : theme.surface2);
                    gd.setStroke(dp(1), active ? theme.alphaColor(theme.primary, 90) : theme.line);
                    origBtns[j].setBackground(gd);
                    origBtns[j].setTextColor(active ? theme.primary : theme.muted);
                }
            });
            origBtns[i] = tv;
            origRow.addView(tv);
        }
        HorizontalScrollView oScroll = new HorizontalScrollView(this);
        oScroll.setHorizontalScrollBarEnabled(false);
        oScroll.addView(origRow);
        box.addView(oScroll);

        showStyledDialog(makeDialogBuilder()
                .setTitle("Abonar a " + nombre)
                .setView(sv)
                .setPositiveButton("Aplicar abono", (d, w) -> {
                    double val = parseSafeDouble(etMonto.getText().toString());
                    if (val <= 0) {
                        Toast.makeText(this, "Monto inválido", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    sendCreditPayment(nombre, val, selectedOrigen[0]);
                })
                .setNegativeButton("Cancelar", null));
    }

    private void sendCreditPayment(final String tarjeta, final double monto, final String origen) {
        final String sheet = currentState != null ? currentState.optString("activeSheet", "Datos") : "Datos";
        tvSubtitle.setText("Aplicando abono...");
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("action", "creditPayment");
                payload.put("sheet", sheet);
                payload.put("tarjeta", tarjeta);
                payload.put("monto", monto);
                payload.put("origen", origen);
                payload.put("fecha", FinanceStore.todayIso());
                payload.put("descripcion", "Abono " + tarjeta);
                final JSONObject res = FinanceStore.sendAction(getApplicationContext(), payload);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(getApplicationContext());
                mainHandler.post(() -> {
                    if (res.optBoolean("ok", false)) {
                        currentState = res;
                        renderState();
                        String msg = res.optString("message", "Abono aplicado a " + tarjeta + " ✓");
                        Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
                    } else {
                        renderState();
                        Toast.makeText(MainActivity.this, res.optString("error", "Error al abonar"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> {
                    renderState();
                    Toast.makeText(MainActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void renderChartsTab(JSONObject pres) {
        boolean isIncMode = (analyticsMode == 1);
        styleSegButton(segGastos, !isIncMode);
        styleSegButton(segIngresos, isIncMode);

        JSONArray movs = currentState.optJSONArray("movimientos");
        double totalMode = 0;
        double totalOther = 0;
        TreeMap<String, Double> byDay = new TreeMap<>();
        double[] weekTotals = new double[]{0, 0, 0, 0};

        int currentDayOfMonth = Calendar.getInstance().get(Calendar.DAY_OF_MONTH);
        int activeWeekIdx = Math.min(3, Math.max(0, (currentDayOfMonth - 1) / 7));

        if (movs != null) {
            for (int i = 0; i < movs.length(); i++) {
                JSONObject m = movs.optJSONObject(i);
                if (m == null) continue;
                boolean isInc = "ingreso".equalsIgnoreCase(m.optString("tipo"));
                double amt = m.optDouble("monto", 0);
                if (isInc == isIncMode) {
                    totalMode += amt;
                    String dayLbl = extractDayLabel(m.optString("fechaIso", m.optString("fecha", "")));
                    if (!dayLbl.isEmpty()) {
                        Double prev = byDay.get(dayLbl);
                        byDay.put(dayLbl, (prev == null ? 0 : prev) + amt);
                        try {
                            int dom = Integer.parseInt(dayLbl);
                            int wIdx = Math.min(3, Math.max(0, (dom - 1) / 7));
                            weekTotals[wIdx] += amt;
                        } catch (NumberFormatException ignored) {
                        }
                    }
                } else {
                    totalOther += amt;
                }
            }
        }

        tvSumCardLabel.setText(isIncMode ? "TOTAL DE INGRESOS DEL MES" : "TOTAL DE GASTOS DEL MES");
        tvSumCardBig.setText(FinanceStore.formatMxn(totalMode));
        tvSumCardBig.setTextColor(isIncMode ? theme.positive : theme.ink);
        double net = isIncMode ? (totalMode - totalOther) : (totalOther - totalMode);
        tvSumCardDelta.setText((net >= 0 ? "Flujo neto: +" : "Flujo neto: ") + FinanceStore.formatMxn(net));
        tvSumCardDelta.setTextColor(net >= 0 ? theme.positive : theme.negative);

        int mainCol = isIncMode ? theme.positive : theme.primary;
        weeklyBarChart.applyTheme(theme, mainCol, theme.accent);
        weeklyBarChart.setData(weekTotals, activeWeekIdx);
        tvWeekHint.setText("Sem " + (activeWeekIdx + 1) + " resaltada en ámbar");

        List<Map.Entry<String, Double>> entries = new ArrayList<>(byDay.entrySet());
        int start = Math.max(0, entries.size() - 7);
        List<ChartsView.BarPoint> bars = new ArrayList<>();
        for (int i = start; i < entries.size(); i++) {
            bars.add(new ChartsView.BarPoint(entries.get(i).getKey(), entries.get(i).getValue()));
        }
        dailyBarChart.applyTheme(theme, mainCol, theme.accent);
        dailyBarChart.setData(bars);
        tvDailyHint.setText(isIncMode ? "Día de mayor ingreso resaltado en ámbar" : "Día de mayor gasto resaltado en ámbar");

        // Categories breakdown with percentage
        topCatsContainer.removeAllViews();
        if (isIncMode) {
            Map<String, Double> incByDest = new LinkedHashMap<>();
            if (movs != null) {
                for (int i = 0; i < movs.length(); i++) {
                    JSONObject m = movs.optJSONObject(i);
                    if (m == null || !"ingreso".equalsIgnoreCase(m.optString("tipo"))) continue;
                    String dest = m.optString("metodoPago", "Otro");
                    Double p = incByDest.get(dest);
                    incByDest.put(dest, (p == null ? 0 : p) + m.optDouble("monto", 0));
                }
            }
            double sum = Math.max(1, totalMode);
            int idx = 0;
            for (Map.Entry<String, Double> e : incByDest.entrySet()) {
                addCategoryBarRow(e.getKey(), e.getValue(), (e.getValue() / sum) * 100.0, theme.positive, idx > 0);
                idx++;
            }
            if (idx == 0) topCatsContainer.addView(makeText("Sin ingresos registrados aún.", 12, theme.muted, false));
        } else {
            List<JSONObject> sorted = new ArrayList<>();
            double sum = 0;
            if (pres != null && pres.optJSONArray("categorias") != null) {
                JSONArray arr = pres.optJSONArray("categorias");
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject c = arr.optJSONObject(i);
                    if (c != null && c.optDouble("actual", 0) > 0 && c.optBoolean("operativo", true)) {
                        sorted.add(c);
                        sum += c.optDouble("actual", 0);
                    }
                }
            }
            Collections.sort(sorted, (a, b) -> Double.compare(b.optDouble("actual", 0), a.optDouble("actual", 0)));
            double denom = Math.max(1, sum);
            for (int i = 0; i < sorted.size(); i++) {
                JSONObject c = sorted.get(i);
                double amt = c.optDouble("actual", 0);
                addCategoryBarRow(c.optString("concepto", ""), amt, (amt / denom) * 100.0, theme.primary, i > 0);
            }
            if (sorted.isEmpty()) {
                topCatsContainer.addView(makeText("Registra gastos para ver tu ranking por categoría.", 12, theme.muted, false));
            }
        }
    }

    private void addCategoryBarRow(String name, double amt, double pct, int color, boolean addMargin) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        if (addMargin) setTopMargin(row, 11);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        TextView lbl = makeText(name + "  " + Math.round(pct) + "%", 13, theme.ink, true);
        NorteTheme.applyTabular(lbl);
        lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = makeText(FinanceStore.formatMxn(amt), 13, theme.ink, true);
        NorteTheme.applyTabular(val);
        top.addView(lbl);
        top.addView(val);
        row.addView(top);

        ProgressBar b = makeBar(color, 6);
        setTopMargin(b, 6);
        setBarProgress(b, (int) Math.round(Math.min(100, Math.max(0, pct))), color);
        row.addView(b);
        topCatsContainer.addView(row);
    }

    private void renderMovChips() {
        movChipRow.removeAllViews();
        List<String[]> chips = new ArrayList<>();
        chips.add(new String[]{"Todos", "type", "todos"});
        chips.add(new String[]{"Gastos", "type", "gasto"});
        chips.add(new String[]{"Ingresos", "type", "ingreso"});

        JSONObject catObj = currentState != null ? currentState.optJSONObject("catalogos") : null;
        List<String> cats = jsonArrayToList(catObj != null ? catObj.optJSONArray("categorias") : null,
                new String[]{"Comida", "Servicios", "Hijas", "Gasolina"});
        for (int i = 0; i < Math.min(6, cats.size()); i++) {
            chips.add(new String[]{cats.get(i), "cat", cats.get(i)});
        }

        for (int i = 0; i < chips.size(); i++) {
            final String[] def = chips.get(i);
            boolean active = "type".equals(def[1])
                    ? (filterCategory.isEmpty() && def[2].equals(filterType))
                    : def[2].equalsIgnoreCase(filterCategory);

            TextView tv = makeText(def[0], 12.5f, active ? theme.primary : theme.ink2, active);
            tv.setPadding(dp(14), dp(8), dp(14), dp(8));
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(999));
            if (active) {
                gd.setColor(theme.primarySoft);
                gd.setStroke(dp(1), theme.alphaColor(theme.primary, 90));
            } else {
                gd.setColor(theme.surface2);
            }
            tv.setBackground(gd);
            if (i > 0) setLeftMargin(tv, 6);
            tv.setOnClickListener(v -> {
                if ("type".equals(def[1])) {
                    filterType = def[2];
                    filterCategory = "";
                } else {
                    filterType = "todos";
                    filterCategory = filterCategory.equalsIgnoreCase(def[2]) ? "" : def[2];
                }
                renderMovChips();
                renderMovementsOnly();
            });
            movChipRow.addView(tv);
        }
    }

    private void renderMovementsOnly() {
        if (currentState == null) return;
        movementsContainer.removeAllViews();

        JSONArray movs = currentState.optJSONArray("movimientos");
        double sumG = 0;
        double sumI = 0;
        Map<String, List<JSONObject>> grouped = new LinkedHashMap<>();

        if (movs != null) {
            for (int i = 0; i < movs.length(); i++) {
                JSONObject m = movs.optJSONObject(i);
                if (m == null) continue;
                String tipo = m.optString("tipo", "gasto");
                String cat = m.optString("categoria", "");
                String pay = m.optString("metodoPago", "");
                String desc = m.optString("descripcion", "");

                if (!"todos".equals(filterType) && !filterType.equalsIgnoreCase(tipo)) continue;
                if (!filterCategory.isEmpty() && !filterCategory.equalsIgnoreCase(cat)) continue;
                if (!filterQuery.isEmpty() && !(desc + " " + cat + " " + pay).toLowerCase(Locale.US).contains(filterQuery)) continue;

                double amt = m.optDouble("monto", 0);
                if ("ingreso".equalsIgnoreCase(tipo)) sumI += amt; else sumG += amt;

                if (grouped.size() < 30) {
                    String key = m.optString("fecha", "Sin fecha");
                    List<JSONObject> list = grouped.get(key);
                    if (list == null) {
                        list = new ArrayList<>();
                        grouped.put(key, list);
                    }
                    list.add(m);
                }
            }
        }

        tvMiniGastos.setText(FinanceStore.formatMxn(sumG));
        tvMiniIngresos.setText("+" + FinanceStore.formatMxn(sumI));

        if (grouped.isEmpty()) {
            LinearLayout empty = makeCard(theme.surface, theme.line, 20);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(18), dp(28), dp(18), dp(28));
            setTopMargin(empty, 12);
            empty.addView(makeText("Sin movimientos", 14, theme.ink, true));
            TextView es = makeText("Prueba cambiando el filtro o limpiando la búsqueda.", 12.5f, theme.muted, false);
            es.setPadding(0, dp(4), 0, 0);
            empty.addView(es);
            movementsContainer.addView(empty);
            return;
        }

        for (Map.Entry<String, List<JSONObject>> entry : grouped.entrySet()) {
            double dayNet = 0;
            for (JSONObject m : entry.getValue()) {
                boolean isInc = "ingreso".equalsIgnoreCase(m.optString("tipo"));
                dayNet += isInc ? m.optDouble("monto", 0) : -m.optDouble("monto", 0);
            }

            LinearLayout gHead = new LinearLayout(this);
            gHead.setOrientation(LinearLayout.HORIZONTAL);
            gHead.setPadding(dp(2), dp(14), dp(2), dp(6));
            TextView dLbl = makeText(entry.getKey(), 12, theme.muted, true);
            dLbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView dSum = makeText((dayNet >= 0 ? "+" : "") + FinanceStore.formatMxn(dayNet), 12, theme.muted, false);
            NorteTheme.applyTabular(dSum);
            gHead.addView(dLbl);
            gHead.addView(dSum);
            movementsContainer.addView(gHead);

            LinearLayout listCard = makeCard(theme.surface, theme.line, 20);
            listCard.setPadding(0, 0, 0, 0);
            List<JSONObject> rows = entry.getValue();
            for (int r = 0; r < rows.size(); r++) {
                if (r > 0) {
                    View div = new View(this);
                    div.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
                    div.setBackgroundColor(theme.line);
                    listCard.addView(div);
                }
                JSONObject m = rows.get(r);
                boolean isInc = "ingreso".equalsIgnoreCase(m.optString("tipo"));
                double amt = m.optDouble("monto", 0);
                String cat = m.optString("categoria", "");
                String pay = m.optString("metodoPago", "");
                String desc = m.optString("descripcion", "");

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(12), dp(11), dp(14), dp(11));

                FrameLayout iconBox = new FrameLayout(this);
                LinearLayout.LayoutParams ibLp = new LinearLayout.LayoutParams(dp(36), dp(36));
                ibLp.rightMargin = dp(11);
                iconBox.setLayoutParams(ibLp);
                GradientDrawable ibBg = new GradientDrawable();
                ibBg.setCornerRadius(dp(12));
                ibBg.setColor(isInc ? theme.positiveSoft : theme.surface2);
                iconBox.setBackground(ibBg);
                ImageView iv = new ImageView(this);
                iv.setImageResource(isInc ? R.drawable.ic_norte_arrow_up : R.drawable.ic_norte_arrow_down);
                iv.setColorFilter(isInc ? theme.positive : theme.ink2);
                iv.setLayoutParams(new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
                iconBox.addView(iv);
                row.addView(iconBox);

                LinearLayout mid = new LinearLayout(this);
                mid.setOrientation(LinearLayout.VERTICAL);
                mid.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView dt = makeText(desc, 13.5f, theme.ink, true);
                dt.setSingleLine(true);
                dt.setEllipsize(TextUtils.TruncateAt.END);
                mid.addView(dt);
                mid.addView(makeText(cat + " · " + pay, 12, theme.muted, false));
                row.addView(mid);

                TextView amtTv = makeText((isInc ? "+" : "−") + FinanceStore.formatMxn(amt),
                        13.5f, isInc ? theme.positive : theme.ink, true);
                NorteTheme.applyTabular(amtTv);
                row.addView(amtTv);
                listCard.addView(row);
            }
            movementsContainer.addView(listCard);
        }
    }

    private void updateNotifIndicators() {
        int count = FinanceStore.getPendingDetections(this).length();
        if (bellDot != null) {
            bellDot.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        }
        if (tvQuickAlertBadge != null) {
            if (count > 0) {
                tvQuickAlertBadge.setText(String.valueOf(count));
                tvQuickAlertBadge.setVisibility(View.VISIBLE);
            } else {
                tvQuickAlertBadge.setVisibility(View.GONE);
            }
        }
    }

    public void requestNotificationAccessWithDisclosure() {
        if (BankNotificationListener.isPermissionEnabled(this)) {
            openSystemNotificationListenerSettings();
            return;
        }
        showStyledDialog(makeDialogBuilder()
                .setTitle("Aviso sobre acceso a notificaciones")
                .setMessage("Mis Finanzas solicita acceso opcional a tus notificaciones únicamente para identificar alertas de compras, cargos o abonos emitidas por aplicaciones bancarias en tu teléfono y autocompletar el monto y comercio cuando decidas registrar un movimiento.\n\n"
                        + "• El análisis del texto ocurre 100% en la memoria local de tu dispositivo.\n"
                        + "• El contenido crudo de tus notificaciones nunca se envía, almacena ni comparte con servidores externos ni terceros.\n"
                        + "• Es totalmente opcional y puedes desactivarlo en cualquier momento.")
                .setPositiveButton("Aceptar y continuar", (d, w) -> openSystemNotificationListenerSettings())
                .setNegativeButton("Ahora no", null));
    }

    private void openSystemNotificationListenerSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, "Abre Ajustes → Acceso a notificaciones → Mis Finanzas", Toast.LENGTH_LONG).show();
        }
    }

    private void showNotificationsPanelDialog() {
        final boolean enabled = BankNotificationListener.isPermissionEnabled(this);
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(10));
        sv.addView(box);

        TextView statusTv = makeText(
                enabled
                        ? "Acceso a notificaciones: ACTIVO ✓\nDetecta compras y abonos de tus bancos para confirmar con 1 toque."
                        : "Acceso a notificaciones: DESACTIVADO\nActívalo para detectar compras y abonos automáticamente.",
                12.5f, enabled ? theme.ink : theme.ink2, false);
        box.addView(statusTv);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        setTopMargin(btnRow, 10);

        final AlertDialog[] holder = new AlertDialog[1];

        TextView btnPerm = makePill(enabled ? "Ajustes" : "Activar permiso", theme.surface2, theme.ink, theme.line);
        btnPerm.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            requestNotificationAccessWithDisclosure();
        });
        btnRow.addView(btnPerm);

        TextView btnScan = makePill("Escanear actuales", theme.primary, theme.onPrimary, Color.TRANSPARENT);
        setLeftMargin(btnScan, 8);
        btnScan.setOnClickListener(v -> {
            if (!BankNotificationListener.isPermissionEnabled(this)) {
                Toast.makeText(this, "Primero activa el permiso de notificaciones", Toast.LENGTH_SHORT).show();
                return;
            }
            int added = BankNotificationListener.scanActiveNotifications(this);
            if (added < 0) {
                Toast.makeText(this, "Servicio iniciando… espera 3 segundos e intenta de nuevo", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, added > 0
                        ? (added + " movimiento(s) detectado(s) ✓")
                        : "No se encontraron nuevas notificaciones bancarias", Toast.LENGTH_SHORT).show();
                updateNotifIndicators();
                if (holder[0] != null) holder[0].dismiss();
                showNotificationsPanelDialog();
            }
        });
        btnRow.addView(btnScan);
        box.addView(btnRow);

        // Filtro / coordinador de alertas por correo electrónico
        LinearLayout emailRow = makeCard(theme.surface2, theme.line, 14);
        emailRow.setOrientation(LinearLayout.HORIZONTAL);
        emailRow.setGravity(Gravity.CENTER_VERTICAL);
        emailRow.setPadding(dp(12), dp(10), dp(12), dp(10));
        setTopMargin(emailRow, 10);

        LinearLayout emailCol = new LinearLayout(this);
        emailCol.setOrientation(LinearLayout.VERTICAL);
        emailCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        emailCol.addView(makeText("Incluir alertas por correo", 12.5f, theme.ink, true));
        emailCol.addView(makeText("Valida y fusiona correos bancarios con la app de tu banco sin duplicar", 11f, theme.muted, false));
        emailRow.addView(emailCol);

        Switch swEmail = new Switch(this);
        swEmail.setChecked(FinanceStore.isEmailAlertsEnabled(this));
        styleSwitch(swEmail);
        swEmail.setOnCheckedChangeListener((buttonView, isChecked) -> {
            FinanceStore.setEmailAlertsEnabled(this, isChecked);
            updateNotifIndicators();
            if (holder[0] != null) holder[0].dismiss();
            showNotificationsPanelDialog();
        });
        emailRow.addView(swEmail);
        box.addView(emailRow);

        JSONArray pending = FinanceStore.deduplicatePendingDetections(this);
        TextView pHead = makeText("\nPendientes por confirmar (" + pending.length() + "):", 12.5f, theme.ink, true);
        box.addView(pHead);

        if (pending.length() == 0) {
            TextView empty = makeText("No hay movimientos pendientes. Cuando llegue una alerta bancaria (o al tocar 'Escanear actuales') aparecerá aquí.", 12, theme.muted, false);
            empty.setPadding(0, dp(6), 0, dp(4));
            box.addView(empty);
        } else {
            for (int i = 0; i < pending.length(); i++) {
                final JSONObject item = pending.optJSONObject(i);
                if (item == null) continue;
                final String rawCombined = (item.optString("rawTitle", "") + " "
                        + item.optString("rawText", "") + " "
                        + item.optString("descripcion", "")).trim();
                final boolean ownCardPay = BankNotificationParser.isOwnCreditCardPaymentText(rawCombined);
                final boolean isExp = ownCardPay || "gasto".equalsIgnoreCase(item.optString("tipo", "gasto"));
                final String pCat = ownCardPay ? "Tarjetas de Credito" : item.optString("categoria", "Comida");
                final String pMethod = ownCardPay ? "Nomina" : item.optString("metodoPago", "Efectivo");
                final String pTargetCard = !item.optString("tarjetaAbono", "").isEmpty()
                        ? item.optString("tarjetaAbono", "")
                        : (ownCardPay ? BankNotificationParser.guessTargetCreditCard(rawCombined) : "");
                final String pid = item.optString("id", "");

                LinearLayout row = makeCard(theme.surface2, theme.line, 16);
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                setTopMargin(row, 8);

                String titleTxt = (isExp ? "− " : "+ ")
                        + FinanceStore.formatMxn(item.optDouble("monto", 0))
                        + " · " + item.optString("descripcion", "");
                TextView t = makeText(titleTxt, 13, isExp ? theme.negative : theme.positive, true);
                NorteTheme.applyTabular(t);
                row.addView(t);
                String channelTag = item.optBoolean("mergedCrossChannel", false)
                        ? (item.optString("appLabel", "Banco") + " · Correo fusionado")
                        : item.optString("appLabel", "");
                String subLine = ownCardPay
                        ? ("Tarjetas de Credito · Sale de Nomina" + (pTargetCard.isEmpty() ? "" : (" → " + pTargetCard)))
                        : (pCat + " · " + pMethod + (channelTag.isEmpty() ? "" : (" · " + channelTag)));
                row.addView(makeText(subLine, 11, theme.muted, false));

                LinearLayout actions = new LinearLayout(this);
                actions.setOrientation(LinearLayout.HORIZONTAL);
                setTopMargin(actions, 8);

                TextView btnReg = makePill("Registrar", theme.positive, theme.dark ? Color.parseColor("#070C17") : Color.WHITE, Color.TRANSPARENT);
                btnReg.setOnClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    Intent qi = new Intent(this, QuickCaptureActivity.class);
                    qi.putExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION, isExp ? "gasto" : "ingreso");
                    qi.putExtra(QuickCaptureActivity.EXTRA_PREFILL_AMOUNT, String.format(Locale.US, "%.2f", item.optDouble("monto", 0)));
                    qi.putExtra(QuickCaptureActivity.EXTRA_PREFILL_DESC, item.optString("descripcion", ""));
                    qi.putExtra(QuickCaptureActivity.EXTRA_PREFILL_CAT, pCat);
                    qi.putExtra(QuickCaptureActivity.EXTRA_PREFILL_METHOD, pMethod);
                    if (!pTargetCard.isEmpty()) {
                        qi.putExtra(QuickCaptureActivity.EXTRA_PREFILL_TARGET_CARD, pTargetCard);
                    }
                    qi.putExtra(QuickCaptureActivity.EXTRA_PENDING_ID, pid);
                    startActivityForResult(qi, REQ_QUICK_CAPTURE);
                    overridePendingTransition(0, 0);
                });
                actions.addView(btnReg);

                TextView btnSkip = makePill("Descartar", theme.surface, theme.muted, theme.line);
                setLeftMargin(btnSkip, 8);
                btnSkip.setOnClickListener(v -> {
                    FinanceStore.removePendingDetection(this, pid);
                    updateNotifIndicators();
                    if (holder[0] != null) holder[0].dismiss();
                    showNotificationsPanelDialog();
                });
                actions.addView(btnSkip);
                row.addView(actions);
                box.addView(row);
            }
        }

        AlertDialog.Builder b = makeDialogBuilder()
                .setTitle("Notificaciones bancarias")
                .setView(sv)
                .setNegativeButton("Cerrar", null);
        if (pending.length() > 0) {
            b.setNeutralButton("Limpiar todo", (d, w) -> {
                FinanceStore.clearPendingDetections(this);
                updateNotifIndicators();
            });
        }
        holder[0] = showStyledDialog(b);
    }

    private void showInvestmentDialog(final JSONObject existingInv) {
        final boolean isSheetOnly = !FinanceStore.hasCloudSession(this) && !FinanceStore.getScriptUrl(this).isEmpty();
        final String initName = existingInv != null ? existingInv.optString("nombre", "") : "";
        final double initBase = existingInv != null ? existingInv.optDouble("saldoBase", 0) : 0;
        final double initProy = existingInv != null ? existingInv.optDouble("saldoProyectadoHoy", initBase) : 0;
        final double initRate = existingInv != null ? existingInv.optDouble("tasaAnualPct", 9.5) : 9.5;

        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));
        sv.addView(box);

        if (isSheetOnly && existingInv == null) {
            TextView note = makeText("En modo Google Sheet solo se ajustan las cuentas definidas en tu hoja (Cetes / GBM). Para agregar instrumentos personalizados inicia sesión con Google.", 12, theme.muted, false);
            note.setPadding(0, 0, 0, dp(8));
            box.addView(note);
        }

        final EditText etName = makeDialogInput(
                "Instrumento (ej. Cetes, GBM, Nu Cajita)",
                initName.isEmpty() && isSheetOnly ? "Cetes" : initName,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS,
                true);

        final EditText etRate = makeDialogInput(
                "Tasa anual % (ej. 9.5)",
                String.format(Locale.US, "%.2f", initRate),
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                true);

        if (existingInv == null) {
            HorizontalScrollView presetScroll = new HorizontalScrollView(this);
            presetScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout presetRow = new LinearLayout(this);
            presetRow.setOrientation(LinearLayout.HORIZONTAL);
            presetRow.setPadding(0, 0, 0, dp(8));
            final String[][] presets = new String[][]{
                    {"Cetes", "9.50"},
                    {"Nu Cajita", "12.00"},
                    {"GBM", "8.50"}
            };
            for (int i = 0; i < presets.length; i++) {
                final String pName = presets[i][0];
                final String pRate = presets[i][1];
                TextView chip = makePill(pName + " · " + pRate + "%", theme.primarySoft, theme.primary, Color.TRANSPARENT);
                if (i > 0) setLeftMargin(chip, 6);
                chip.setOnClickListener(v -> {
                    etName.setText(pName);
                    etRate.setText(pRate);
                });
                presetRow.addView(chip);
            }
            presetScroll.addView(presetRow);
            box.addView(presetScroll);
        } else {
            TextView info = makeText("Base: " + FinanceStore.formatMxn(initBase)
                    + " · Proyección a hoy: " + FinanceStore.formatMxn(initProy), 12, theme.muted, false);
            NorteTheme.applyTabular(info);
            info.setPadding(0, 0, 0, dp(8));
            box.addView(info);
        }

        box.addView(makeText("Nombre del instrumento:", 12, theme.ink2, true));
        box.addView(etName);

        TextView lblBal = makeText("Saldo real actual ($ MXN):", 12, theme.ink2, true);
        lblBal.setPadding(0, dp(8), 0, 0);
        box.addView(lblBal);
        final EditText etMonto = makeDialogInput(
                "0.00",
                initProy > 0 ? String.format(Locale.US, "%.2f", initProy) : "",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                true);
        box.addView(etMonto);

        if (!isSheetOnly) {
            TextView lblRate = makeText("Tasa anual estimada (%):", 12, theme.ink2, true);
            lblRate.setPadding(0, dp(8), 0, 0);
            box.addView(lblRate);
            box.addView(etRate);
        }

        showStyledDialog(makeDialogBuilder()
                .setTitle(existingInv == null ? "Agregar o ajustar inversión" : ("Actualizar " + initName))
                .setView(sv)
                .setPositiveButton("Guardar", (d, w) -> {
                    String cuenta = etName.getText().toString().trim();
                    if (cuenta.isEmpty()) {
                        Toast.makeText(this, "Escribe el nombre del instrumento", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    double val = parseSafeDouble(etMonto.getText().toString());
                    if (val < 0) {
                        Toast.makeText(this, "Monto inválido", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    double rate = parseSafeDouble(etRate.getText().toString());
                    sendInvestmentUpdate(cuenta, val, isSheetOnly ? null : rate);
                })
                .setNegativeButton("Cancelar", null));
    }

    private void sendInvestmentUpdate(final String cuenta, final double monto, final Double annualRatePct) {
        final String sheet = currentState != null ? currentState.optString("activeSheet", "Datos") : "Datos";
        tvSubtitle.setText("Actualizando " + cuenta + "...");
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("action", "updateInvestment");
                payload.put("sheet", sheet);
                payload.put("cuenta", cuenta);
                payload.put("monto", monto);
                if (annualRatePct != null) {
                    payload.put("annualRatePct", annualRatePct);
                }
                final JSONObject res = FinanceStore.sendAction(getApplicationContext(), payload);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(getApplicationContext());
                mainHandler.post(() -> {
                    if (res.optBoolean("ok", false)) {
                        currentState = res;
                        renderState();
                        Toast.makeText(MainActivity.this,
                                res.optString("message", cuenta + " actualizado ✓"), Toast.LENGTH_SHORT).show();
                    } else {
                        renderState();
                        Toast.makeText(MainActivity.this, res.optString("error", "Error al actualizar"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> {
                    renderState();
                    Toast.makeText(MainActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void showUpsertCreditCardDialog(final JSONObject existingCard) {
        boolean isSheetOnly = !FinanceStore.hasCloudSession(this) && !FinanceStore.getScriptUrl(this).isEmpty();
        if (isSheetOnly) {
            showStyledDialog(makeDialogBuilder()
                    .setTitle("Modo Google Sheet")
                    .setMessage("Cuando usas una hoja de cálculo (/exec), tus tarjetas se leen directamente de la pestaña 'Creditos' de tu Google Sheet.\n\nSi deseas agregar y administrar tarjetas desde la app, inicia sesión con tu cuenta de Google en Ajustes.")
                    .setPositiveButton("Entendido", null));
            return;
        }

        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));
        sv.addView(box);

        final EditText etName = makeDialogInput(
                "Nombre (ej. Banorte Clásica, BBVA, Nu, AMEX)",
                existingCard != null ? existingCard.optString("nombre", "") : "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS,
                true);

        if (existingCard == null) {
            HorizontalScrollView bankScroll = new HorizontalScrollView(this);
            bankScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout bankRow = new LinearLayout(this);
            bankRow.setOrientation(LinearLayout.HORIZONTAL);
            bankRow.setPadding(0, 0, 0, dp(8));
            String[] banks = new String[]{"Banorte Clásica", "BBVA", "Nu", "AMEX"};
            for (int i = 0; i < banks.length; i++) {
                final String b = banks[i];
                TextView chip = makePill(b, theme.primarySoft, theme.primary, Color.TRANSPARENT);
                if (i > 0) setLeftMargin(chip, 6);
                chip.setOnClickListener(v -> etName.setText(b));
                bankRow.addView(chip);
            }
            bankScroll.addView(bankRow);
            box.addView(bankScroll);
        }

        box.addView(makeText("Nombre de la tarjeta:", 12, theme.ink2, true));
        box.addView(etName);

        TextView lblLimit = makeText("Línea de crédito ($ MXN):", 12, theme.ink2, true);
        lblLimit.setPadding(0, dp(8), 0, 0);
        box.addView(lblLimit);
        final EditText etLimit = makeDialogInput(
                "25000",
                existingCard != null ? String.format(Locale.US, "%.0f", existingCard.optDouble("lineaCredito", 0)) : "",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                true);
        box.addView(etLimit);

        TextView lblDebt = makeText("Deuda actual / Saldo final ($ MXN):", 12, theme.ink2, true);
        lblDebt.setPadding(0, dp(8), 0, 0);
        box.addView(lblDebt);
        final EditText etDebt = makeDialogInput(
                "0",
                existingCard != null ? String.format(Locale.US, "%.2f", existingCard.optDouble("saldoTotal", 0)) : "",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                true);
        box.addView(etDebt);

        TextView lblDue = makeText("Pago para no generar intereses ($ MXN):", 12, theme.ink2, true);
        lblDue.setPadding(0, dp(8), 0, 0);
        box.addView(lblDue);
        final EditText etDue = makeDialogInput(
                "Igual a deuda actual si se deja vacío",
                existingCard != null ? String.format(Locale.US, "%.2f", existingCard.optDouble("saldoFecha", 0)) : "",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
                true);
        box.addView(etDue);

        LinearLayout daysRow = new LinearLayout(this);
        daysRow.setOrientation(LinearLayout.HORIZONTAL);
        daysRow.setPadding(0, dp(8), 0, 0);

        LinearLayout colCut = new LinearLayout(this);
        colCut.setOrientation(LinearLayout.VERTICAL);
        colCut.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        colCut.addView(makeText("Día corte (1-31):", 12, theme.ink2, true));
        final EditText etCut = makeDialogInput(
                "15",
                String.valueOf(existingCard != null ? existingCard.optInt("diaCorte", 15) : 15),
                InputType.TYPE_CLASS_NUMBER,
                true);
        colCut.addView(etCut);

        LinearLayout colPay = new LinearLayout(this);
        colPay.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cpLp.leftMargin = dp(10);
        colPay.setLayoutParams(cpLp);
        colPay.addView(makeText("Día pago (1-31):", 12, theme.ink2, true));
        final EditText etPay = makeDialogInput(
                "5",
                String.valueOf(existingCard != null ? existingCard.optInt("diaPago", 5) : 5),
                InputType.TYPE_CLASS_NUMBER,
                true);
        colPay.addView(etPay);

        daysRow.addView(colCut);
        daysRow.addView(colPay);
        box.addView(daysRow);

        showStyledDialog(makeDialogBuilder()
                .setTitle(existingCard == null ? "Agregar tarjeta de crédito" : "Editar tarjeta")
                .setView(sv)
                .setPositiveButton("Guardar tarjeta", (d, w) -> {
                    String name = etName.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(this, "Ingresa el nombre de la tarjeta", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    double limit = parseSafeDouble(etLimit.getText().toString());
                    double debt = parseSafeDouble(etDebt.getText().toString());
                    String dueRaw = etDue.getText().toString().trim();
                    double due = dueRaw.isEmpty() ? debt : parseSafeDouble(dueRaw);
                    int cutoff = Math.max(1, Math.min(31, (int) Math.round(parseSafeDouble(etCut.getText().toString()))));
                    int payDay = Math.max(1, Math.min(31, (int) Math.round(parseSafeDouble(etPay.getText().toString()))));
                    String id = existingCard != null ? existingCard.optString("id", "") : "";
                    sendUpsertCreditCard(id, name, limit, debt, due, cutoff, payDay);
                })
                .setNegativeButton("Cancelar", null));
    }

    private void sendUpsertCreditCard(final String id, final String name, final double limit,
                                      final double debt, final double due, final int cutoffDay, final int paymentDay) {
        final String sheet = currentState != null ? currentState.optString("activeSheet", "auto") : "auto";
        tvSubtitle.setText("Guardando tarjeta...");
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("action", "upsertCreditCard");
                payload.put("sheet", sheet);
                if (!TextUtils.isEmpty(id)) payload.put("id", id);
                payload.put("name", name);
                payload.put("creditLimit", limit);
                payload.put("currentDebt", debt);
                payload.put("statementDue", due);
                payload.put("cutoffDay", cutoffDay);
                payload.put("paymentDay", paymentDay);
                final JSONObject res = FinanceStore.sendAction(getApplicationContext(), payload);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(getApplicationContext());
                mainHandler.post(() -> {
                    if (res.optBoolean("ok", false)) {
                        currentState = res;
                        renderState();
                        Toast.makeText(MainActivity.this,
                                res.optString("message", "Tarjeta " + name + " guardada ✓"), Toast.LENGTH_SHORT).show();
                    } else {
                        renderState();
                        Toast.makeText(MainActivity.this, res.optString("error", "Error al guardar tarjeta"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> {
                    renderState();
                    Toast.makeText(MainActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void showConfigDialog() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(10));
        sv.addView(box);

        final AlertDialog[] holder = new AlertDialog[1];

        // 1. Sección: Cuenta personal (Multiusuario Cloud)
        box.addView(makeMonoLabel("CUENTA PERSONAL · MULTIUSUARIO"));
        LinearLayout accCard = makeCard(theme.surface2, theme.line, 16);
        setTopMargin(accCard, 6);

        if (FinanceStore.hasCloudSession(this)) {
            String email = FinanceStore.getCloudUserEmail(this);
            String name = FinanceStore.getCloudUserName(this);
            accCard.addView(makeText(!TextUtils.isEmpty(name) ? name : "Cuenta Google conectada", 14, theme.ink, true));
            if (!TextUtils.isEmpty(email)) {
                TextView emTv = makeText(email, 12, theme.positive, false);
                emTv.setPadding(0, dp(2), 0, 0);
                accCard.addView(emTv);
            }

            LinearLayout accBtns = new LinearLayout(this);
            accBtns.setOrientation(LinearLayout.HORIZONTAL);
            setTopMargin(accBtns, 10);

            TextView btnWizard = makePill("Asistente inicial (5 pasos)", theme.primarySoft, theme.primary, theme.alphaColor(theme.primary, 90));
            btnWizard.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                OnboardingWizard.show(MainActivity.this, currentState, updatedState -> {
                    currentState = updatedState;
                    renderState();
                });
            });
            accBtns.addView(btnWizard);

            TextView btnLogout = makePill("Cerrar sesión", theme.negativeSoft, theme.negative, Color.TRANSPARENT);
            setLeftMargin(btnLogout, 8);
            btnLogout.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                showStyledDialog(makeDialogBuilder()
                        .setTitle("Cerrar sesión")
                        .setMessage("Se limpiará la caché local de este dispositivo. Tus datos siguen seguros en tu cuenta en la nube.")
                        .setPositiveButton("Cerrar sesión", (d2, w2) -> {
                            FinanceStore.signOutCloud(MainActivity.this);
                            currentState = FinanceStore.getCachedOrDemoJson(MainActivity.this);
                            renderState();
                            Toast.makeText(MainActivity.this, "Sesión cerrada", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("Cancelar", null));
            });
            accBtns.addView(btnLogout);

            HorizontalScrollView accBtnScroll = new HorizontalScrollView(this);
            accBtnScroll.setHorizontalScrollBarEnabled(false);
            accBtnScroll.addView(accBtns);
            accCard.addView(accBtnScroll);

            TextView btnReset = makeText("Restablecer mis datos en la nube...", 11.5f, theme.muted, false);
            btnReset.setPadding(0, dp(10), 0, 0);
            btnReset.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                confirmResetCloudAccount();
            });
            accCard.addView(btnReset);
        } else {
            accCard.addView(makeText("Espacio privado en la nube", 13.5f, theme.ink, true));
            TextView sub = makeText("Inicia sesión con tu cuenta de Google para aislar y sincronizar tus finanzas sin configurar hojas de cálculo.", 12, theme.muted, false);
            sub.setPadding(0, dp(3), 0, dp(10));
            accCard.addView(sub);

            TextView btnSign = makePill("Iniciar sesión con Google", theme.primary, theme.onPrimary, Color.TRANSPARENT);
            btnSign.setGravity(Gravity.CENTER);
            btnSign.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            btnSign.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            btnSign.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                startGoogleSignIn();
            });
            accCard.addView(btnSign);
        }
        box.addView(accCard);

        // 2. Sección: Seguridad y Privacidad
        TextView secHdr = makeMonoLabel("SEGURIDAD Y PRIVACIDAD");
        secHdr.setPadding(0, dp(14), 0, 0);
        box.addView(secHdr);

        LinearLayout secCard = makeCard(theme.surface2, theme.line, 16);
        setTopMargin(secCard, 6);

        LinearLayout lockRow = new LinearLayout(this);
        lockRow.setOrientation(LinearLayout.HORIZONTAL);
        lockRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView lockLbl = makeText("Bloqueo con huella / PIN del teléfono", 13, theme.ink, false);
        lockLbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch swLock = new Switch(this);
        styleSwitch(swLock);
        swLock.setChecked(FinanceStore.isAppLockEnabled(this));
        swLock.setOnCheckedChangeListener((btn, checked) -> {
            if (checked) {
                KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
                if (km == null || !km.isKeyguardSecure()) {
                    btn.setChecked(false);
                    Toast.makeText(this, "Activa primero un PIN o huella en los Ajustes de tu teléfono.", Toast.LENGTH_LONG).show();
                    return;
                }
            }
            FinanceStore.setAppLockEnabled(this, checked);
            markUnlockedNow();
        });
        lockRow.addView(lockLbl);
        lockRow.addView(swLock);
        secCard.addView(lockRow);

        LinearLayout hideRow = new LinearLayout(this);
        hideRow.setOrientation(LinearLayout.HORIZONTAL);
        hideRow.setGravity(Gravity.CENTER_VERTICAL);
        setTopMargin(hideRow, 10);
        TextView hideLbl = makeText("Ocultar pantalla en apps recientes", 13, theme.ink, false);
        hideLbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch swHide = new Switch(this);
        styleSwitch(swHide);
        swHide.setChecked(FinanceStore.isHideRecentsEnabled(this));
        swHide.setOnCheckedChangeListener((btn, checked) -> {
            FinanceStore.setHideRecentsEnabled(this, checked);
            applyWindowPrivacyFlags();
        });
        hideRow.addView(hideLbl);
        hideRow.addView(swHide);
        secCard.addView(hideRow);

        LinearLayout cutoffRow = new LinearLayout(this);
        cutoffRow.setOrientation(LinearLayout.HORIZONTAL);
        cutoffRow.setGravity(Gravity.CENTER_VERTICAL);
        setTopMargin(cutoffRow, 10);
        TextView cutoffLbl = makeText("Avisar fecha de corte de tarjetas (solo si hay saldo pendiente)", 13, theme.ink, false);
        cutoffLbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch swCutoff = new Switch(this);
        styleSwitch(swCutoff);
        swCutoff.setChecked(FinanceStore.isCutoffAlertsEnabled(this));
        swCutoff.setOnCheckedChangeListener((btn, checked) -> {
            FinanceStore.setCutoffAlertsEnabled(this, checked);
            if (checked) {
                ensurePostNotificationsPermissionIfNeeded(true);
            }
        });
        cutoffRow.addView(cutoffLbl);
        cutoffRow.addView(swCutoff);
        secCard.addView(cutoffRow);

        TextView btnPrivacy = makeText("Ver Política de Privacidad ↗", 12, theme.primary, true);
        btnPrivacy.setPadding(0, dp(10), 0, 0);
        btnPrivacy.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(FinanceStore.getCloudPortalUrl(this) + "/privacy")));
            } catch (Exception ignored) {
            }
        });
        secCard.addView(btnPrivacy);

        TextView btnDelAcc = makeText("Solicitar eliminación de cuenta y datos ↗", 12, theme.negative, false);
        btnDelAcc.setPadding(0, dp(8), 0, 0);
        btnDelAcc.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse(FinanceStore.getCloudPortalUrl(this) + "/delete-account")));
            } catch (Exception ignored) {
            }
        });
        secCard.addView(btnDelAcc);
        box.addView(secCard);

        // 3. Sección: Tema Norte
        TextView tvThemeLbl = makeMonoLabel("TEMA DE LA APP");
        tvThemeLbl.setPadding(0, dp(14), 0, 0);
        box.addView(tvThemeLbl);

        final String[] currentMode = new String[]{FinanceStore.getThemeMode(this)};
        final LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setPadding(0, dp(6), 0, dp(2));
        final String[] keys = new String[]{"dark", "light", "system"};
        final String[] labels = new String[]{"Oscuro", "Claro", "Sistema"};
        final TextView[] modeBtns = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView tv = makePill(labels[i],
                    keys[i].equals(currentMode[0]) ? theme.primarySoft : theme.surface2,
                    keys[i].equals(currentMode[0]) ? theme.primary : theme.muted,
                    keys[i].equals(currentMode[0]) ? theme.alphaColor(theme.primary, 90) : theme.line);
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) mLp.leftMargin = dp(6);
            tv.setLayoutParams(mLp);
            tv.setOnClickListener(v -> {
                currentMode[0] = keys[idx];
                for (int j = 0; j < 3; j++) {
                    boolean sel = (j == idx);
                    GradientDrawable gd = new GradientDrawable();
                    gd.setCornerRadius(dp(999));
                    gd.setColor(sel ? theme.primarySoft : theme.surface2);
                    gd.setStroke(dp(1), sel ? theme.alphaColor(theme.primary, 90) : theme.line);
                    modeBtns[j].setBackground(gd);
                    modeBtns[j].setTextColor(sel ? theme.primary : theme.muted);
                }
            });
            modeBtns[i] = tv;
            modeRow.addView(tv);
        }
        box.addView(modeRow);

        // 4. Sección: Actualizaciones y Versión (OTA)
        TextView updHdr = makeMonoLabel("ACTUALIZACIONES Y VERSIÓN");
        updHdr.setPadding(0, dp(14), 0, 0);
        box.addView(updHdr);

        LinearLayout updCard = makeCard(theme.surface2, theme.line, 16);
        setTopMargin(updCard, 6);
        updCard.setOrientation(LinearLayout.HORIZONTAL);
        updCard.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout verCol = new LinearLayout(this);
        verCol.setOrientation(LinearLayout.VERTICAL);
        verCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        verCol.addView(makeText("Versión instalada", 12, theme.muted, false));
        TextView tvVer = makeText(getAppVersionLabel(), 13.5f, theme.ink, true);
        NorteTheme.applyTabular(tvVer);
        verCol.addView(tvVer);
        updCard.addView(verCol);

        TextView btnCheckUpd = makePill("Buscar actualización", theme.primarySoft, theme.primary, theme.alphaColor(theme.primary, 90));
        btnCheckUpd.setOnClickListener(v -> checkForAppUpdate(true));
        updCard.addView(btnCheckUpd);
        box.addView(updCard);

        // 5. Sección colapsable: Conexión avanzada a Google Sheet (/exec opcional)
        final String existingUrl = FinanceStore.getScriptUrl(this);
        final boolean initiallyExpanded = !existingUrl.isEmpty() && !FinanceStore.hasCloudSession(this);

        final TextView advToggle = makeText(
                initiallyExpanded
                        ? "▾ Conexión avanzada a Google Sheet (/exec opcional)"
                        : "▸ Conexión avanzada a Google Sheet (/exec opcional)",
                12.5f, theme.muted, true);
        advToggle.setPadding(0, dp(14), 0, dp(6));
        box.addView(advToggle);

        final LinearLayout advBox = makeCard(theme.surface2, theme.line, 16);
        advBox.setVisibility(initiallyExpanded ? View.VISIBLE : View.GONE);
        advBox.addView(makeText("Opcional: si no usas cuenta Cloud y prefieres conectar tu propio Apps Script (Code.gs):", 11.5f, theme.muted, false));

        final EditText etUrl = makeDialogInput(
                "https://script.google.com/macros/s/.../exec",
                existingUrl,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI,
                true);
        advBox.addView(etUrl);

        final EditText etToken = makeDialogInput(
                "PIN opcional (vacío si no usas)",
                FinanceStore.getApiToken(this),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                true);
        advBox.addView(etToken);
        box.addView(advBox);

        advToggle.setOnClickListener(v -> {
            boolean show = advBox.getVisibility() != View.VISIBLE;
            advBox.setVisibility(show ? View.VISIBLE : View.GONE);
            advToggle.setText((show ? "▾ " : "▸ ") + "Conexión avanzada a Google Sheet (/exec opcional)");
        });

        holder[0] = showStyledDialog(makeDialogBuilder()
                .setTitle("Ajustes")
                .setView(sv)
                .setPositiveButton("Guardar", (d, w) -> {
                    String prevMode = FinanceStore.getThemeMode(this);
                    FinanceStore.setThemeMode(this, currentMode[0]);
                    String url = etUrl.getText().toString().trim();
                    String token = etToken.getText().toString().trim();
                    String prevUrl = FinanceStore.getScriptUrl(this);
                    FinanceStore.saveConfig(this, url, token, "auto");
                    if (!prevMode.equals(currentMode[0])) {
                        FinanzasWidgetProvider.updateAllWidgetsFromCache(this);
                        recreate();
                    } else if (!FinanceStore.hasCloudSession(this) && !url.isEmpty() && !url.equals(prevUrl)) {
                        syncFromSheet("auto", true);
                    } else {
                        FinanzasWidgetProvider.updateAllWidgetsFromCache(this);
                        renderState();
                    }
                })
                .setNegativeButton("Cerrar", null));
    }

    private void confirmResetCloudAccount() {
        showStyledDialog(makeDialogBuilder()
                .setTitle("Restablecer espacio financiero")
                .setMessage("¿Seguro que deseas borrar tus movimientos, tarjetas y cuentas actuales en la nube para volver a empezar desde el asistente de 5 pasos?")
                .setPositiveButton("Sí, restablecer", (d, w) -> {
                    tvSubtitle.setText("Restableciendo...");
                    executor.execute(() -> {
                        try {
                            JSONObject payload = new JSONObject().put("action", "resetAccount");
                            final JSONObject res = FinanceStore.sendAction(getApplicationContext(), payload);
                            FinanzasWidgetProvider.updateAllWidgetsFromCache(getApplicationContext());
                            mainHandler.post(() -> {
                                if (res.optBoolean("ok", false)) {
                                    currentState = res;
                                    onboardingShownThisSession = true;
                                    renderState();
                                    Toast.makeText(MainActivity.this, "Datos restablecidos ✓", Toast.LENGTH_SHORT).show();
                                    OnboardingWizard.show(MainActivity.this, currentState, updated -> {
                                        currentState = updated;
                                        renderState();
                                    });
                                } else {
                                    Toast.makeText(MainActivity.this, res.optString("error", "No se pudo restablecer"), Toast.LENGTH_LONG).show();
                                }
                            });
                        } catch (final Exception e) {
                            mainHandler.post(() -> Toast.makeText(MainActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show());
                        }
                    });
                })
                .setNegativeButton("Cancelar", null));
    }

    private void checkForAppUpdate(final boolean manual) {
        if (manual) {
            Toast.makeText(this, "Buscando actualizaciones...", Toast.LENGTH_SHORT).show();
        }
        final int localCode = getLocalVersionCode();
        final android.content.Context appCtx = getApplicationContext();
        executor.execute(() -> {
            try {
                final JSONObject rel = FinanceStore.checkAppUpdate(appCtx);
                final int remoteCode = rel.optInt("versionCode", 0);
                final String remoteName = rel.optString("versionName", "");
                final String apkUrl = rel.optString("apkUrl", "");
                final String notes = rel.optString("releaseNotes", "");
                mainHandler.post(() -> {
                    if (isFinishing()) return;
                    if (remoteCode > localCode && !apkUrl.isEmpty()) {
                        showStyledDialog(makeDialogBuilder()
                                .setTitle("Actualización disponible · v" + remoteName)
                                .setMessage((notes.isEmpty() ? "Hay una nueva versión de Mis Finanzas lista para instalar." : notes)
                                        + "\n\nVersión instalada: " + getAppVersionLabel()
                                        + "\nNueva versión: v" + remoteName + " (build " + remoteCode + ")")
                                .setPositiveButton("Descargar APK", (d, w) -> {
                                    try {
                                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)));
                                    } catch (Exception e) {
                                        Toast.makeText(MainActivity.this, "No se pudo abrir el enlace de descarga", Toast.LENGTH_LONG).show();
                                    }
                                })
                                .setNegativeButton("Más tarde", null));
                    } else if (manual) {
                        Toast.makeText(MainActivity.this,
                                "Ya tienes la última versión instalada (" + getAppVersionLabel() + ") ✓",
                                Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                if (manual) {
                    mainHandler.post(() -> Toast.makeText(MainActivity.this,
                            "No se pudo verificar actualizaciones: " + e.getMessage(),
                            Toast.LENGTH_LONG).show());
                }
            }
        });
    }

    private void showSheetPickerDialog() {
        if (currentState == null) return;
        JSONArray sheetsArr = currentState.optJSONArray("sheets");
        final List<String> options = new ArrayList<>();
        if (sheetsArr != null) {
            for (int i = 0; i < sheetsArr.length(); i++) options.add(sheetsArr.optString(i));
        }
        final String suggested = currentState.optString("suggestedCurrentMonth", "");
        final boolean hasCurrent = currentState.optBoolean("hasCurrentMonthSheet", true);
        final String createOpt = (!suggested.isEmpty() && !hasCurrent && FinanceStore.isConfigured(this))
                ? ("+ Crear \"" + suggested + "\"") : null;
        if (createOpt != null) options.add(createOpt);
        if (options.isEmpty()) return;

        final String[] items = options.toArray(new String[0]);
        showStyledDialog(makeDialogBuilder()
                .setTitle("Elegir mes")
                .setItems(items, (d, which) -> {
                    String picked = items[which];
                    if (createOpt != null && createOpt.equals(picked)) {
                        createMonthSheet(suggested);
                    } else {
                        FinanceStore.setSelectedSheet(this, picked);
                        if (FinanceStore.isConfigured(this)) syncFromSheet(picked, true);
                    }
                }));
    }

    private void createMonthSheet(final String monthName) {
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("action", "createMonth");
                payload.put("monthName", monthName);
                final JSONObject res = FinanceStore.sendAction(getApplicationContext(), payload);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(getApplicationContext());
                mainHandler.post(() -> {
                    if (res.optBoolean("ok", false)) {
                        FinanceStore.setSelectedSheet(MainActivity.this, res.optString("activeSheet", monthName));
                        currentState = res;
                        renderState();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> Toast.makeText(MainActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void attachPullToRefresh(final ScrollView scroll) {
        final float[] startY = new float[]{0f};
        final boolean[] tracking = new boolean[]{false};
        final int triggerPx = dp(52);
        final int maxPx = dp(72);

        scroll.setOnTouchListener((v, event) -> {
            if (isSyncing) return false;
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                tracking[0] = (scroll.getScrollY() == 0);
                startY[0] = event.getRawY();
            } else if (action == android.view.MotionEvent.ACTION_MOVE) {
                if (!tracking[0]) {
                    if (scroll.getScrollY() == 0) {
                        tracking[0] = true;
                        startY[0] = event.getRawY();
                    }
                    return false;
                }
                float dy = event.getRawY() - startY[0];
                if (dy > 8f && scroll.getScrollY() == 0) {
                    int h = Math.min(maxPx, Math.round(dy * 0.45f));
                    setPullIndicatorHeight(h, h >= triggerPx
                                    ? "↑ Suelta para actualizar"
                                    : "↓ Desliza para actualizar",
                            h >= triggerPx ? theme.primary : theme.muted);
                    return true;
                } else if (dy < 0) {
                    tracking[0] = false;
                    hidePullIndicator();
                }
            } else if (action == android.view.MotionEvent.ACTION_UP
                    || action == android.view.MotionEvent.ACTION_CANCEL) {
                if (tracking[0]) {
                    float dy = event.getRawY() - startY[0];
                    int h = Math.round(dy * 0.45f);
                    tracking[0] = false;
                    if (h >= triggerPx && action == android.view.MotionEvent.ACTION_UP) {
                        if (!FinanceStore.isConfigured(MainActivity.this)) {
                            hidePullIndicator();
                            showConfigDialog();
                        } else {
                            setPullIndicatorHeight(dp(40), "Actualizando...", theme.primary);
                            syncFromSheet(null, true);
                        }
                        return true;
                    }
                    hidePullIndicator();
                }
            }
            return false;
        });
    }

    private void setPullIndicatorHeight(int px, String label, int color) {
        if (tvPullIndicator == null) return;
        ViewGroup.LayoutParams lp = tvPullIndicator.getLayoutParams();
        lp.height = px;
        tvPullIndicator.setLayoutParams(lp);
        tvPullIndicator.setText(label);
        tvPullIndicator.setTextColor(color);
        tvPullIndicator.setVisibility(px > 0 ? View.VISIBLE : View.GONE);
    }

    private void hidePullIndicator() {
        setPullIndicatorHeight(0, "", theme.muted);
    }

    private void syncFromSheet(final String sheetOverride, final boolean showToast) {
        isSyncing = true;
        tvSubtitle.setText("Sincronizando...");
        final android.content.Context appCtx = getApplicationContext();
        executor.execute(() -> {
            try {
                final JSONObject res = FinanceStore.fetchSummary(appCtx, sheetOverride);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(appCtx);
                mainHandler.post(() -> {
                    isSyncing = false;
                    hidePullIndicator();
                    if (res.optBoolean("ok", false)) {
                        currentState = res;
                        renderState();
                        if (res.optBoolean("cloudMode", false)
                                && !res.optBoolean("onboardingCompleted", true)
                                && !onboardingShownThisSession) {
                            onboardingShownThisSession = true;
                            OnboardingWizard.show(MainActivity.this, currentState, updatedState -> {
                                currentState = updatedState;
                                renderState();
                            });
                        } else if (showToast) {
                            Toast.makeText(MainActivity.this, "Actualizado ✓", Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        tvSubtitle.setText("Error al sincronizar");
                        Toast.makeText(MainActivity.this, res.optString("error", "Error"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> {
                    isSyncing = false;
                    hidePullIndicator();
                    tvSubtitle.setText("Sin conexión");
                    Toast.makeText(MainActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void openQuickCapture(String mode) {
        Intent intent = new Intent(this, QuickCaptureActivity.class);
        intent.putExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION, mode);
        startActivityForResult(intent, REQ_QUICK_CAPTURE);
        overridePendingTransition(0, 0);
    }

    @SuppressWarnings("deprecation")
    private int getLocalVersionCode() {
        try {
            android.content.pm.PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pInfo.versionCode;
        } catch (Exception e) {
            return 20;
        }
    }

    @SuppressWarnings("deprecation")
    private String getAppVersionLabel() {
        try {
            android.content.pm.PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            return "v" + pInfo.versionName + " (build " + pInfo.versionCode + ")";
        } catch (Exception e) {
            return "desconocida";
        }
    }

    private double computeMonthlyTotal(String tipoTarget) {
        double sum = 0;
        JSONArray movs = currentState != null ? currentState.optJSONArray("movimientos") : null;
        if (movs != null) {
            for (int i = 0; i < movs.length(); i++) {
                JSONObject m = movs.optJSONObject(i);
                if (m != null && tipoTarget.equalsIgnoreCase(m.optString("tipo"))) {
                    sum += m.optDouble("monto", 0);
                }
            }
        }
        return sum;
    }

    private String normalizeDayKey(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (raw.matches("^\\d{4}-\\d{2}-\\d{2}$")) return raw;
        String[] p = raw.split("/");
        if (p.length == 3) {
            String d = p[0].length() == 1 ? "0" + p[0] : p[0];
            String mo = p[1].length() == 1 ? "0" + p[1] : p[1];
            return p[2] + "-" + mo + "-" + d;
        }
        return raw;
    }

    private String extractDayLabel(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (raw.matches("^\\d{4}-\\d{2}-\\d{2}$")) {
            return raw.substring(8, 10);
        }
        String[] p = raw.split("/");
        if (p.length >= 2) {
            return p[0].length() == 1 ? "0" + p[0] : p[0];
        }
        return "";
    }

    private double parseSafeDouble(String s) {
        try {
            return Double.parseDouble(s.trim().replace(",", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    private List<String> jsonArrayToList(JSONArray arr, String[] fallback) {
        List<String> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "").trim();
                if (!v.isEmpty() && !out.contains(v)) out.add(v);
            }
        }
        if (out.isEmpty()) {
            for (String f : fallback) out.add(f);
        }
        return out;
    }

    // --- Norte UI Builders ---

    private LinearLayout makeQuickAction(String label, int iconRes, boolean hasAlertBadge, View.OnClickListener click) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(4), dp(2), dp(4), dp(2));
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.setOnClickListener(click);

        FrameLayout tile = new FrameLayout(this);
        LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(dp(50), dp(50));
        tileLp.gravity = Gravity.CENTER_HORIZONTAL;
        tile.setLayoutParams(tileLp);
        GradientDrawable tBg = new GradientDrawable();
        tBg.setColor(theme.primarySoft);
        tBg.setCornerRadius(dp(15));
        tile.setBackground(tBg);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(theme.primary);
        iv.setLayoutParams(new FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER));
        tile.addView(iv);

        if (hasAlertBadge) {
            tvQuickAlertBadge = makeText("0", 9.5f, theme.accentInk, true);
            NorteTheme.applyTabular(tvQuickAlertBadge);
            tvQuickAlertBadge.setGravity(Gravity.CENTER);
            tvQuickAlertBadge.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            GradientDrawable bBg = new GradientDrawable();
            bBg.setShape(GradientDrawable.OVAL);
            bBg.setColor(theme.accent);
            bBg.setStroke(dp(2), theme.bg);
            tvQuickAlertBadge.setBackground(bBg);
            FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.TOP | Gravity.END);
            bLp.topMargin = dp(2);
            bLp.rightMargin = dp(2);
            tvQuickAlertBadge.setLayoutParams(bLp);
            tvQuickAlertBadge.setVisibility(View.GONE);
            tile.addView(tvQuickAlertBadge);
        }

        col.addView(tile);
        TextView lbl = makeText(label, 12f, theme.ink, false);
        lbl.setTypeface(NorteTheme.sansMedium(this));
        lbl.setGravity(Gravity.CENTER);
        lbl.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblLp.gravity = Gravity.CENTER_HORIZONTAL;
        lbl.setLayoutParams(lblLp);
        lbl.setPadding(0, dp(6), 0, 0);
        applyAutoShrinkSingleLine(lbl, 9, 12);
        col.addView(lbl);
        return col;
    }

    private LinearLayout makeNavItem(final int idx, String label, int iconRes) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.setOnClickListener(v -> switchTab(idx));

        FrameLayout pillHost = new FrameLayout(this);
        LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(dp(50), dp(28));
        phLp.gravity = Gravity.CENTER_HORIZONTAL;
        pillHost.setLayoutParams(phLp);
        View pillBg = new View(this);
        pillBg.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pillHost.addView(pillBg);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setLayoutParams(new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        pillHost.addView(iv);
        col.addView(pillHost);

        TextView lbl = makeText(label, 10.5f, theme.muted, false);
        lbl.setGravity(Gravity.CENTER);
        lbl.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        lbl.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        lbl.setPadding(dp(2), dp(3), dp(2), 0);
        applyAutoShrinkSingleLine(lbl, 8, 11);
        col.addView(lbl);

        navPillBgs[idx] = pillBg;
        navIcons[idx] = iv;
        navLabels[idx] = lbl;
        return col;
    }

    private void applyAutoShrinkSingleLine(TextView tv, int minSp, int maxSp) {
        tv.setSingleLine(true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            tv.setAutoSizeTextTypeUniformWithConfiguration(minSp, maxSp, 1, TypedValue.COMPLEX_UNIT_SP);
        }
    }

    private LinearLayout makeSectionHeader(String title, String actionText, View.OnClickListener onAction) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(18), dp(2), dp(8));

        TextView t = makeText(title, 15, theme.ink, true);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(t);

        if (actionText != null) {
            TextView act = makeText(actionText, 12.5f, onAction != null ? theme.primary : theme.muted, onAction != null);
            if (onAction != null) {
                act.setPadding(dp(8), dp(4), dp(4), dp(4));
                act.setOnClickListener(onAction);
            }
            row.addView(act);
        }
        return row;
    }

    private LinearLayout makeCard(int bg, int stroke, int radiusDp) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(15), dp(14), dp(15), dp(14));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(radiusDp));
        if (stroke != Color.TRANSPARENT) {
            gd.setStroke(dp(1), stroke);
        }
        c.setBackground(gd);
        return c;
    }

    private LinearLayout makeDotLabel(String label, int dotColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(dotColor);
        dot.setBackground(dg);
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dLp.rightMargin = dp(6);
        dot.setLayoutParams(dLp);
        row.addView(dot);
        row.addView(makeText(label, 11.5f, theme.muted, false));
        return row;
    }

    private FrameLayout makeCircleIconBtn(int iconRes, int tint) {
        FrameLayout f = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(theme.surface);
        bg.setStroke(dp(1), theme.line);
        f.setBackground(bg);
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(tint);
        iv.setLayoutParams(new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER));
        f.addView(iv);
        return f;
    }

    private TextView makeSegButton(String label) {
        TextView tv = makeText(label, 12.5f, theme.muted, false);
        tv.setGravity(Gravity.CENTER);
        tv.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, dp(38), 1f));
        return tv;
    }

    private void styleSegButton(TextView tv, boolean active) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(999));
        gd.setColor(active ? theme.primarySoft : Color.TRANSPARENT);
        tv.setBackground(gd);
        tv.setTextColor(active ? theme.primary : theme.muted);
        tv.setTypeface(active ? NorteTheme.sansSemiBold(this) : NorteTheme.sansMedium(this));
    }

    private TextView makePill(String text, int bg, int fg, int stroke) {
        TextView tv = makeText(text, 12, fg, true);
        tv.setGravity(Gravity.CENTER);
        tv.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(999));
        if (stroke != Color.TRANSPARENT) {
            gd.setStroke(dp(1), stroke);
        }
        tv.setBackground(gd);
        return tv;
    }

    private EditText makeDialogInput(String hint, String value, int inputType, boolean singleLine) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(theme.muted);
        et.setText(value == null ? "" : value);
        et.setTextColor(theme.ink);
        et.setTypeface(NorteTheme.sansMedium(this));
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        et.setSingleLine(singleLine);
        et.setInputType(inputType);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface2);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), theme.line);
        et.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        et.setLayoutParams(lp);
        return et;
    }

    private void styleSwitch(Switch sw) {
        if (sw == null || android.os.Build.VERSION.SDK_INT < 23) return;
        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{-android.R.attr.state_checked}
        };
        sw.setThumbTintList(new android.content.res.ColorStateList(
                states, new int[]{theme.primary, theme.muted}));
        sw.setTrackTintList(new android.content.res.ColorStateList(
                states, new int[]{theme.alphaColor(theme.primary, 110), theme.lineStrong}));
    }

    private AlertDialog.Builder makeDialogBuilder() {
        int dlgTheme = theme.dark
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;
        return new AlertDialog.Builder(this, dlgTheme);
    }

    private AlertDialog showStyledDialog(AlertDialog.Builder builder) {
        AlertDialog dlg = builder.create();
        dlg.setOnShowListener(d -> {
            android.view.Window w = dlg.getWindow();
            if (w != null) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(theme.surface);
                bg.setCornerRadius(dp(22));
                bg.setStroke(dp(1), theme.line);
                w.setBackgroundDrawable(bg);
            }
            android.widget.Button pos = dlg.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
            if (pos != null) {
                pos.setTextColor(theme.primary);
                pos.setTypeface(NorteTheme.sansSemiBold(this));
            }
            android.widget.Button neg = dlg.getButton(android.content.DialogInterface.BUTTON_NEGATIVE);
            if (neg != null) {
                neg.setTextColor(theme.muted);
                neg.setTypeface(NorteTheme.sansMedium(this));
            }
            android.widget.Button neu = dlg.getButton(android.content.DialogInterface.BUTTON_NEUTRAL);
            if (neu != null) {
                neu.setTextColor(theme.negative);
                neu.setTypeface(NorteTheme.sansMedium(this));
            }
        });
        dlg.show();
        return dlg;
    }

    private TextView makeMonoLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTextColor(theme.muted);
        tv.setTypeface(NorteTheme.monoMedium(this));
        tv.setLetterSpacing(0.08f);
        return tv;
    }

    private TextView makeText(String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(bold ? NorteTheme.sansSemiBold(this) : NorteTheme.sansRegular(this));
        return tv;
    }

    private ProgressBar makeBar(int color, int heightDp) {
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)));
        pb.setMax(100);
        setBarProgress(pb, 0, color);
        return pb;
    }

    private void setBarProgress(ProgressBar pb, int progress, int fillColor) {
        GradientDrawable track = new GradientDrawable();
        track.setColor(theme.surface2);
        track.setCornerRadius(dp(99));
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(fillColor);
        fill.setCornerRadius(dp(99));
        ClipDrawable clip = new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{track, clip});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        pb.setProgressDrawable(layers);
        pb.setProgress(progress);
    }

    private void setTopMargin(View v, int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(dpVal);
        v.setLayoutParams(lp);
    }

    private void setLeftMargin(View v, int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(dpVal);
        v.setLayoutParams(lp);
    }

    private int dp(int val) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, val, getResources().getDisplayMetrics()));
    }
}
