package com.finanzas.widget;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.TranslateAnimation;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Floating translucent bottom sheet triggered directly from the Home Screen Widget
 * ("- Gasto" / "+ Ingreso") or the app's quick actions / FAB.
 * Styled with the "Norte" design system (Light & Dark modes + IBM Plex + tabular nums).
 */
public class QuickCaptureActivity extends Activity {

    private NorteTheme theme;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static final String EXTRA_PREFILL_AMOUNT = "prefill_amount";
    public static final String EXTRA_PREFILL_DESC = "prefill_desc";
    public static final String EXTRA_PREFILL_CAT = "prefill_cat";
    public static final String EXTRA_PREFILL_METHOD = "prefill_method";
    public static final String EXTRA_PREFILL_TARGET_CARD = "prefill_target_card";
    public static final String EXTRA_PENDING_ID = "pending_detection_id";

    private JSONObject state;
    private boolean isExpense = true;
    private String amountBuffer = "";
    private String selectedCategory = "Comida";
    private String selectedMethod = "Efectivo";
    private String selectedTargetCard = "";
    private String pendingDetectionId = "";
    private boolean isSaving = false;

    private FrameLayout backdrop;
    private LinearLayout sheetCard;
    private TextView tabGasto;
    private TextView tabIngreso;
    private TextView tvAmount;
    private TextView tvSheetTag;
    private TextView tvCatLabel;
    private HorizontalScrollView catScroll;
    private LinearLayout catChipRow;
    private TextView tvTargetCardLabel;
    private HorizontalScrollView targetCardScroll;
    private LinearLayout targetCardChipRow;
    private TextView tvMethodLabel;
    private HorizontalScrollView methodScroll;
    private LinearLayout methodChipRow;
    private LinearLayout pendingBanner;
    private ScrollView sheetScroll;
    private LinearLayout numericKeypad;
    private EditText etNote;
    private TextView btnSave;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (getWindow() != null) {
            getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                            | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        if (FinanceStore.isHideRecentsEnabled(this)) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        theme = NorteTheme.of(this);
        state = FinanceStore.getCachedOrDemoJson(this);

        setContentView(buildUi());
        applyIntentPrefill(getIntent());
        animateIn();
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        theme = NorteTheme.of(this);
        state = FinanceStore.getCachedOrDemoJson(this);
        setContentView(buildUi());
        applyIntentPrefill(intent);
    }

    private void applyIntentPrefill(android.content.Intent intent) {
        String mode = intent != null ? intent.getStringExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION) : "gasto";
        isExpense = !"ingreso".equals(mode);
        amountBuffer = "";
        pendingDetectionId = "";
        initDefaultsFromState();

        String preDesc = "";
        String preTargetCard = "";
        if (intent != null) {
            String preAmount = intent.getStringExtra(EXTRA_PREFILL_AMOUNT);
            String descExtra = intent.getStringExtra(EXTRA_PREFILL_DESC);
            String preCat = intent.getStringExtra(EXTRA_PREFILL_CAT);
            String preMethod = intent.getStringExtra(EXTRA_PREFILL_METHOD);
            String targetExtra = intent.getStringExtra(EXTRA_PREFILL_TARGET_CARD);
            String pid = intent.getStringExtra(EXTRA_PENDING_ID);

            if (!TextUtils.isEmpty(preAmount)) amountBuffer = preAmount.trim();
            if (!TextUtils.isEmpty(descExtra)) preDesc = descExtra.trim();
            if (!TextUtils.isEmpty(preCat)) selectedCategory = matchOption(getCategoryList(), preCat.trim());
            if (!TextUtils.isEmpty(preMethod)) {
                List<String> pool = isExpense ? getPaymentList() : getIncomeDestList();
                selectedMethod = matchOption(pool, preMethod.trim());
            }
            if (!TextUtils.isEmpty(targetExtra)) preTargetCard = targetExtra.trim();
            if (!TextUtils.isEmpty(pid)) pendingDetectionId = pid.trim();
        }

        // Retroactive detection for "Pago de tarjetas de crédito propias"
        if (BankNotificationParser.isOwnCreditCardPaymentText(preDesc) || !TextUtils.isEmpty(preTargetCard)) {
            isExpense = true;
            selectedCategory = matchOption(getCategoryList(), "Tarjetas de Credito");
            selectedMethod = matchOption(getLiquidPaymentList(), "Nomina");
            String cardHint = !TextUtils.isEmpty(preTargetCard)
                    ? preTargetCard
                    : BankNotificationParser.guessTargetCreditCard(preDesc);
            if (!TextUtils.isEmpty(cardHint)) {
                selectedTargetCard = matchOption(getCreditCardOptions(), cardHint);
            }
        }

        etNote.setText(preDesc);
        if (!TextUtils.isEmpty(pendingDetectionId)) {
            tvSheetTag.setText("Autocompletado desde notificación · Revisa y guarda");
            tvSheetTag.setTextColor(theme.positive);
            if (pendingBanner != null) pendingBanner.setVisibility(View.GONE);
        } else {
            tvSheetTag.setText(state.optString("activeSheet", "Datos") + " · Hoy");
            tvSheetTag.setTextColor(theme.muted);
            renderPendingSuggestionBanner();
        }
        refreshModeUi();
    }

    private void initDefaultsFromState() {
        List<String> cats = getCategoryList();
        if (!cats.isEmpty()) {
            selectedCategory = cats.contains("Comida") ? "Comida" : cats.get(0);
        }
        List<String> methods = isExpense ? getPaymentList() : getIncomeDestList();
        if (!methods.isEmpty()) {
            selectedMethod = isExpense
                    ? (methods.contains("Efectivo") ? "Efectivo" : methods.get(0))
                    : (methods.contains("Nomina") ? "Nomina" : methods.get(0));
        }
        List<String> cards = getCreditCardOptions();
        if (!cards.isEmpty() && (TextUtils.isEmpty(selectedTargetCard) || !containsNormalized(cards, selectedTargetCard))) {
            selectedTargetCard = cards.get(0);
        }
    }

    private String matchOption(List<String> options, String rawTarget) {
        String normTarget = normalizeKey(rawTarget);
        for (String opt : options) {
            if (normalizeKey(opt).equals(normTarget)) return opt;
        }
        for (String opt : options) {
            String normOpt = normalizeKey(opt);
            if (normOpt.contains(normTarget) || normTarget.contains(normOpt)) return opt;
        }
        return rawTarget;
    }

    private String normalizeKey(String s) {
        if (s == null) return "";
        String lower = s.trim().toLowerCase(java.util.Locale.US);
        return lower
                .replace("á", "a").replace("é", "e").replace("í", "i")
                .replace("ó", "o").replace("ú", "u").replace("ñ", "n")
                .replaceAll("\\s+", " ");
    }

    private View buildUi() {
        backdrop = new FrameLayout(this);
        backdrop.setBackgroundColor(theme.dark ? Color.parseColor("#99040812") : Color.parseColor("#660F172A"));
        backdrop.setOnClickListener(v -> animateOutAndFinish());

        sheetCard = new LinearLayout(this);
        sheetCard.setOrientation(LinearLayout.VERTICAL);
        sheetCard.setPadding(dp(18), dp(10), dp(18), dp(18));
        sheetCard.setClickable(true);

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(theme.surface);
        float r = dp(24);
        cardBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        cardBg.setStroke(dp(1), theme.line);
        sheetCard.setBackground(cardBg);

        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sheetLp.gravity = Gravity.BOTTOM;
        sheetCard.setLayoutParams(sheetLp);

        // 1. Grab handle pill
        View handle = new View(this);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(40), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(12);
        handle.setLayoutParams(handleLp);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(theme.lineStrong);
        handleBg.setCornerRadius(dp(999));
        handle.setBackground(handleBg);
        sheetCard.addView(handle);

        // 2. Top row: Android pill segmented toggle (Gasto | Ingreso) + close icon button
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout segWrap = new LinearLayout(this);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setPadding(dp(3), dp(3), dp(3), dp(3));
        GradientDrawable segBg = new GradientDrawable();
        segBg.setColor(Color.TRANSPARENT);
        segBg.setCornerRadius(dp(999));
        segBg.setStroke(dp(1), theme.line);
        segWrap.setBackground(segBg);
        segWrap.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tabGasto = makeSegmentTab("Gasto");
        tabGasto.setOnClickListener(v -> switchMode(true));
        tabIngreso = makeSegmentTab("Ingreso");
        tabIngreso.setOnClickListener(v -> switchMode(false));
        segWrap.addView(tabGasto);
        segWrap.addView(tabIngreso);
        topRow.addView(segWrap);

        FrameLayout btnClose = new FrameLayout(this);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        closeLp.leftMargin = dp(8);
        btnClose.setLayoutParams(closeLp);
        GradientDrawable cBg = new GradientDrawable();
        cBg.setShape(GradientDrawable.OVAL);
        cBg.setColor(theme.surface2);
        btnClose.setBackground(cBg);
        ImageView closeIv = new ImageView(this);
        closeIv.setImageResource(R.drawable.ic_norte_close);
        closeIv.setColorFilter(theme.muted);
        FrameLayout.LayoutParams ciLp = new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER);
        closeIv.setLayoutParams(ciLp);
        btnClose.addView(closeIv);
        btnClose.setOnClickListener(v -> animateOutAndFinish());
        topRow.addView(btnClose);
        sheetCard.addView(topRow);

        // Wrap scrollable middle/inner content so S23 FE font zoom never clips keypad or Save button
        sheetScroll = new ScrollView(this);
        sheetScroll.setVerticalScrollBarEnabled(false);
        sheetScroll.setFillViewport(false);
        sheetScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout scrollBody = new LinearLayout(this);
        scrollBody.setOrientation(LinearLayout.VERTICAL);
        sheetScroll.addView(scrollBody);
        sheetCard.addView(sheetScroll);

        // 3. Hero Amount Display (tapping amount closes text keyboard and brings back numeric pad)
        tvAmount = makeText("$0.00", 36, theme.ink, true);
        NorteTheme.applyTabular(tvAmount);
        applyAutoShrinkSingleLine(tvAmount, 22, 36);
        tvAmount.setGravity(Gravity.CENTER);
        tvAmount.setPadding(0, dp(14), 0, dp(2));
        tvAmount.setOnClickListener(v -> dismissTextKeyboard());
        scrollBody.addView(tvAmount);

        String sheetName = state.optString("activeSheet", "Datos");
        tvSheetTag = makeText(sheetName + " · Hoy", 12, theme.muted, false);
        tvSheetTag.setGravity(Gravity.CENTER);
        tvSheetTag.setPadding(0, 0, 0, dp(10));
        scrollBody.addView(tvSheetTag);

        // 3b. 1-tap suggestion banner when a bank notification is waiting
        pendingBanner = new LinearLayout(this);
        pendingBanner.setOrientation(LinearLayout.HORIZONTAL);
        pendingBanner.setGravity(Gravity.CENTER_VERTICAL);
        pendingBanner.setPadding(dp(12), dp(9), dp(10), dp(9));
        GradientDrawable pbBg = new GradientDrawable();
        pbBg.setColor(theme.accentSoft);
        pbBg.setCornerRadius(dp(14));
        pbBg.setStroke(dp(1), theme.alphaColor(theme.accent, 90));
        pendingBanner.setBackground(pbBg);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.bottomMargin = dp(10);
        pendingBanner.setLayoutParams(pbLp);
        pendingBanner.setVisibility(View.GONE);
        scrollBody.addView(pendingBanner);

        // 4. Category chip selector (for Expense)
        tvCatLabel = makeMonoLabel("CATEGORÍA");
        tvCatLabel.setPadding(0, 0, 0, dp(6));
        scrollBody.addView(tvCatLabel);

        catScroll = new HorizontalScrollView(this);
        catScroll.setHorizontalScrollBarEnabled(false);
        catChipRow = new LinearLayout(this);
        catChipRow.setOrientation(LinearLayout.HORIZONTAL);
        catScroll.addView(catChipRow);
        scrollBody.addView(catScroll);

        // 4b. Target Credit Card selector (only visible when category is "Tarjetas de Credito")
        tvTargetCardLabel = makeMonoLabel("TARJETA A ABONAR");
        tvTargetCardLabel.setPadding(0, dp(10), 0, dp(6));
        tvTargetCardLabel.setVisibility(View.GONE);
        scrollBody.addView(tvTargetCardLabel);

        targetCardScroll = new HorizontalScrollView(this);
        targetCardScroll.setHorizontalScrollBarEnabled(false);
        targetCardChipRow = new LinearLayout(this);
        targetCardChipRow.setOrientation(LinearLayout.HORIZONTAL);
        targetCardScroll.addView(targetCardChipRow);
        targetCardScroll.setVisibility(View.GONE);
        scrollBody.addView(targetCardScroll);

        // 5. Payment Method / Destination chip selector
        tvMethodLabel = makeMonoLabel("MÉTODO DE PAGO");
        tvMethodLabel.setPadding(0, dp(10), 0, dp(6));
        scrollBody.addView(tvMethodLabel);

        methodScroll = new HorizontalScrollView(this);
        methodScroll.setHorizontalScrollBarEnabled(false);
        methodChipRow = new LinearLayout(this);
        methodChipRow.setOrientation(LinearLayout.HORIZONTAL);
        methodScroll.addView(methodChipRow);
        scrollBody.addView(methodScroll);

        // 6. Optional minimalist pill note input (never hidden behind keyboard)
        etNote = new EditText(this);
        etNote.setHint("Agregar nota o descripción (opcional)...");
        etNote.setHintTextColor(theme.muted);
        etNote.setTextColor(theme.ink);
        etNote.setTypeface(NorteTheme.sansRegular(this));
        etNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        etNote.setSingleLine(true);
        etNote.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        etNote.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        etNote.setPadding(dp(16), dp(11), dp(16), dp(11));
        GradientDrawable noteBg = new GradientDrawable();
        noteBg.setColor(theme.surface2);
        noteBg.setCornerRadius(dp(999));
        noteBg.setStroke(dp(1), theme.line);
        etNote.setBackground(noteBg);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
        noteLp.topMargin = dp(12);
        noteLp.bottomMargin = dp(10);
        etNote.setLayoutParams(noteLp);
        etNote.setOnFocusChangeListener((v, hasFocus) -> {
            if (numericKeypad != null) {
                numericKeypad.setVisibility(hasFocus ? View.GONE : View.VISIBLE);
            }
            if (hasFocus) {
                scrollNoteIntoView();
            }
        });
        etNote.setOnClickListener(v -> {
            if (numericKeypad != null) {
                numericKeypad.setVisibility(View.GONE);
            }
            scrollNoteIntoView();
        });
        etNote.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                dismissTextKeyboard();
                return true;
            }
            return false;
        });
        scrollBody.addView(etNote);

        // 7. Minimalist built-in Numeric Keypad (tucks away while typing text note)
        numericKeypad = buildNumericKeypad();
        scrollBody.addView(numericKeypad);

        // 8. Save Action Button
        btnSave = makeText("Guardar gasto", 15, Color.WHITE, true);
        btnSave.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        saveLp.topMargin = dp(12);
        btnSave.setLayoutParams(saveLp);
        btnSave.setOnClickListener(v -> submitQuickMovement());
        scrollBody.addView(btnSave);

        backdrop.addView(sheetCard);

        // Lift sheet above soft keyboard (IME) on Android 6 through Android 15 (targetSdk 35 edge-to-edge)
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            backdrop.setOnApplyWindowInsetsListener((v, insets) -> {
                int topInset;
                int navBottom;
                int imeBottom;
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    topInset = insets.getInsets(android.view.WindowInsets.Type.systemBars()).top;
                    navBottom = insets.getInsets(android.view.WindowInsets.Type.systemBars()).bottom;
                    imeBottom = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
                } else {
                    topInset = insets.getSystemWindowInsetTop();
                    navBottom = insets.getSystemWindowInsetBottom();
                    imeBottom = navBottom;
                }
                boolean imeVisible = imeBottom > dp(100);
                int bottomPad = Math.max(navBottom, imeBottom);
                backdrop.setPadding(0, topInset, 0, bottomPad);

                if (numericKeypad != null) {
                    if (imeVisible) {
                        numericKeypad.setVisibility(View.GONE);
                        scrollNoteIntoView();
                    } else if (etNote != null) {
                        etNote.clearFocus();
                        numericKeypad.setVisibility(View.VISIBLE);
                    }
                }
                return insets.consumeSystemWindowInsets();
            });
        }

        return backdrop;
    }

    private void scrollNoteIntoView() {
        if (sheetScroll == null || etNote == null) return;
        sheetScroll.postDelayed(() -> {
            if (sheetScroll != null && etNote != null) {
                sheetScroll.smoothScrollTo(0, Math.max(0, etNote.getTop() - dp(24)));
            }
        }, 90);
    }

    private void dismissTextKeyboard() {
        if (etNote != null) {
            etNote.clearFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(etNote.getWindowToken(), 0);
            }
        }
        if (numericKeypad != null) {
            numericKeypad.setVisibility(View.VISIBLE);
        }
    }

    private LinearLayout buildNumericKeypad() {
        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);

        String[][] rows = new String[][]{
                {"1", "2", "3"},
                {"4", "5", "6"},
                {"7", "8", "9"},
                {".", "0", "⌫"}
        };

        for (int r = 0; r < rows.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
            if (r > 0) rLp.topMargin = dp(6);
            row.setLayoutParams(rLp);

            for (int c = 0; c < rows[r].length; c++) {
                final String key = rows[r][c];
                TextView btn = makeText(key, "⌫".equals(key) ? 19 : 21, theme.ink, true);
                NorteTheme.applyTabular(btn);
                btn.setGravity(Gravity.CENTER);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(theme.surface2);
                bg.setCornerRadius(dp(14));
                btn.setBackground(bg);

                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (c > 0) bLp.leftMargin = dp(6);
                btn.setLayoutParams(bLp);
                btn.setOnClickListener(v -> onKeypadPress(key));
                row.addView(btn);
            }
            pad.addView(row);
        }
        return pad;
    }

    private void onKeypadPress(String key) {
        if ("⌫".equals(key)) {
            if (amountBuffer.length() > 0) {
                amountBuffer = amountBuffer.substring(0, amountBuffer.length() - 1);
            }
        } else if (".".equals(key)) {
            if (!amountBuffer.contains(".")) {
                amountBuffer = amountBuffer.isEmpty() ? "0." : amountBuffer + ".";
            }
        } else {
            int dotIdx = amountBuffer.indexOf('.');
            if (dotIdx != -1) {
                if (amountBuffer.length() - dotIdx > 2) return;
            } else if (amountBuffer.length() >= 8) {
                return;
            }
            if ("0".equals(amountBuffer) && !".".equals(key)) {
                amountBuffer = key;
            } else {
                amountBuffer += key;
            }
        }
        updateAmountDisplay();
    }

    private void updateAmountDisplay() {
        String shown = amountBuffer.isEmpty() ? "$0.00" : ("$" + amountBuffer);
        tvAmount.setText(shown);
        tvAmount.setTextColor(amountBuffer.isEmpty() ? theme.muted
                : (isExpense ? theme.ink : theme.positive));
    }

    private void switchMode(boolean expense) {
        if (isExpense == expense) return;
        isExpense = expense;
        List<String> methods = isExpense ? getPaymentList() : getIncomeDestList();
        if (!methods.isEmpty() && !methods.contains(selectedMethod)) {
            selectedMethod = isExpense
                    ? (methods.contains("Efectivo") ? "Efectivo" : methods.get(0))
                    : (methods.contains("Nomina") ? "Nomina" : methods.get(0));
        }
        refreshModeUi();
    }

    private void refreshModeUi() {
        GradientDrawable activeGasto = new GradientDrawable();
        activeGasto.setColor(theme.negativeSoft);
        activeGasto.setCornerRadius(dp(999));

        GradientDrawable activeIngreso = new GradientDrawable();
        activeIngreso.setColor(theme.positiveSoft);
        activeIngreso.setCornerRadius(dp(999));

        if (isExpense) {
            tabGasto.setBackground(activeGasto);
            tabGasto.setTextColor(theme.negative);
            tabGasto.setTypeface(NorteTheme.sansSemiBold(this));
            tabIngreso.setBackgroundColor(Color.TRANSPARENT);
            tabIngreso.setTextColor(theme.muted);
            tabIngreso.setTypeface(NorteTheme.sansMedium(this));
        } else {
            tabIngreso.setBackground(activeIngreso);
            tabIngreso.setTextColor(theme.positive);
            tabIngreso.setTypeface(NorteTheme.sansSemiBold(this));
            tabGasto.setBackgroundColor(Color.TRANSPARENT);
            tabGasto.setTextColor(theme.muted);
            tabGasto.setTypeface(NorteTheme.sansMedium(this));
        }

        tvCatLabel.setVisibility(isExpense ? View.VISIBLE : View.GONE);
        catScroll.setVisibility(isExpense ? View.VISIBLE : View.GONE);
        boolean isCardPay = isExpense && isCreditCardCategory(selectedCategory);
        tvMethodLabel.setText(isExpense
                ? (isCardPay ? "CUENTA DE ORIGEN (DE DÓNDE SALE)" : "MÉTODO DE PAGO")
                : "CUENTA DESTINO");
        etNote.setHint(isExpense ? "Nota opcional (ej. Café, Tacos...)" : "Concepto opcional (ej. Reembolso...)");

        GradientDrawable saveBg = new GradientDrawable();
        saveBg.setCornerRadius(dp(14));
        btnSave.setSingleLine(true);
        btnSave.setEllipsize(TextUtils.TruncateAt.END);
        if (isExpense) {
            saveBg.setColor(theme.primary);
            btnSave.setTextColor(theme.onPrimary);
            if (isCardPay && !TextUtils.isEmpty(selectedTargetCard)) {
                btnSave.setText(isSaving ? "Guardando..." : ("Guardar pago a " + selectedTargetCard));
            } else {
                btnSave.setText(isSaving ? "Guardando..." : "Guardar gasto");
            }
        } else {
            saveBg.setColor(theme.positive);
            btnSave.setTextColor(theme.dark ? Color.parseColor("#070C17") : Color.WHITE);
            btnSave.setText(isSaving ? "Guardando..." : "Guardar ingreso");
        }
        btnSave.setBackground(saveBg);

        rebuildChips();
        updateAmountDisplay();
    }

    private void renderPendingSuggestionBanner() {
        if (pendingBanner == null) return;
        pendingBanner.removeAllViews();
        JSONArray pending = FinanceStore.getPendingDetections(this);
        if (pending.length() == 0) {
            pendingBanner.setVisibility(View.GONE);
            return;
        }
        final JSONObject latest = pending.optJSONObject(0);
        if (latest == null) {
            pendingBanner.setVisibility(View.GONE);
            return;
        }
        final String rawCombined = (latest.optString("rawTitle", "") + " "
                + latest.optString("rawText", "") + " "
                + latest.optString("descripcion", "")).trim();
        final boolean ownCardPay = BankNotificationParser.isOwnCreditCardPaymentText(rawCombined);
        final boolean pIsExp = ownCardPay || "gasto".equalsIgnoreCase(latest.optString("tipo", "gasto"));
        final double pAmt = latest.optDouble("monto", 0);
        final String pDesc = latest.optString("descripcion", "");
        final String pCat = ownCardPay ? "Tarjetas de Credito" : latest.optString("categoria", "Comida");
        final String pMethod = ownCardPay ? "Nomina" : latest.optString("metodoPago", "Efectivo");
        final String pTargetCard = !latest.optString("tarjetaAbono", "").isEmpty()
                ? latest.optString("tarjetaAbono", "")
                : (ownCardPay ? BankNotificationParser.guessTargetCreditCard(rawCombined) : "");
        final String pId = latest.optString("id", "");

        ImageView bellIv = new ImageView(this);
        bellIv.setImageResource(R.drawable.ic_norte_bell);
        bellIv.setColorFilter(theme.accent);
        LinearLayout.LayoutParams biLp = new LinearLayout.LayoutParams(dp(16), dp(16));
        biLp.rightMargin = dp(8);
        bellIv.setLayoutParams(biLp);
        pendingBanner.addView(bellIv);

        String label = "Notif.: " + (pIsExp ? "−" : "+") + FinanceStore.formatMxn(pAmt) + " · " + pDesc;
        TextView txt = makeText(label, 12, theme.ink, true);
        NorteTheme.applyTabular(txt);
        txt.setSingleLine(true);
        txt.setEllipsize(TextUtils.TruncateAt.END);
        txt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pendingBanner.addView(txt);

        TextView btnUse = makeText("Usar", 11.5f, theme.accentInk, true);
        btnUse.setPadding(dp(11), dp(5), dp(11), dp(5));
        GradientDrawable uBg = new GradientDrawable();
        uBg.setColor(theme.accent);
        uBg.setCornerRadius(dp(999));
        btnUse.setBackground(uBg);
        pendingBanner.addView(btnUse);

        pendingBanner.setOnClickListener(v -> {
            isExpense = pIsExp;
            amountBuffer = String.format(java.util.Locale.US, "%.2f", pAmt);
            pendingDetectionId = pId;
            selectedCategory = matchOption(getCategoryList(), pCat);
            List<String> pool = ownCardPay ? getLiquidPaymentList() : (isExpense ? getPaymentList() : getIncomeDestList());
            selectedMethod = matchOption(pool, pMethod);
            if (!TextUtils.isEmpty(pTargetCard)) {
                selectedTargetCard = matchOption(getCreditCardOptions(), pTargetCard);
            }
            etNote.setText(pDesc);
            tvSheetTag.setText(ownCardPay
                    ? "Pago a TC desde Nómina · Elige la tarjeta y guarda"
                    : "Autocompletado desde notificación · Revisa y guarda");
            tvSheetTag.setTextColor(theme.positive);
            pendingBanner.setVisibility(View.GONE);
            refreshModeUi();
        });
        pendingBanner.setVisibility(View.VISIBLE);
    }

    private void rebuildChips() {
        catChipRow.removeAllViews();
        View activeCatView = null;
        if (isExpense) {
            List<String> cats = new ArrayList<>(getCategoryList());
            if (!TextUtils.isEmpty(selectedCategory) && !containsNormalized(cats, selectedCategory)) {
                cats.add(0, selectedCategory);
            }
            for (int i = 0; i < cats.size(); i++) {
                final String c = cats.get(i);
                boolean active = normalizeKey(c).equals(normalizeKey(selectedCategory));
                TextView chip = makeChip(c, active, true);
                if (i > 0) setLeftMargin(chip, 6);
                chip.setOnClickListener(v -> {
                    selectedCategory = c;
                    rebuildChips();
                });
                catChipRow.addView(chip);
                if (active) activeCatView = chip;
            }
        }

        boolean isCardPaymentCat = isExpense && isCreditCardCategory(selectedCategory);
        if (tvTargetCardLabel != null && targetCardScroll != null) {
            tvTargetCardLabel.setVisibility(isCardPaymentCat ? View.VISIBLE : View.GONE);
            targetCardScroll.setVisibility(isCardPaymentCat ? View.VISIBLE : View.GONE);
        }
        if (tvMethodLabel != null) {
            tvMethodLabel.setText(isExpense
                    ? (isCardPaymentCat ? "CUENTA DE ORIGEN (DE DÓNDE SALE)" : "MÉTODO DE PAGO")
                    : "CUENTA DESTINO");
        }
        targetCardChipRow.removeAllViews();
        if (isCardPaymentCat) {
            List<String> cards = getCreditCardOptions();
            if (!cards.isEmpty() && (TextUtils.isEmpty(selectedTargetCard) || !containsNormalized(cards, selectedTargetCard))) {
                selectedTargetCard = cards.get(0);
            }
            for (int i = 0; i < cards.size(); i++) {
                final String card = cards.get(i);
                boolean active = normalizeKey(card).equals(normalizeKey(selectedTargetCard));
                TextView chip = makeChip(card, active, false);
                if (i > 0) setLeftMargin(chip, 6);
                chip.setOnClickListener(v -> {
                    selectedTargetCard = card;
                    if (!isSaving && btnSave != null) {
                        btnSave.setText("Guardar pago a " + selectedTargetCard);
                    }
                    rebuildChips();
                });
                targetCardChipRow.addView(chip);
            }
            if (!isSaving && btnSave != null && !TextUtils.isEmpty(selectedTargetCard)) {
                btnSave.setText("Guardar pago a " + selectedTargetCard);
            }
            // Asegurar que la cuenta de origen sea líquida (default Nomina)
            if (FinanceStore.isCreditCardMethod(selectedMethod, state)) {
                selectedMethod = matchOption(getLiquidPaymentList(), "Nomina");
            }
        } else if (isExpense && !isSaving && btnSave != null) {
            btnSave.setText("Guardar gasto");
        }

        methodChipRow.removeAllViews();
        View activeMethodView = null;
        List<String> methods = new ArrayList<>(
                isCardPaymentCat ? getLiquidPaymentList() : (isExpense ? getPaymentList() : getIncomeDestList()));
        if (!TextUtils.isEmpty(selectedMethod) && !containsNormalized(methods, selectedMethod)) {
            if (!isCardPaymentCat || !FinanceStore.isCreditCardMethod(selectedMethod, state)) {
                methods.add(0, selectedMethod);
            }
        }
        for (int i = 0; i < methods.size(); i++) {
            final String m = methods.get(i);
            boolean active = normalizeKey(m).equals(normalizeKey(selectedMethod));
            TextView chip = makeChip(m, active, isExpense);
            if (i > 0) setLeftMargin(chip, 6);
            chip.setOnClickListener(v -> {
                selectedMethod = m;
                rebuildChips();
            });
            methodChipRow.addView(chip);
            if (active) activeMethodView = chip;
        }

        final View targetCat = activeCatView;
        if (targetCat != null && catScroll != null) {
            catScroll.post(() -> catScroll.smoothScrollTo(Math.max(0, targetCat.getLeft() - dp(16)), 0));
        }
        final View targetMethod = activeMethodView;
        if (targetMethod != null && methodScroll != null) {
            methodScroll.post(() -> methodScroll.smoothScrollTo(Math.max(0, targetMethod.getLeft() - dp(16)), 0));
        }
    }

    private boolean isCreditCardCategory(String cat) {
        String k = normalizeKey(cat);
        return k.contains("tarjeta") || k.contains("credito");
    }

    private boolean containsNormalized(List<String> list, String target) {
        String nt = normalizeKey(target);
        for (String item : list) {
            if (normalizeKey(item).equals(nt)) return true;
        }
        return false;
    }

    private void submitQuickMovement() {
        if (isSaving) return;
        double monto;
        try {
            monto = Double.parseDouble(amountBuffer);
        } catch (Exception e) {
            monto = 0;
        }
        if (monto <= 0) {
            Toast.makeText(this, "Ingresa un monto mayor a 0", Toast.LENGTH_SHORT).show();
            return;
        }

        isSaving = true;
        btnSave.setText("Guardando...");

        final String sheet = state.optString("activeSheet", "Datos");
        final String rawNote = etNote.getText().toString().trim();
        final String desc = TextUtils.isEmpty(rawNote)
                ? (isExpense ? selectedCategory : ("Ingreso " + selectedMethod))
                : rawNote;
        final double finalMonto = monto;

        final boolean isCardPayExpense = isExpense && isCreditCardCategory(selectedCategory) && !TextUtils.isEmpty(selectedTargetCard);
        final boolean isDirectCardAbono = !isExpense && FinanceStore.isCreditCardMethod(selectedMethod, state);
        final boolean isCardPurchase = isExpense && !isCardPayExpense && FinanceStore.isCreditCardMethod(selectedMethod, state);

        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                if (isCardPayExpense) {
                    String paymentDesc;
                    if (TextUtils.isEmpty(rawNote)) {
                        paymentDesc = "Pago de tarjetas de crédito propias · " + selectedTargetCard;
                    } else if (normalizeKey(rawNote).contains(FinanceStore.normalizeCardKey(selectedTargetCard))) {
                        paymentDesc = rawNote;
                    } else {
                        paymentDesc = rawNote + " (" + selectedTargetCard + ")";
                    }
                    payload.put("action", "creditPayment");
                    payload.put("sheet", sheet);
                    payload.put("tarjeta", selectedTargetCard);
                    payload.put("origen", selectedMethod);
                    payload.put("monto", finalMonto);
                    payload.put("fecha", FinanceStore.todayIso());
                    payload.put("descripcion", paymentDesc);
                } else if (isDirectCardAbono) {
                    payload.put("action", "creditPayment");
                    payload.put("sheet", sheet);
                    payload.put("tarjeta", selectedMethod);
                    payload.put("origen", "directo");
                    payload.put("monto", finalMonto);
                    payload.put("fecha", FinanceStore.todayIso());
                    payload.put("descripcion", desc);
                } else {
                    payload.put("action", isExpense ? "addExpense" : "addIncome");
                    payload.put("sheet", sheet);
                    payload.put("monto", finalMonto);
                    payload.put("fecha", FinanceStore.todayIso());
                    if (isExpense) {
                        payload.put("categoria", selectedCategory);
                        payload.put("descripcion", desc);
                        payload.put("metodoPago", selectedMethod);
                    } else {
                        payload.put("concepto", desc);
                        payload.put("destino", selectedMethod);
                    }
                }

                if (!TextUtils.isEmpty(pendingDetectionId)) {
                    payload.put("clientTxId", pendingDetectionId);
                }

                final JSONObject res = FinanceStore.sendAction(getApplicationContext(), payload);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(getApplicationContext());

                mainHandler.post(() -> {
                    isSaving = false;
                    if (res.optBoolean("ok", false)) {
                        if (!TextUtils.isEmpty(pendingDetectionId)) {
                            FinanceStore.removePendingDetection(getApplicationContext(), pendingDetectionId);
                        }
                        String label;
                        if (res.optBoolean("offlineQueued", false)) {
                            label = res.optString("message", "Guardado sin conexión · Se sincronizará automáticamente");
                        } else if (isCardPayExpense) {
                            label = "Abono " + FinanceStore.formatMxn(finalMonto) + " a " + selectedTargetCard + " ✓";
                        } else if (isDirectCardAbono) {
                            label = "Abono directo " + FinanceStore.formatMxn(finalMonto) + " a " + selectedMethod + " ✓";
                        } else if (isCardPurchase) {
                            label = "Compra " + FinanceStore.formatMxn(finalMonto) + " · Crédito actualizado ✓";
                        } else {
                            label = (isExpense ? "Gasto " : "Ingreso ")
                                    + FinanceStore.formatMxn(finalMonto) + " guardado ✓";
                        }
                        Toast.makeText(QuickCaptureActivity.this, label, Toast.LENGTH_SHORT).show();
                        setResult(RESULT_OK);
                        animateOutAndFinish();
                    } else {
                        btnSave.setText(isExpense ? "Guardar gasto" : "Guardar ingreso");
                        Toast.makeText(QuickCaptureActivity.this,
                                res.optString("error", "No se pudo guardar"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> {
                    isSaving = false;
                    btnSave.setText(isExpense ? "Guardar gasto" : "Guardar ingreso");
                    Toast.makeText(QuickCaptureActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void animateIn() {
        AlphaAnimation fade = new AlphaAnimation(0f, 1f);
        fade.setDuration(180);
        backdrop.startAnimation(fade);

        TranslateAnimation slide = new TranslateAnimation(
                Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, 1f,
                Animation.RELATIVE_TO_SELF, 0f);
        slide.setDuration(240);
        slide.setInterpolator(new DecelerateInterpolator());
        sheetCard.startAnimation(slide);
    }

    private void animateOutAndFinish() {
        TranslateAnimation slide = new TranslateAnimation(
                Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, 0f,
                Animation.RELATIVE_TO_SELF, 1f);
        slide.setDuration(180);
        slide.setAnimationListener(new Animation.AnimationListener() {
            @Override public void onAnimationStart(Animation animation) {}
            @Override public void onAnimationRepeat(Animation animation) {}
            @Override public void onAnimationEnd(Animation animation) {
                finish();
                overridePendingTransition(0, 0);
            }
        });
        sheetCard.startAnimation(slide);
    }

    @Override
    public void onBackPressed() {
        animateOutAndFinish();
    }

    private List<String> getCategoryList() {
        JSONObject catObj = state.optJSONObject("catalogos");
        return jsonArrayToList(catObj != null ? catObj.optJSONArray("categorias") : null,
                new String[]{"Comida", "Servicios", "Hijas", "Gasolina", "Entretenimiento", "Salud", "Auto", "Ropa"});
    }

    private List<String> getPaymentList() {
        JSONObject catObj = state.optJSONObject("catalogos");
        return jsonArrayToList(catObj != null ? catObj.optJSONArray("metodosPago") : null,
                new String[]{"Efectivo", "Nomina", "TC Banorte Clasic", "TC Amex", "Vales Despensa"});
    }

    private List<String> getLiquidPaymentList() {
        List<String> out = new ArrayList<>();
        out.add("Nomina");
        for (String m : getPaymentList()) {
            if (!FinanceStore.isCreditCardMethod(m, state) && !containsNormalized(out, m)) {
                out.add(m);
            }
        }
        return out;
    }

    private List<String> getIncomeDestList() {
        JSONObject catObj = state.optJSONObject("catalogos");
        List<String> raw = jsonArrayToList(catObj != null ? catObj.optJSONArray("destinosIngreso") : null,
                new String[]{"Nomina", "Efectivo", "Cetes", "GBM", "Vales Despensa"});
        List<String> out = new ArrayList<>();
        for (String m : raw) {
            if (!FinanceStore.isCreditCardMethod(m, state) && !containsNormalized(out, m)) {
                out.add(m);
            }
        }
        if (out.isEmpty()) {
            out.add("Nomina");
            out.add("Efectivo");
        }
        return out;
    }

    private List<String> getCreditCardOptions() {
        List<String> cards = FinanceStore.getCreditCardNames(state);
        if (!cards.isEmpty()) return cards;
        List<String> fb = new ArrayList<>();
        fb.add("Banorte Clásica");
        fb.add("Banorte Gold");
        fb.add("AMEX");
        fb.add("Liverpool TC");
        return fb;
    }

    private void applyAutoShrinkSingleLine(TextView tv, int minSp, int maxSp) {
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            tv.setAutoSizeTextTypeUniformWithConfiguration(minSp, maxSp, 1, TypedValue.COMPLEX_UNIT_SP);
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

    private TextView makeSegmentTab(String title) {
        TextView tv = makeText(title, 13, theme.muted, false);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, dp(9), 0, dp(9));
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return tv;
    }

    private TextView makeChip(String text, boolean active, boolean expenseTone) {
        int activeFg = expenseTone ? theme.primary : theme.positive;
        int activeBg = expenseTone ? theme.primarySoft : theme.positiveSoft;
        TextView tv = makeText(text, 12.5f, active ? activeFg : theme.ink2, active);
        tv.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(999));
        if (active) {
            gd.setColor(activeBg);
            gd.setStroke(dp(1), theme.alphaColor(activeFg, 90));
        } else {
            gd.setColor(theme.surface2);
        }
        tv.setBackground(gd);
        return tv;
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
