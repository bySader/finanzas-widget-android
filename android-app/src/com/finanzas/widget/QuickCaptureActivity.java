package com.finanzas.widget;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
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
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.TranslateAnimation;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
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
 * ("- Gasto" / "+ Ingreso") or the app's "+" FAB. Uses a built-in minimalist fintech
 * numeric keypad and one-tap chip selectors for ultra-fast entry without leaving context.
 */
public class QuickCaptureActivity extends Activity {

    private static final int COL_SHEET = Color.parseColor("#0F151E");
    private static final int COL_SURFACE = Color.parseColor("#17202C");
    private static final int COL_BORDER = Color.parseColor("#263244");
    private static final int COL_TEXT = Color.parseColor("#F8FAFC");
    private static final int COL_MUTED = Color.parseColor("#8B98A9");
    private static final int COL_EMERALD = Color.parseColor("#10B981");
    private static final int COL_EMERALD_DARK = Color.parseColor("#042419");
    private static final int COL_ROSE = Color.parseColor("#FB7185");
    private static final int COL_ROSE_BG = Color.parseColor("#2B161E");
    private static final int COL_ROSE_BORDER = Color.parseColor("#5D2434");

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static final String EXTRA_PREFILL_AMOUNT = "prefill_amount";
    public static final String EXTRA_PREFILL_DESC = "prefill_desc";
    public static final String EXTRA_PREFILL_CAT = "prefill_cat";
    public static final String EXTRA_PREFILL_METHOD = "prefill_method";
    public static final String EXTRA_PENDING_ID = "pending_detection_id";

    private JSONObject state;
    private boolean isExpense = true;
    private String amountBuffer = "";
    private String selectedCategory = "Comida";
    private String selectedMethod = "Efectivo";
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
    private TextView tvMethodLabel;
    private HorizontalScrollView methodScroll;
    private LinearLayout methodChipRow;
    private LinearLayout pendingBanner;
    private EditText etNote;
    private TextView btnSave;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        state = FinanceStore.getCachedOrDemoJson(this);

        setContentView(buildUi());
        applyIntentPrefill(getIntent());
        animateIn();
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        state = FinanceStore.getCachedOrDemoJson(this);
        applyIntentPrefill(intent);
    }

    private void applyIntentPrefill(android.content.Intent intent) {
        String mode = intent != null ? intent.getStringExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION) : "gasto";
        isExpense = !"ingreso".equals(mode);
        amountBuffer = "";
        pendingDetectionId = "";
        initDefaultsFromState();

        String preDesc = "";
        if (intent != null) {
            String preAmount = intent.getStringExtra(EXTRA_PREFILL_AMOUNT);
            String descExtra = intent.getStringExtra(EXTRA_PREFILL_DESC);
            String preCat = intent.getStringExtra(EXTRA_PREFILL_CAT);
            String preMethod = intent.getStringExtra(EXTRA_PREFILL_METHOD);
            String pid = intent.getStringExtra(EXTRA_PENDING_ID);

            if (!TextUtils.isEmpty(preAmount)) amountBuffer = preAmount.trim();
            if (!TextUtils.isEmpty(descExtra)) preDesc = descExtra.trim();
            if (!TextUtils.isEmpty(preCat)) selectedCategory = matchOption(getCategoryList(), preCat.trim());
            if (!TextUtils.isEmpty(preMethod)) {
                List<String> pool = isExpense ? getPaymentList() : getIncomeDestList();
                selectedMethod = matchOption(pool, preMethod.trim());
            }
            if (!TextUtils.isEmpty(pid)) pendingDetectionId = pid.trim();
        }

        etNote.setText(preDesc);
        if (!TextUtils.isEmpty(pendingDetectionId)) {
            tvSheetTag.setText("Autocompletado desde notificación · Revisa y guarda");
            tvSheetTag.setTextColor(COL_EMERALD);
            if (pendingBanner != null) pendingBanner.setVisibility(View.GONE);
        } else {
            tvSheetTag.setText(state.optString("activeSheet", "Datos") + " · Hoy");
            tvSheetTag.setTextColor(COL_MUTED);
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
        backdrop.setBackgroundColor(Color.parseColor("#8805080D"));
        backdrop.setOnClickListener(v -> animateOutAndFinish());

        sheetCard = new LinearLayout(this);
        sheetCard.setOrientation(LinearLayout.VERTICAL);
        sheetCard.setPadding(dp(18), dp(10), dp(18), dp(18));
        sheetCard.setClickable(true); // absorb taps inside sheet

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(COL_SHEET);
        float r = dp(26);
        cardBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        cardBg.setStroke(dp(1), COL_BORDER);
        sheetCard.setBackground(cardBg);

        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sheetLp.gravity = Gravity.BOTTOM;
        sheetCard.setLayoutParams(sheetLp);

        // 1. Grab handle pill
        View handle = new View(this);
        LinearLayout.LayoutParams handleLp = new LinearLayout.LayoutParams(dp(38), dp(4));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(12);
        handle.setLayoutParams(handleLp);
        GradientDrawable handleBg = new GradientDrawable();
        handleBg.setColor(Color.parseColor("#334155"));
        handleBg.setCornerRadius(dp(4));
        handle.setBackground(handleBg);
        sheetCard.addView(handle);

        // 2. Top row: Segmented toggle (Gasto | Ingreso) + close button
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout segWrap = new LinearLayout(this);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setPadding(dp(3), dp(3), dp(3), dp(3));
        GradientDrawable segBg = new GradientDrawable();
        segBg.setColor(COL_SURFACE);
        segBg.setCornerRadius(dp(14));
        segBg.setStroke(dp(1), COL_BORDER);
        segWrap.setBackground(segBg);
        segWrap.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tabGasto = makeSegmentTab("Gasto");
        tabGasto.setOnClickListener(v -> switchMode(true));
        tabIngreso = makeSegmentTab("Ingreso");
        tabIngreso.setOnClickListener(v -> switchMode(false));
        segWrap.addView(tabGasto);
        segWrap.addView(tabIngreso);
        topRow.addView(segWrap);

        TextView btnClose = makeText("✕", 16, COL_MUTED, true);
        btnClose.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        closeLp.leftMargin = dp(8);
        btnClose.setLayoutParams(closeLp);
        btnClose.setOnClickListener(v -> animateOutAndFinish());
        topRow.addView(btnClose);
        sheetCard.addView(topRow);

        // 3. Hero Amount Display
        tvAmount = makeText("$0.00", 40, COL_TEXT, true);
        tvAmount.setGravity(Gravity.CENTER);
        tvAmount.setPadding(0, dp(16), 0, dp(2));
        sheetCard.addView(tvAmount);

        String sheetName = state.optString("activeSheet", "Datos");
        tvSheetTag = makeText(sheetName + " · Hoy", 11.5f, COL_MUTED, false);
        tvSheetTag.setGravity(Gravity.CENTER);
        tvSheetTag.setPadding(0, 0, 0, dp(8));
        sheetCard.addView(tvSheetTag);

        // 3b. Sleek 1-tap suggestion banner when a bank notification is waiting
        pendingBanner = new LinearLayout(this);
        pendingBanner.setOrientation(LinearLayout.HORIZONTAL);
        pendingBanner.setGravity(Gravity.CENTER_VERTICAL);
        pendingBanner.setPadding(dp(12), dp(8), dp(12), dp(8));
        GradientDrawable pbBg = new GradientDrawable();
        pbBg.setColor(Color.parseColor("#112621"));
        pbBg.setCornerRadius(dp(12));
        pbBg.setStroke(dp(1), Color.parseColor("#1D594A"));
        pendingBanner.setBackground(pbBg);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.bottomMargin = dp(10);
        pendingBanner.setLayoutParams(pbLp);
        pendingBanner.setVisibility(View.GONE);
        sheetCard.addView(pendingBanner);

        // 4. Category chip selector (for Expense)
        tvCatLabel = makeText("CATEGORÍA", 10, COL_MUTED, true);
        tvCatLabel.setLetterSpacing(0.06f);
        tvCatLabel.setPadding(0, 0, 0, dp(6));
        sheetCard.addView(tvCatLabel);

        catScroll = new HorizontalScrollView(this);
        catScroll.setHorizontalScrollBarEnabled(false);
        catChipRow = new LinearLayout(this);
        catChipRow.setOrientation(LinearLayout.HORIZONTAL);
        catScroll.addView(catChipRow);
        sheetCard.addView(catScroll);

        // 5. Payment Method / Destination chip selector
        tvMethodLabel = makeText("MÉTODO DE PAGO", 10, COL_MUTED, true);
        tvMethodLabel.setLetterSpacing(0.06f);
        tvMethodLabel.setPadding(0, dp(10), 0, dp(6));
        sheetCard.addView(tvMethodLabel);

        methodScroll = new HorizontalScrollView(this);
        methodScroll.setHorizontalScrollBarEnabled(false);
        methodChipRow = new LinearLayout(this);
        methodChipRow.setOrientation(LinearLayout.HORIZONTAL);
        methodScroll.addView(methodChipRow);
        sheetCard.addView(methodScroll);

        // 6. Optional minimalist note input
        etNote = new EditText(this);
        etNote.setHint("Agregar nota o descripción (opcional)...");
        etNote.setHintTextColor(Color.parseColor("#64748B"));
        etNote.setTextColor(COL_TEXT);
        etNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        etNote.setSingleLine(true);
        etNote.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        etNote.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable noteBg = new GradientDrawable();
        noteBg.setColor(COL_SURFACE);
        noteBg.setCornerRadius(dp(12));
        noteBg.setStroke(dp(1), COL_BORDER);
        etNote.setBackground(noteBg);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = dp(12);
        noteLp.bottomMargin = dp(10);
        etNote.setLayoutParams(noteLp);
        sheetCard.addView(etNote);

        // 7. Minimalist built-in Numeric Keypad
        sheetCard.addView(buildNumericKeypad());

        // 8. Save Action Button
        btnSave = makeText("Guardar gasto", 15, COL_TEXT, true);
        btnSave.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        saveLp.topMargin = dp(12);
        btnSave.setLayoutParams(saveLp);
        btnSave.setOnClickListener(v -> submitQuickMovement());
        sheetCard.addView(btnSave);

        backdrop.addView(sheetCard);
        return backdrop;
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
                TextView btn = makeText(key, "⌫".equals(key) ? 19 : 21, COL_TEXT, true);
                btn.setGravity(Gravity.CENTER);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(Color.parseColor("#131B26"));
                bg.setCornerRadius(dp(12));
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
            // Restrict to 2 decimals and max 9 digits before decimal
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
        tvAmount.setTextColor(amountBuffer.isEmpty() ? Color.parseColor("#64748B")
                : (isExpense ? COL_TEXT : COL_EMERALD));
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
        // Segment styling
        GradientDrawable activeGasto = new GradientDrawable();
        activeGasto.setColor(COL_ROSE_BG);
        activeGasto.setCornerRadius(dp(11));
        activeGasto.setStroke(dp(1), COL_ROSE_BORDER);

        GradientDrawable activeIngreso = new GradientDrawable();
        activeIngreso.setColor(COL_EMERALD);
        activeIngreso.setCornerRadius(dp(11));

        if (isExpense) {
            tabGasto.setBackground(activeGasto);
            tabGasto.setTextColor(COL_ROSE);
            tabIngreso.setBackgroundColor(Color.TRANSPARENT);
            tabIngreso.setTextColor(COL_MUTED);
        } else {
            tabIngreso.setBackground(activeIngreso);
            tabIngreso.setTextColor(COL_EMERALD_DARK);
            tabGasto.setBackgroundColor(Color.TRANSPARENT);
            tabGasto.setTextColor(COL_MUTED);
        }

        tvCatLabel.setVisibility(isExpense ? View.VISIBLE : View.GONE);
        catScroll.setVisibility(isExpense ? View.VISIBLE : View.GONE);
        tvMethodLabel.setText(isExpense ? "MÉTODO DE PAGO" : "CUENTA DESTINO");
        etNote.setHint(isExpense ? "Nota opcional (ej. Café, Tacos...)" : "Concepto opcional (ej. Reembolso...)");

        GradientDrawable saveBg = new GradientDrawable();
        saveBg.setCornerRadius(dp(14));
        if (isExpense) {
            saveBg.setColor(COL_ROSE);
            btnSave.setTextColor(Color.parseColor("#2A0810"));
            btnSave.setText(isSaving ? "Guardando..." : "Guardar gasto");
        } else {
            saveBg.setColor(COL_EMERALD);
            btnSave.setTextColor(COL_EMERALD_DARK);
            btnSave.setText(isSaving ? "Guardando..." : "Guardar ingreso");
        }
        btnSave.setBackground(saveBg);

        rebuildChips();
        updateAmountDisplay();
    }

    private void renderPendingSuggestionBanner() {
        if (pendingBanner == null) return;
        pendingBanner.removeAllViews();
        org.json.JSONArray pending = FinanceStore.getPendingDetections(this);
        if (pending.length() == 0) {
            pendingBanner.setVisibility(View.GONE);
            return;
        }
        final JSONObject latest = pending.optJSONObject(0);
        if (latest == null) {
            pendingBanner.setVisibility(View.GONE);
            return;
        }
        final boolean pIsExp = "gasto".equalsIgnoreCase(latest.optString("tipo", "gasto"));
        final double pAmt = latest.optDouble("monto", 0);
        final String pDesc = latest.optString("descripcion", "");
        final String pCat = latest.optString("categoria", "Comida");
        final String pMethod = latest.optString("metodoPago", "Efectivo");
        final String pId = latest.optString("id", "");

        String label = "🔔 Notif.: " + (pIsExp ? "−" : "+") + FinanceStore.formatMxn(pAmt) + " · " + pDesc;
        TextView txt = makeText(label, 11.5f, Color.parseColor("#D1FAE5"), true);
        txt.setSingleLine(true);
        txt.setEllipsize(TextUtils.TruncateAt.END);
        txt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pendingBanner.addView(txt);

        TextView btnUse = makeText("Usar", 11.5f, COL_EMERALD_DARK, true);
        btnUse.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable uBg = new GradientDrawable();
        uBg.setColor(COL_EMERALD);
        uBg.setCornerRadius(dp(999));
        btnUse.setBackground(uBg);
        pendingBanner.addView(btnUse);

        pendingBanner.setOnClickListener(v -> {
            isExpense = pIsExp;
            amountBuffer = String.format(java.util.Locale.US, "%.2f", pAmt);
            pendingDetectionId = pId;
            selectedCategory = matchOption(getCategoryList(), pCat);
            selectedMethod = matchOption(isExpense ? getPaymentList() : getIncomeDestList(), pMethod);
            etNote.setText(pDesc);
            tvSheetTag.setText("Autocompletado desde notificación · Revisa y guarda");
            tvSheetTag.setTextColor(COL_EMERALD);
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

        methodChipRow.removeAllViews();
        View activeMethodView = null;
        List<String> methods = new ArrayList<>(isExpense ? getPaymentList() : getIncomeDestList());
        if (!TextUtils.isEmpty(selectedMethod) && !containsNormalized(methods, selectedMethod)) {
            methods.add(0, selectedMethod);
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

        // Smooth-scroll selected chips into view automatically
        final View targetCat = activeCatView;
        if (targetCat != null && catScroll != null) {
            catScroll.post(() -> catScroll.smoothScrollTo(Math.max(0, targetCat.getLeft() - dp(16)), 0));
        }
        final View targetMethod = activeMethodView;
        if (targetMethod != null && methodScroll != null) {
            methodScroll.post(() -> methodScroll.smoothScrollTo(Math.max(0, targetMethod.getLeft() - dp(16)), 0));
        }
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

        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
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

                final JSONObject res = FinanceStore.sendAction(getApplicationContext(), payload);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(getApplicationContext());

                mainHandler.post(() -> {
                    isSaving = false;
                    if (res.optBoolean("ok", false)) {
                        if (!TextUtils.isEmpty(pendingDetectionId)) {
                            FinanceStore.removePendingDetection(getApplicationContext(), pendingDetectionId);
                        }
                        String label = (isExpense ? "Gasto " : "Ingreso ")
                                + FinanceStore.formatMxn(finalMonto) + " guardado ✓";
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

    private List<String> getIncomeDestList() {
        JSONObject catObj = state.optJSONObject("catalogos");
        return jsonArrayToList(catObj != null ? catObj.optJSONArray("destinosIngreso") : null,
                new String[]{"Nomina", "Efectivo", "Cetes", "GBM", "Vales Despensa"});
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
        TextView tv = makeText(title, 13.5f, COL_MUTED, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, dp(8), 0, dp(8));
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return tv;
    }

    private TextView makeChip(String text, boolean active, boolean expenseTone) {
        TextView tv = makeText(text, 12,
                active ? (expenseTone ? COL_ROSE : COL_EMERALD_DARK) : COL_MUTED,
                active);
        tv.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(999));
        if (active) {
            gd.setColor(expenseTone ? COL_ROSE_BG : COL_EMERALD);
            gd.setStroke(dp(1), expenseTone ? COL_ROSE_BORDER : COL_EMERALD);
        } else {
            gd.setColor(COL_SURFACE);
            gd.setStroke(dp(1), COL_BORDER);
        }
        tv.setBackground(gd);
        return tv;
    }

    private TextView makeText(String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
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
