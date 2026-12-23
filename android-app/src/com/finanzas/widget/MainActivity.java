package com.finanzas.widget;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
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
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Redesigned v1.0.2 minimalist fintech companion app with 3 clean tabs:
 *  - Resumen: Hero balance + liquid account pills + Donut chart + sleek budget bars
 *  - Gráficos: Income vs Expense flow + Daily spending bar chart + Top categories
 *  - Movimientos: Clean interactive filters + search + spacious transaction rows
 */
public class MainActivity extends Activity {

    private static final int COL_BG = Color.parseColor("#090D12");
    private static final int COL_CARD = Color.parseColor("#111720");
    private static final int COL_SURFACE = Color.parseColor("#17202C");
    private static final int COL_BORDER = Color.parseColor("#1F2937");
    private static final int COL_TEXT = Color.parseColor("#F8FAFC");
    private static final int COL_MUTED = Color.parseColor("#8B98A9");
    private static final int COL_EMERALD = Color.parseColor("#10B981");
    private static final int COL_EMERALD_DARK = Color.parseColor("#042419");
    private static final int COL_WARN = Color.parseColor("#F59E0B");
    private static final int COL_ROSE = Color.parseColor("#FB7185");

    private static final int REQ_QUICK_CAPTURE = 4001;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private JSONObject currentState;
    private int activeTab = 0; // 0 = Resumen, 1 = Gráficos, 2 = Movimientos

    private String filterType = "todos";
    private String filterCategory = "";
    private String filterPayment = "";
    private String filterQuery = "";

    // Header
    private TextView tvSubtitle;
    private TextView btnSheetPicker;
    private LinearLayout notifBar;
    private TextView tvNotifBarTitle;
    private TextView tvNotifBarSub;
    private TextView tvNotifBarBadge;
    private TextView tvPullIndicator;
    private boolean isSyncing = false;

    // Tab containers
    private LinearLayout panelResumen;
    private LinearLayout panelCreditos;
    private LinearLayout panelGraficos;
    private LinearLayout panelMovs;

    // Bottom nav items
    private TextView navResumen;
    private TextView navCreditos;
    private TextView navGraficos;
    private TextView navMovs;

    // Resumen views
    private LinearLayout setupBanner;
    private TextView tvHeroBalance;
    private TextView tvHeroSub;
    private LinearLayout accountPillsRow;
    private LinearLayout inversionesContainer;
    private ChartsView.DonutChartView donutChart;
    private LinearLayout donutLegend;
    private LinearLayout budgetListContainer;

    // Créditos views
    private TextView tvCredNoInteres;
    private TextView tvCredMeta;
    private ProgressBar pbCredGlobal;
    private LinearLayout creditCardsContainer;

    // Gráficos views
    private TextView tvFlowIncome;
    private TextView tvFlowExpense;
    private TextView tvFlowNet;
    private ProgressBar pbFlowIncome;
    private ProgressBar pbFlowExpense;
    private ChartsView.DailyBarChartView dailyBarChart;
    private LinearLayout topCatsContainer;

    // Movimientos views
    private TextView btnTypeFilter;
    private TextView btnCatFilter;
    private TextView btnPayFilter;
    private TextView tvMovSummary;
    private LinearLayout movementsContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        if (w != null && android.os.Build.VERSION.SDK_INT >= 21) {
            w.setStatusBarColor(COL_BG);
            w.setNavigationBarColor(COL_BG);
        }

        currentState = FinanceStore.getCachedOrDemoJson(this);
        setContentView(buildRootLayout());
        renderState();
        switchTab(0);

        if (FinanceStore.isConfigured(this)) {
            syncFromSheet(null, false);
        }
        handleOpenNotifsIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleOpenNotifsIntent(intent);
    }

    private void handleOpenNotifsIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra(FinanzasWidgetProvider.EXTRA_OPEN_NOTIFS, false)) {
            intent.removeExtra(FinanzasWidgetProvider.EXTRA_OPEN_NOTIFS);
            mainHandler.postDelayed(this::showNotificationsPanelDialog, 140);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Refresh UI cleanly if QuickCaptureActivity saved a movement while app was paused
        currentState = FinanceStore.getCachedOrDemoJson(this);
        renderState();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_QUICK_CAPTURE && resultCode == RESULT_OK) {
            currentState = FinanceStore.getCachedOrDemoJson(this);
            renderState();
        }
    }

    private View buildRootLayout() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(COL_BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // 1. Minimalist Top Bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18), dp(14), dp(18), dp(10));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleCol.addView(makeText("Mis Finanzas", 19, COL_TEXT, true));
        tvSubtitle = makeText("Sincronizado", 11.5f, COL_MUTED, false);
        titleCol.addView(tvSubtitle);
        header.addView(titleCol);

        btnSheetPicker = makePill("Mes ▾", COL_SURFACE, COL_TEXT);
        btnSheetPicker.setOnClickListener(v -> showSheetPickerDialog());
        header.addView(btnSheetPicker);

        TextView btnSettings = makeIconBtn("⚙");
        setLeftMargin(btnSettings, 8);
        btnSettings.setOnClickListener(v -> showConfigDialog());
        header.addView(btnSettings);

        root.addView(header);

        // 1b. Roomy, thumb-friendly full-width Notificaciones Bancarias bar
        notifBar = new LinearLayout(this);
        notifBar.setOrientation(LinearLayout.HORIZONTAL);
        notifBar.setGravity(Gravity.CENTER_VERTICAL);
        notifBar.setMinimumHeight(dp(48));
        notifBar.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nbLp.leftMargin = dp(16);
        nbLp.rightMargin = dp(16);
        nbLp.bottomMargin = dp(8);
        notifBar.setLayoutParams(nbLp);
        notifBar.setOnClickListener(v -> showNotificationsPanelDialog());

        TextView bellIcon = makeText("🔔", 18, COL_TEXT, false);
        bellIcon.setPadding(0, 0, dp(10), 0);
        notifBar.addView(bellIcon);

        LinearLayout nbTextCol = new LinearLayout(this);
        nbTextCol.setOrientation(LinearLayout.VERTICAL);
        nbTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvNotifBarTitle = makeText("Notificaciones bancarias", 13, COL_TEXT, true);
        tvNotifBarSub = makeText("Toca para revisar o escanear", 11, COL_MUTED, false);
        nbTextCol.addView(tvNotifBarTitle);
        nbTextCol.addView(tvNotifBarSub);
        notifBar.addView(nbTextCol);

        tvNotifBarBadge = makeText("Abrir ›", 12, COL_TEXT, true);
        tvNotifBarBadge.setPadding(dp(12), dp(6), dp(12), dp(6));
        notifBar.addView(tvNotifBarBadge);

        root.addView(notifBar);

        // 1c. Minimalist Pull-to-Refresh Indicator (expands only while pulling down)
        tvPullIndicator = makeText("↓ Desliza para actualizar", 11.5f, COL_MUTED, true);
        tvPullIndicator.setGravity(Gravity.CENTER);
        tvPullIndicator.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));
        tvPullIndicator.setVisibility(View.GONE);
        root.addView(tvPullIndicator);

        // 2. Scrollable Tab Content Area
        final ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout contentHost = new LinearLayout(this);
        contentHost.setOrientation(LinearLayout.VERTICAL);
        contentHost.setPadding(dp(16), dp(6), dp(16), dp(92));

        panelResumen = buildResumenTab();
        panelCreditos = buildCreditosTab();
        panelGraficos = buildGraficosTab();
        panelMovs = buildMovimientosTab();

        contentHost.addView(panelResumen);
        contentHost.addView(panelCreditos);
        contentHost.addView(panelGraficos);
        contentHost.addView(panelMovs);

        scroll.addView(contentHost);
        attachPullToRefresh(scroll);
        root.addView(scroll);

        // 3. Minimalist Bottom Navigation Bar
        root.addView(makeDivider());
        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setBackgroundColor(COL_BG);
        navBar.setPadding(dp(8), dp(10), dp(8), dp(12));

        navResumen = makeNavItem("Resumen");
        navResumen.setOnClickListener(v -> switchTab(0));
        navCreditos = makeNavItem("Créditos");
        navCreditos.setOnClickListener(v -> switchTab(1));
        navGraficos = makeNavItem("Gráficos");
        navGraficos.setOnClickListener(v -> switchTab(2));
        navMovs = makeNavItem("Movs");
        navMovs.setOnClickListener(v -> switchTab(3));

        navBar.addView(navResumen);
        navBar.addView(navCreditos);
        navBar.addView(navGraficos);
        navBar.addView(navMovs);
        root.addView(navBar);

        frame.addView(root);

        // 4. Floating Minimalist "+" Button launching QuickCaptureActivity
        TextView fab = makeText("+", 26, COL_EMERALD_DARK, true);
        fab.setGravity(Gravity.CENTER);
        GradientDrawable fabBg = new GradientDrawable();
        fabBg.setShape(GradientDrawable.OVAL);
        fabBg.setColor(COL_EMERALD);
        fab.setBackground(fabBg);
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(54), dp(54));
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.rightMargin = dp(18);
        fabLp.bottomMargin = dp(68);
        fab.setLayoutParams(fabLp);
        fab.setOnClickListener(v -> openQuickCapture("gasto"));
        frame.addView(fab);

        return frame;
    }

    private LinearLayout buildResumenTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // Setup Banner (only visible when Sheet URL not configured yet)
        setupBanner = makeCard(Color.parseColor("#0E2620"), Color.parseColor("#1B5144"));
        setupBanner.setOnClickListener(v -> showConfigDialog());
        setupBanner.addView(makeText("Conecta tu Google Sheet", 13.5f, Color.parseColor("#6EE7B7"), true));
        TextView bd = makeText("Toca aquí para pegar la URL de Code.gs y sincronizar en vivo.", 12, Color.parseColor("#A7F3D0"), false);
        bd.setPadding(0, dp(3), 0, 0);
        setupBanner.addView(bd);
        wrap.addView(setupBanner);

        // Hero Balance Card
        LinearLayout hero = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(hero, 10);
        hero.addView(makeSectionLabel("DISPONIBLE TOTAL"));
        tvHeroBalance = makeText("$0.00", 34, COL_TEXT, true);
        tvHeroBalance.setPadding(0, dp(4), 0, dp(2));
        hero.addView(tvHeroBalance);
        tvHeroSub = makeText("Libre de presupuesto: $0", 12, COL_MUTED, false);
        hero.addView(tvHeroSub);

        HorizontalScrollView pillsScroll = new HorizontalScrollView(this);
        pillsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams psLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        psLp.topMargin = dp(14);
        pillsScroll.setLayoutParams(psLp);

        accountPillsRow = new LinearLayout(this);
        accountPillsRow.setOrientation(LinearLayout.HORIZONTAL);
        pillsScroll.addView(accountPillsRow);
        hero.addView(pillsScroll);
        wrap.addView(hero);

        // Inversiones Projection Card (Cetes 6% · GBM 3.5%)
        LinearLayout invCard = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(invCard, 12);
        invCard.addView(makeSectionLabel("PROYECCIÓN INVERSIONES (CETES 6% · GBM 3.5%)"));
        inversionesContainer = new LinearLayout(this);
        inversionesContainer.setOrientation(LinearLayout.VERTICAL);
        inversionesContainer.setPadding(0, dp(8), 0, 0);
        invCard.addView(inversionesContainer);
        wrap.addView(invCard);

        // Donut Chart Card
        LinearLayout donutCard = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(donutCard, 12);
        donutCard.addView(makeSectionLabel("DISTRIBUCIÓN DE GASTOS"));

        LinearLayout donutRow = new LinearLayout(this);
        donutRow.setOrientation(LinearLayout.HORIZONTAL);
        donutRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams drLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drLp.topMargin = dp(12);
        donutRow.setLayoutParams(drLp);

        donutChart = new ChartsView.DonutChartView(this);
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

        // Monthly Budget Progress Card
        LinearLayout presCard = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(presCard, 12);
        presCard.addView(makeSectionLabel("PRESUPUESTO MENSUAL"));
        budgetListContainer = new LinearLayout(this);
        budgetListContainer.setOrientation(LinearLayout.VERTICAL);
        budgetListContainer.setPadding(0, dp(6), 0, 0);
        presCard.addView(budgetListContainer);
        wrap.addView(presCard);

        return wrap;
    }

    private LinearLayout buildCreditosTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout hero = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(hero, 10);
        hero.addView(makeSectionLabel("PAGO PARA NO GENERAR INTERESES"));
        tvCredNoInteres = makeText("$0.00", 30, COL_TEXT, true);
        tvCredNoInteres.setPadding(0, dp(4), 0, dp(2));
        hero.addView(tvCredNoInteres);

        tvCredMeta = makeText("Deuda total: $0 · Disponible: $0", 12, COL_MUTED, false);
        hero.addView(tvCredMeta);

        pbCredGlobal = makeThinBar(COL_EMERALD);
        setTopMargin(pbCredGlobal, 12);
        hero.addView(pbCredGlobal);
        wrap.addView(hero);

        creditCardsContainer = new LinearLayout(this);
        creditCardsContainer.setOrientation(LinearLayout.VERTICAL);
        setTopMargin(creditCardsContainer, 12);
        wrap.addView(creditCardsContainer);

        return wrap;
    }

    private LinearLayout buildGraficosTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        // Ingresos vs Gastos Comparison Card
        LinearLayout flowCard = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(flowCard, 10);
        flowCard.addView(makeSectionLabel("FLUJO DEL MES"));

        tvFlowNet = makeText("$0.00", 26, COL_TEXT, true);
        tvFlowNet.setPadding(0, dp(4), 0, dp(12));
        flowCard.addView(tvFlowNet);

        LinearLayout incHead = new LinearLayout(this);
        incHead.setOrientation(LinearLayout.HORIZONTAL);
        TextView incLbl = makeText("Ingresos", 12, COL_MUTED, false);
        incLbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvFlowIncome = makeText("$0", 12.5f, COL_EMERALD, true);
        incHead.addView(incLbl);
        incHead.addView(tvFlowIncome);
        flowCard.addView(incHead);

        pbFlowIncome = makeThinBar(COL_EMERALD);
        setTopMargin(pbFlowIncome, 5);
        flowCard.addView(pbFlowIncome);

        LinearLayout expHead = new LinearLayout(this);
        expHead.setOrientation(LinearLayout.HORIZONTAL);
        setTopMargin(expHead, 12);
        TextView expLbl = makeText("Gastos", 12, COL_MUTED, false);
        expLbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tvFlowExpense = makeText("$0", 12.5f, COL_ROSE, true);
        expHead.addView(expLbl);
        expHead.addView(tvFlowExpense);
        flowCard.addView(expHead);

        pbFlowExpense = makeThinBar(COL_ROSE);
        setTopMargin(pbFlowExpense, 5);
        flowCard.addView(pbFlowExpense);
        wrap.addView(flowCard);

        // Daily Bar Chart Card
        LinearLayout barCard = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(barCard, 12);
        barCard.addView(makeSectionLabel("RITMO DIARIO DE GASTO"));
        TextView barHint = makeText("La barra en coral indica tu día de mayor gasto", 11, COL_MUTED, false);
        barHint.setPadding(0, dp(2), 0, dp(10));
        barCard.addView(barHint);

        dailyBarChart = new ChartsView.DailyBarChartView(this);
        dailyBarChart.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(175)));
        barCard.addView(dailyBarChart);
        wrap.addView(barCard);

        // Top Categories Ranking Card
        LinearLayout rankCard = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(rankCard, 12);
        rankCard.addView(makeSectionLabel("TOP CATEGORÍAS DEL MES"));
        topCatsContainer = new LinearLayout(this);
        topCatsContainer.setOrientation(LinearLayout.VERTICAL);
        topCatsContainer.setPadding(0, dp(6), 0, 0);
        rankCard.addView(topCatsContainer);
        wrap.addView(rankCard);

        return wrap;
    }

    private LinearLayout buildMovimientosTab() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout filterCard = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(filterCard, 10);

        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        btnTypeFilter = makePill("Tipo: Todos", COL_SURFACE, COL_TEXT);
        btnTypeFilter.setOnClickListener(v -> {
            if ("todos".equals(filterType)) filterType = "gasto";
            else if ("gasto".equals(filterType)) filterType = "ingreso";
            else filterType = "todos";
            renderMovementsOnly();
        });
        chipRow.addView(btnTypeFilter);

        btnCatFilter = makePill("Cat: Todas", COL_SURFACE, COL_TEXT);
        setLeftMargin(btnCatFilter, 6);
        btnCatFilter.setOnClickListener(v -> showCategoryFilterDialog());
        chipRow.addView(btnCatFilter);

        btnPayFilter = makePill("Pago: Todos", COL_SURFACE, COL_TEXT);
        setLeftMargin(btnPayFilter, 6);
        btnPayFilter.setOnClickListener(v -> showPaymentFilterDialog());
        chipRow.addView(btnPayFilter);
        filterCard.addView(chipRow);

        EditText etSearch = new EditText(this);
        etSearch.setHint("Buscar movimiento...");
        etSearch.setHintTextColor(Color.parseColor("#64748B"));
        etSearch.setTextColor(COL_TEXT);
        etSearch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        etSearch.setSingleLine(true);
        etSearch.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable sBg = new GradientDrawable();
        sBg.setColor(COL_SURFACE);
        sBg.setCornerRadius(dp(12));
        sBg.setStroke(dp(1), COL_BORDER);
        etSearch.setBackground(sBg);
        setTopMargin(etSearch, 10);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterQuery = s == null ? "" : s.toString().trim().toLowerCase();
                renderMovementsOnly();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        filterCard.addView(etSearch);

        tvMovSummary = makeText("", 11.5f, COL_MUTED, false);
        tvMovSummary.setPadding(0, dp(10), 0, 0);
        filterCard.addView(tvMovSummary);
        wrap.addView(filterCard);

        movementsContainer = new LinearLayout(this);
        movementsContainer.setOrientation(LinearLayout.VERTICAL);
        setTopMargin(movementsContainer, 10);
        wrap.addView(movementsContainer);

        return wrap;
    }

    private void switchTab(int idx) {
        activeTab = idx;
        panelResumen.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        panelCreditos.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        panelGraficos.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);
        panelMovs.setVisibility(idx == 3 ? View.VISIBLE : View.GONE);

        styleNavItem(navResumen, idx == 0);
        styleNavItem(navCreditos, idx == 1);
        styleNavItem(navGraficos, idx == 2);
        styleNavItem(navMovs, idx == 3);
    }

    private void styleNavItem(TextView tv, boolean active) {
        tv.setTextColor(active ? COL_EMERALD : COL_MUTED);
        tv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        if (active) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#112621"));
            bg.setCornerRadius(dp(999));
            tv.setBackground(bg);
        } else {
            tv.setBackgroundColor(Color.TRANSPARENT);
        }
    }

    private void renderState() {
        if (currentState == null) return;
        boolean configured = FinanceStore.isConfigured(this);
        setupBanner.setVisibility(configured ? View.GONE : View.VISIBLE);

        String activeSheet = currentState.optString("activeSheet", "Datos");
        String updatedAt = currentState.optString("updatedAt", "");
        btnSheetPicker.setText(activeSheet + " ▾");
        tvSubtitle.setText(configured ? ("Actualizado " + updatedAt) : "Vista previa (Demo)");

        // 1. Hero Balance & Account Pills
        JSONObject liq = currentState.optJSONObject("liquidez");
        double liqTotal = liq != null ? liq.optDouble("total", 0) : 0;
        tvHeroBalance.setText(FinanceStore.formatMxn(liqTotal));

        JSONObject pres = currentState.optJSONObject("presupuesto");
        double pRest = pres != null ? pres.optDouble("restante", 0) : 0;
        tvHeroSub.setText("Presupuesto libre este mes: " + FinanceStore.formatMxn(pRest));
        tvHeroSub.setTextColor(pRest < 0 ? COL_ROSE : COL_MUTED);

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
                    pg.setColor(COL_SURFACE);
                    pg.setCornerRadius(dp(12));
                    pg.setStroke(dp(1), COL_BORDER);
                    pill.setBackground(pg);
                    if (i > 0) {
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        lp.leftMargin = dp(8);
                        pill.setLayoutParams(lp);
                    }
                    pill.addView(makeText(c.optString("nombre", ""), 10.5f, COL_MUTED, false));
                    pill.addView(makeText(FinanceStore.formatMxn(c.optDouble("monto", 0)), 13, COL_TEXT, true));
                    accountPillsRow.addView(pill);
                }
            }
        }

        // 2. Inversiones Projection Card (Cetes 6% · GBM 3.5%)
        renderInversionesCard();

        // 3. Donut Chart & Budget Progress List
        renderDonutAndBudget(pres);

        // 4. Créditos Tab (Corte, Pago, No-Interest balance)
        renderCreditosTab();

        // 5. Charts Tab (Flow + Daily Bar Chart + Top Categories)
        renderChartsTab(pres);

        // 6. Movements Tab
        renderMovementsOnly();

        // 7. Pending Bank Notification badge
        updateNotifBadge();
    }

    private void updateNotifBadge() {
        if (notifBar == null) return;
        int count = FinanceStore.getPendingDetections(this).length();
        GradientDrawable barBg = new GradientDrawable();
        barBg.setCornerRadius(dp(14));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(999));

        if (count > 0) {
            barBg.setColor(Color.parseColor("#112621"));
            barBg.setStroke(dp(1), Color.parseColor("#1D594A"));
            tvNotifBarTitle.setText(count + (count == 1 ? " movimiento detectado" : " movimientos detectados"));
            tvNotifBarTitle.setTextColor(Color.parseColor("#D1FAE5"));
            tvNotifBarSub.setText("Toca para revisar y autocompletar");
            tvNotifBarSub.setTextColor(Color.parseColor("#6EE7B7"));

            pillBg.setColor(COL_EMERALD);
            tvNotifBarBadge.setText("Revisar (" + count + ")");
            tvNotifBarBadge.setTextColor(COL_EMERALD_DARK);
        } else {
            barBg.setColor(COL_CARD);
            barBg.setStroke(dp(1), COL_BORDER);
            tvNotifBarTitle.setText("Notificaciones bancarias");
            tvNotifBarTitle.setTextColor(COL_TEXT);
            boolean active = BankNotificationListener.isPermissionEnabled(this);
            tvNotifBarSub.setText(active ? "Detector activo · Toca para escanear" : "Activa el permiso para detectar gastos");
            tvNotifBarSub.setTextColor(COL_MUTED);

            pillBg.setColor(COL_SURFACE);
            pillBg.setStroke(dp(1), COL_BORDER);
            tvNotifBarBadge.setText("Escanear ›");
            tvNotifBarBadge.setTextColor(COL_TEXT);
        }
        notifBar.setBackground(barBg);
        tvNotifBarBadge.setBackground(pillBg);
    }

    private void showNotificationsPanelDialog() {
        final boolean enabled = BankNotificationListener.isPermissionEnabled(this);
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(10));
        sv.addView(box);

        TextView statusTv = new TextView(this);
        statusTv.setText(enabled
                ? "Acceso a notificaciones: ACTIVO ✓\nDetecta compras y abonos de tus bancos para confirmar con 1 toque."
                : "Acceso a notificaciones: DESACTIVADO\nActívalo para detectar compras y abonos automáticamente.");
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        box.addView(statusTv);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        setTopMargin(btnRow, 10);

        final AlertDialog[] holder = new AlertDialog[1];

        TextView btnPerm = makePill(enabled ? "Ajustes" : "Activar permiso", COL_SURFACE, COL_TEXT);
        btnPerm.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this, "Abre Ajustes → Acceso a notificaciones → Mis Finanzas", Toast.LENGTH_LONG).show();
            }
        });
        btnRow.addView(btnPerm);

        TextView btnScan = makePill("Escanear actuales", COL_EMERALD, COL_EMERALD_DARK);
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
                updateNotifBadge();
                if (holder[0] != null) holder[0].dismiss();
                showNotificationsPanelDialog();
            }
        });
        btnRow.addView(btnScan);
        box.addView(btnRow);

        JSONArray pending = FinanceStore.getPendingDetections(this);
        TextView pHead = new TextView(this);
        pHead.setText("\nPendientes por confirmar (" + pending.length() + "):");
        pHead.setTypeface(Typeface.DEFAULT_BOLD);
        pHead.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        box.addView(pHead);

        if (pending.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText("No hay movimientos pendientes. Cuando llegue una alerta bancaria (o al tocar 'Escanear actuales') aparecerá aquí.");
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            empty.setPadding(0, dp(6), 0, dp(4));
            box.addView(empty);
        } else {
            for (int i = 0; i < pending.length(); i++) {
                final JSONObject item = pending.optJSONObject(i);
                if (item == null) continue;
                final boolean isExp = "gasto".equalsIgnoreCase(item.optString("tipo", "gasto"));
                final String pid = item.optString("id", "");

                LinearLayout row = makeCard(COL_CARD, COL_BORDER);
                row.setPadding(dp(12), dp(10), dp(12), dp(10));
                setTopMargin(row, 8);

                String titleTxt = (isExp ? "− " : "+ ")
                        + FinanceStore.formatMxn(item.optDouble("monto", 0))
                        + "  ·  " + item.optString("descripcion", "");
                row.addView(makeText(titleTxt, 13, isExp ? COL_ROSE : COL_EMERALD, true));
                row.addView(makeText(item.optString("categoria", "") + " · " + item.optString("metodoPago", "")
                        + " · " + item.optString("appLabel", ""), 11, COL_MUTED, false));

                String rawLine = (item.optString("rawTitle", "") + " — " + item.optString("rawText", "")).trim();
                if (!rawLine.isEmpty()) {
                    TextView rt = makeText(rawLine, 10.5f, Color.parseColor("#64748B"), false);
                    rt.setPadding(0, dp(3), 0, 0);
                    row.addView(rt);
                }

                LinearLayout actions = new LinearLayout(this);
                actions.setOrientation(LinearLayout.HORIZONTAL);
                setTopMargin(actions, 8);

                TextView btnReg = makePill("Registrar", COL_EMERALD, COL_EMERALD_DARK);
                btnReg.setOnClickListener(v -> {
                    if (holder[0] != null) holder[0].dismiss();
                    Intent qi = new Intent(this, QuickCaptureActivity.class);
                    qi.putExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION, isExp ? "gasto" : "ingreso");
                    qi.putExtra(QuickCaptureActivity.EXTRA_PREFILL_AMOUNT, String.format(java.util.Locale.US, "%.2f", item.optDouble("monto", 0)));
                    qi.putExtra(QuickCaptureActivity.EXTRA_PREFILL_DESC, item.optString("descripcion", ""));
                    qi.putExtra(QuickCaptureActivity.EXTRA_PREFILL_CAT, item.optString("categoria", "Comida"));
                    qi.putExtra(QuickCaptureActivity.EXTRA_PREFILL_METHOD, item.optString("metodoPago", "Efectivo"));
                    qi.putExtra(QuickCaptureActivity.EXTRA_PENDING_ID, pid);
                    startActivityForResult(qi, REQ_QUICK_CAPTURE);
                    overridePendingTransition(0, 0);
                });
                actions.addView(btnReg);

                TextView btnSkip = makePill("Descartar", COL_SURFACE, COL_MUTED);
                setLeftMargin(btnSkip, 8);
                btnSkip.setOnClickListener(v -> {
                    FinanceStore.removePendingDetection(this, pid);
                    updateNotifBadge();
                    if (holder[0] != null) holder[0].dismiss();
                    showNotificationsPanelDialog();
                });
                actions.addView(btnSkip);

                row.addView(actions);
                box.addView(row);
            }
        }

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("Notificaciones bancarias")
                .setView(sv)
                .setNegativeButton("Cerrar", null);
        if (pending.length() > 0) {
            b.setNeutralButton("Limpiar todo", (d, w) -> {
                FinanceStore.clearPendingDetections(this);
                updateNotifBadge();
            });
        }
        holder[0] = b.show();
    }

    private void renderInversionesCard() {
        inversionesContainer.removeAllViews();
        JSONObject inv = currentState.optJSONObject("inversiones");
        JSONArray cuentas = inv != null ? inv.optJSONArray("cuentas") : null;

        if (cuentas == null || cuentas.length() == 0) {
            inversionesContainer.addView(makeText(
                    "Actualiza Code.gs en Apps Script (Administrar implementaciones → Nueva versión) para ver la proyección automática de Cetes (6%) y GBM (3.5%).",
                    11.5f, COL_MUTED, false));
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

            LinearLayout row = makeCard(COL_SURFACE, COL_BORDER);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            if (i > 0) setTopMargin(row, 8);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);

            TextView title = makeText(nombre + "  ·  " + tasa + "% anual", 12.5f, COL_TEXT, true);
            title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(title);
            top.addView(makeText(FinanceStore.formatMxn(proyHoy), 14, COL_EMERALD, true));
            row.addView(top);

            String sub = "Base: " + FinanceStore.formatMxn(base) + " (" + fechaBase + ") · +"
                    + FinanceStore.formatMxn(ganancia) + " en " + dias + "d";
            TextView tvSub = makeText(sub, 11, COL_MUTED, false);
            tvSub.setPadding(0, dp(3), 0, 0);
            row.addView(tvSub);

            String rates = "Diario: +" + FinanceStore.formatMxn(diario)
                    + "  ·  Mensual est.: +" + FinanceStore.formatMxn(mensual)
                    + "  ·  Toca para ajustar";
            TextView tvRates = makeText(rates, 10.5f, Color.parseColor("#64748B"), false);
            tvRates.setPadding(0, dp(2), 0, 0);
            row.addView(tvRates);

            final double finalProy = proyHoy;
            row.setOnClickListener(v -> showUpdateInvestmentDialog(nombre, base, finalProy));
            inversionesContainer.addView(row);
        }
    }

    private void showUpdateInvestmentDialog(final String cuenta, final double base, final double proyectado) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));

        TextView info = new TextView(this);
        info.setText("Base en Sheet: " + FinanceStore.formatMxn(base)
                + "\nProyección a hoy: " + FinanceStore.formatMxn(proyectado)
                + "\n\nEscribe el saldo real que ves en la app de " + cuenta + " (o deja la proyección):");
        info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        box.addView(info);

        final EditText etMonto = new EditText(this);
        etMonto.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        etMonto.setText(String.format(java.util.Locale.US, "%.2f", proyectado));
        box.addView(etMonto);

        new AlertDialog.Builder(this)
                .setTitle("Actualizar " + cuenta)
                .setView(box)
                .setPositiveButton("Guardar en Sheet", (d, w) -> {
                    double val;
                    try {
                        val = Double.parseDouble(etMonto.getText().toString().trim().replace(",", ""));
                    } catch (Exception ex) {
                        Toast.makeText(this, "Monto inválido", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    sendInvestmentUpdate(cuenta, val);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void sendInvestmentUpdate(final String cuenta, final double monto) {
        final String sheet = currentState != null ? currentState.optString("activeSheet", "Datos") : "Datos";
        tvSubtitle.setText("Actualizando " + cuenta + "...");
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("action", "updateInvestment");
                payload.put("sheet", sheet);
                payload.put("cuenta", cuenta);
                payload.put("monto", monto);
                final JSONObject res = FinanceStore.sendAction(getApplicationContext(), payload);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(getApplicationContext());
                mainHandler.post(() -> {
                    if (res.optBoolean("ok", false)) {
                        currentState = res;
                        renderState();
                        Toast.makeText(MainActivity.this, cuenta + " actualizado ✓", Toast.LENGTH_SHORT).show();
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

    private void renderCreditosTab() {
        creditCardsContainer.removeAllViews();
        JSONObject cred = currentState.optJSONObject("creditos");
        if (cred == null || !cred.optBoolean("disponible", false)) {
            tvCredNoInteres.setText("$0.00");
            tvCredMeta.setText("Actualiza Code.gs en Apps Script para sincronizar la pestaña Creditos.");
            setBarProgress(pbCredGlobal, 0, COL_EMERALD);
            creditCardsContainer.addView(makeText(
                    "Cuando pegues el nuevo Code.gs en tu Google Sheet (Implementar → Administrar implementaciones → Nueva versión), aquí verás tus tarjetas, fechas de corte/pago y el monto exacto para no generar intereses.",
                    12, COL_MUTED, false));
            return;
        }

        double noInt = cred.optDouble("totalPagoNoIntereses", 0);
        double deuda = cred.optDouble("totalDeuda", 0);
        double disp = cred.optDouble("totalDisponible", 0);
        double linea = cred.optDouble("totalLinea", 0);
        double usoPct = cred.optDouble("usoGlobalPct", 0);

        tvCredNoInteres.setText(FinanceStore.formatMxn(noInt));
        tvCredNoInteres.setTextColor(noInt > 0 ? COL_TEXT : COL_EMERALD);
        tvCredMeta.setText("Deuda total: " + FinanceStore.formatMxn(deuda)
                + "  ·  Disp.: " + FinanceStore.formatMxn(disp)
                + " (" + String.format(java.util.Locale.US, "%.0f%%", usoPct) + " uso)");
        int barColor = usoPct >= 70 ? COL_ROSE : (usoPct >= 40 ? COL_WARN : COL_EMERALD);
        setBarProgress(pbCredGlobal, (int) Math.round(Math.min(100, Math.max(0, usoPct))), barColor);

        JSONArray tarjetas = cred.optJSONArray("tarjetas");
        if (tarjetas == null || tarjetas.length() == 0) {
            creditCardsContainer.addView(makeText("No se encontraron tarjetas en la pestaña Creditos.", 12, COL_MUTED, false));
            return;
        }

        for (int i = 0; i < tarjetas.length(); i++) {
            JSONObject t = tarjetas.optJSONObject(i);
            if (t == null) continue;

            LinearLayout card = makeCard(COL_CARD, COL_BORDER);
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

            TextView nameTv = makeText(nombre, 15, COL_TEXT, true);
            nameTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(nameTv);

            String badgeTxt = dPago == 0 ? "Paga hoy" : (dPago == 1 ? "Mañana" : ("Pago en " + dPago + "d"));
            int badgeCol = (sFecha > 0 && dPago <= 5) ? COL_ROSE
                    : ((sFecha > 0 && dPago <= 10) ? COL_WARN : COL_MUTED);
            TextView badge = makeText(badgeTxt, 11, badgeCol, true);
            badge.setPadding(dp(9), dp(4), dp(9), dp(4));
            GradientDrawable bBg = new GradientDrawable();
            bBg.setCornerRadius(dp(999));
            bBg.setColor((sFecha > 0 && dPago <= 5) ? Color.parseColor("#2B161E")
                    : ((sFecha > 0 && dPago <= 10) ? Color.parseColor("#2A2210") : COL_SURFACE));
            badge.setBackground(bBg);
            top.addView(badge);
            card.addView(top);

            TextView dueLabel = makeText("No generar intereses: " + FinanceStore.formatMxn(sFecha),
                    13.5f, sFecha > 0 ? COL_TEXT : COL_EMERALD, true);
            dueLabel.setPadding(0, dp(6), 0, dp(2));
            card.addView(dueLabel);

            card.addView(makeText("Corte: " + fCorte + "  ·  Pago: " + fPago, 11.5f, COL_MUTED, false));

            int tcColor = tUso >= 70 ? COL_ROSE : (tUso >= 40 ? COL_WARN : COL_EMERALD);
            ProgressBar tBar = makeThinBar(tcColor);
            setTopMargin(tBar, 9);
            setBarProgress(tBar, (int) Math.round(Math.min(100, Math.max(0, tUso))), tcColor);
            card.addView(tBar);

            String details = "Deuda: " + FinanceStore.formatMxn(sTotal)
                    + "  ·  Disp.: " + FinanceStore.formatMxn(sDisp)
                    + "  ·  Línea: " + FinanceStore.formatMxn(tLinea);
            TextView detTv = makeText(details, 11, COL_MUTED, false);
            detTv.setPadding(0, dp(6), 0, 0);
            card.addView(detTv);

            if (sFuturo != 0) {
                card.addView(makeText("Saldo futuro: " + FinanceStore.formatMxn(sFuturo), 11, Color.parseColor("#64748B"), false));
            }
            creditCardsContainer.addView(card);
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
                        setTopMargin(row, 10);

                        LinearLayout head = new LinearLayout(this);
                        head.setOrientation(LinearLayout.HORIZONTAL);
                        TextView nameTv = makeText(c.optString("concepto", "") + (op ? "" : " · info"), 12.5f, COL_TEXT, true);
                        nameTv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        String right = FinanceStore.formatMxn(act) + (ini > 0 ? " / " + FinanceStore.formatMxn(ini) : "");
                        TextView valTv = makeText(right, 11.5f, COL_MUTED, false);
                        head.addView(nameTv);
                        head.addView(valTv);
                        row.addView(head);

                        if (ini > 0) {
                            String st = c.optString("status", "ok");
                            int color = "exceeded".equals(st) ? COL_ROSE : ("warning".equals(st) ? COL_WARN : COL_EMERALD);
                            ProgressBar bar = makeThinBar(color);
                            setTopMargin(bar, 5);
                            setBarProgress(bar, (int) Math.round(Math.min(100, Math.max(0, c.optDouble("pct", 0)))), color);
                            row.addView(bar);
                        }
                        budgetListContainer.addView(row);
                    }
                }
            }
        }

        // Sort spending categories descending for Donut top 5 + Otros
        Collections.sort(activeCats, (a, b) -> Double.compare(b.optDouble("actual", 0), a.optDouble("actual", 0)));
        double otrosSum = 0;
        for (int i = 0; i < activeCats.size(); i++) {
            JSONObject c = activeCats.get(i);
            double v = c.optDouble("actual", 0);
            if (i < 4) {
                slices.add(new ChartsView.Slice(c.optString("concepto", ""), v, ChartsView.PALETTE[i]));
            } else {
                otrosSum += v;
            }
        }
        if (otrosSum > 0) {
            slices.add(new ChartsView.Slice("Otros", otrosSum, ChartsView.PALETTE[4]));
        }

        String centerFmt = totalSpentOp >= 1000
                ? String.format("$%.1fk", totalSpentOp / 1000.0)
                : String.format("$%.0f", totalSpentOp);
        donutChart.setData(slices, centerFmt, "GASTADO");

        double sliceTotal = 0;
        for (ChartsView.Slice s : slices) sliceTotal += s.value;

        for (int i = 0; i < slices.size(); i++) {
            ChartsView.Slice s = slices.get(i);
            LinearLayout lr = new LinearLayout(this);
            lr.setOrientation(LinearLayout.HORIZONTAL);
            lr.setGravity(Gravity.CENTER_VERTICAL);
            if (i > 0) setTopMargin(lr, 6);

            View dot = new View(this);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(8), dp(8));
            dLp.rightMargin = dp(8);
            dot.setLayoutParams(dLp);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(s.color);
            dot.setBackground(dg);
            lr.addView(dot);

            TextView name = makeText(s.label, 12, COL_TEXT, false);
            name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            lr.addView(name);

            int pct = sliceTotal > 0 ? (int) Math.round((s.value / sliceTotal) * 100.0) : 0;
            lr.addView(makeText(pct + "%", 11.5f, COL_MUTED, true));
            donutLegend.addView(lr);
        }

        if (slices.isEmpty()) {
            donutLegend.addView(makeText("Sin gastos registrados aún", 12, COL_MUTED, false));
        }
    }

    private void renderChartsTab(JSONObject pres) {
        JSONArray movs = currentState.optJSONArray("movimientos");
        double totalIng = 0;
        double totalGas = 0;
        TreeMap<String, Double> byDay = new TreeMap<>();

        if (movs != null) {
            for (int i = 0; i < movs.length(); i++) {
                JSONObject m = movs.optJSONObject(i);
                if (m == null) continue;
                double amt = m.optDouble("monto", 0);
                if ("ingreso".equalsIgnoreCase(m.optString("tipo"))) {
                    totalIng += amt;
                } else {
                    totalGas += amt;
                    String dayKey = extractDayLabel(m.optString("fechaIso", m.optString("fecha", "")));
                    if (!dayKey.isEmpty()) {
                        Double prev = byDay.get(dayKey);
                        byDay.put(dayKey, (prev == null ? 0 : prev) + amt);
                    }
                }
            }
        }

        double net = totalIng - totalGas;
        tvFlowNet.setText((net >= 0 ? "+" : "") + FinanceStore.formatMxn(net));
        tvFlowNet.setTextColor(net >= 0 ? COL_EMERALD : COL_ROSE);
        tvFlowIncome.setText(FinanceStore.formatMxn(totalIng));
        tvFlowExpense.setText(FinanceStore.formatMxn(totalGas));

        double maxFlow = Math.max(1, Math.max(totalIng, totalGas));
        setBarProgress(pbFlowIncome, (int) Math.round((totalIng / maxFlow) * 100), COL_EMERALD);
        setBarProgress(pbFlowExpense, (int) Math.round((totalGas / maxFlow) * 100), COL_ROSE);

        // Last 7 active spending days
        List<Map.Entry<String, Double>> entries = new ArrayList<>(byDay.entrySet());
        int start = Math.max(0, entries.size() - 7);
        List<ChartsView.BarPoint> bars = new ArrayList<>();
        for (int i = start; i < entries.size(); i++) {
            bars.add(new ChartsView.BarPoint(entries.get(i).getKey(), entries.get(i).getValue()));
        }
        dailyBarChart.setData(bars);

        // Top categories ranking
        topCatsContainer.removeAllViews();
        List<JSONObject> sorted = new ArrayList<>();
        if (pres != null && pres.optJSONArray("categorias") != null) {
            JSONArray arr = pres.optJSONArray("categorias");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject c = arr.optJSONObject(i);
                if (c != null && c.optDouble("actual", 0) > 0 && c.optBoolean("operativo", true)) {
                    sorted.add(c);
                }
            }
        }
        Collections.sort(sorted, (a, b) -> Double.compare(b.optDouble("actual", 0), a.optDouble("actual", 0)));
        double maxCat = sorted.isEmpty() ? 1 : sorted.get(0).optDouble("actual", 1);

        for (int i = 0; i < Math.min(5, sorted.size()); i++) {
            JSONObject c = sorted.get(i);
            double amt = c.optDouble("actual", 0);
            int color = ChartsView.PALETTE[i % ChartsView.PALETTE.length];

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            if (i > 0) setTopMargin(row, 10);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            TextView lbl = makeText((i + 1) + ".  " + c.optString("concepto", ""), 12.5f, COL_TEXT, true);
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(lbl);
            top.addView(makeText(FinanceStore.formatMxn(amt), 12.5f, COL_TEXT, true));
            row.addView(top);

            ProgressBar b = makeThinBar(color);
            setTopMargin(b, 5);
            setBarProgress(b, (int) Math.round((amt / maxCat) * 100), color);
            row.addView(b);
            topCatsContainer.addView(row);
        }
        if (sorted.isEmpty()) {
            topCatsContainer.addView(makeText("Registra gastos para ver tu ranking de categorías.", 12, COL_MUTED, false));
        }
    }

    private void renderMovementsOnly() {
        if (currentState == null) return;
        movementsContainer.removeAllViews();

        String tLbl = "todos".equals(filterType) ? "Todos"
                : ("gasto".equals(filterType) ? "Gastos" : "Ingresos");
        btnTypeFilter.setText("Tipo: " + tLbl);
        btnCatFilter.setText("Cat: " + (filterCategory.isEmpty() ? "Todas" : filterCategory));
        btnPayFilter.setText("Pago: " + (filterPayment.isEmpty() ? "Todos" : filterPayment));

        JSONArray movs = currentState.optJSONArray("movimientos");
        int count = 0;
        double sumG = 0;
        double sumI = 0;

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
                if (!filterPayment.isEmpty() && !filterPayment.equalsIgnoreCase(pay)) continue;
                if (!filterQuery.isEmpty() && !(desc + " " + cat + " " + pay).toLowerCase().contains(filterQuery)) continue;

                double amt = m.optDouble("monto", 0);
                boolean isInc = "ingreso".equalsIgnoreCase(tipo);
                if (isInc) sumI += amt; else sumG += amt;

                if (count < 60) {
                    LinearLayout card = makeCard(COL_CARD, COL_BORDER);
                    card.setOrientation(LinearLayout.HORIZONTAL);
                    card.setGravity(Gravity.CENTER_VERTICAL);
                    card.setPadding(dp(12), dp(11), dp(14), dp(11));
                    if (count > 0) setTopMargin(card, 7);

                    // Minimalist circular initial badge
                    String badgeChar = cat.isEmpty() ? "M" : cat.substring(0, 1).toUpperCase();
                    TextView badge = makeText(badgeChar, 13, isInc ? COL_EMERALD : COL_ROSE, true);
                    badge.setGravity(Gravity.CENTER);
                    GradientDrawable bg = new GradientDrawable();
                    bg.setShape(GradientDrawable.OVAL);
                    bg.setColor(isInc ? Color.parseColor("#112A22") : Color.parseColor("#2B161E"));
                    badge.setBackground(bg);
                    LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(dp(36), dp(36));
                    bLp.rightMargin = dp(11);
                    badge.setLayoutParams(bLp);
                    card.addView(badge);

                    LinearLayout mid = new LinearLayout(this);
                    mid.setOrientation(LinearLayout.VERTICAL);
                    mid.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    TextView dt = makeText(desc, 13.5f, COL_TEXT, true);
                    dt.setSingleLine(true);
                    dt.setEllipsize(TextUtils.TruncateAt.END);
                    mid.addView(dt);
                    mid.addView(makeText(m.optString("fecha", "") + " · " + cat + " · " + pay, 11, COL_MUTED, false));
                    card.addView(mid);

                    TextView amtTv = makeText((isInc ? "+" : "-") + FinanceStore.formatMxn(amt),
                            13.5f, isInc ? COL_EMERALD : COL_TEXT, true);
                    card.addView(amtTv);
                    movementsContainer.addView(card);
                }
                count++;
            }
        }

        if (count == 0) {
            tvMovSummary.setText("0 movimientos encontrados");
            TextView empty = makeText("Sin movimientos para estos filtros.", 12.5f, COL_MUTED, false);
            empty.setPadding(dp(8), dp(14), dp(8), dp(14));
            movementsContainer.addView(empty);
        } else {
            String s = count + " mov. · Gastos: " + FinanceStore.formatMxn(sumG);
            if (sumI > 0) s += " · Ingresos: +" + FinanceStore.formatMxn(sumI);
            tvMovSummary.setText(s);
        }
    }

    private void openQuickCapture(String mode) {
        Intent intent = new Intent(this, QuickCaptureActivity.class);
        intent.putExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION, mode);
        startActivityForResult(intent, REQ_QUICK_CAPTURE);
        overridePendingTransition(0, 0);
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
                            h >= triggerPx ? COL_EMERALD : COL_MUTED);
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
                            setPullIndicatorHeight(dp(40), "Actualizando...", COL_EMERALD);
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
        setPullIndicatorHeight(0, "", COL_MUTED);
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
                        if (showToast) {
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

    @SuppressWarnings("deprecation")
    private String getAppVersionLabel() {
        try {
            android.content.pm.PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
            return "v" + pInfo.versionName + " (build " + pInfo.versionCode + ")";
        } catch (Exception e) {
            return "desconocida";
        }
    }

    private void showConfigDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));

        TextView help = new TextView(this);
        help.setText("Pega la URL (/exec) de tu Google Apps Script (Code.gs):");
        help.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        box.addView(help);

        final EditText etUrl = new EditText(this);
        etUrl.setHint("https://script.google.com/macros/s/.../exec");
        etUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        etUrl.setText(FinanceStore.getScriptUrl(this));
        box.addView(etUrl);

        final EditText etToken = new EditText(this);
        etToken.setHint("PIN opcional (vacío si no usas)");
        etToken.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etToken.setText(FinanceStore.getApiToken(this));
        box.addView(etToken);

        TextView tvVersion = new TextView(this);
        tvVersion.setText("Versión instalada: " + getAppVersionLabel());
        tvVersion.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tvVersion.setTextColor(Color.parseColor("#64748B"));
        tvVersion.setPadding(0, dp(12), 0, 0);
        box.addView(tvVersion);

        new AlertDialog.Builder(this)
                .setTitle("Conectar Google Sheet")
                .setView(box)
                .setPositiveButton("Guardar", (d, w) -> {
                    String url = etUrl.getText().toString().trim();
                    String token = etToken.getText().toString().trim();
                    FinanceStore.saveConfig(this, url, token, "auto");
                    if (url.isEmpty()) {
                        FinanzasWidgetProvider.updateAllWidgetsFromCache(this);
                        renderState();
                    } else {
                        syncFromSheet("auto", true);
                    }
                })
                .setNegativeButton("Cancelar", null)
                .show();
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
        new AlertDialog.Builder(this)
                .setTitle("Elegir mes")
                .setItems(items, (d, which) -> {
                    String picked = items[which];
                    if (createOpt != null && createOpt.equals(picked)) {
                        createMonthSheet(suggested);
                    } else {
                        FinanceStore.setSelectedSheet(this, picked);
                        if (FinanceStore.isConfigured(this)) syncFromSheet(picked, true);
                    }
                })
                .show();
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

    private void showCategoryFilterDialog() {
        JSONObject catObj = currentState != null ? currentState.optJSONObject("catalogos") : null;
        List<String> list = new ArrayList<>();
        list.add("Todas");
        list.addAll(jsonArrayToList(catObj != null ? catObj.optJSONArray("categorias") : null,
                new String[]{"Comida", "Servicios", "Hijas", "Gasolina"}));
        list.add("Ingreso");
        final String[] items = list.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Categoría")
                .setItems(items, (d, which) -> {
                    filterCategory = (which == 0) ? "" : items[which];
                    renderMovementsOnly();
                }).show();
    }

    private void showPaymentFilterDialog() {
        JSONObject catObj = currentState != null ? currentState.optJSONObject("catalogos") : null;
        List<String> list = new ArrayList<>();
        list.add("Todos");
        list.addAll(jsonArrayToList(catObj != null ? catObj.optJSONArray("metodosPago") : null,
                new String[]{"Nomina", "Efectivo", "TC Banorte Clasic", "TC Amex"}));
        final String[] items = list.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Método de pago")
                .setItems(items, (d, which) -> {
                    filterPayment = (which == 0) ? "" : items[which];
                    renderMovementsOnly();
                }).show();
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

    // --- UI Helpers ---

    private LinearLayout makeCard(int bg, int stroke) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(15), dp(16), dp(15));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(18));
        gd.setStroke(dp(1), stroke);
        c.setBackground(gd);
        return c;
    }

    private TextView makeSectionLabel(String text) {
        TextView tv = makeText(text, 10.5f, COL_MUTED, true);
        tv.setLetterSpacing(0.06f);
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

    private TextView makePill(String text, int bg, int fg) {
        TextView tv = makeText(text, 12, fg, true);
        tv.setPadding(dp(11), dp(7), dp(11), dp(7));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(999));
        gd.setStroke(dp(1), COL_BORDER);
        tv.setBackground(gd);
        return tv;
    }

    private TextView makeIconBtn(String sym) {
        TextView tv = makeText(sym, 15, COL_TEXT, true);
        tv.setGravity(Gravity.CENTER);
        tv.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(COL_SURFACE);
        gd.setCornerRadius(dp(999));
        gd.setStroke(dp(1), COL_BORDER);
        tv.setBackground(gd);
        return tv;
    }

    private TextView makeNavItem(String label) {
        TextView tv = makeText(label, 12.5f, COL_MUTED, false);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, dp(9), 0, dp(9));
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return tv;
    }

    private ProgressBar makeThinBar(int color) {
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(5)));
        pb.setMax(100);
        setBarProgress(pb, 0, color);
        return pb;
    }

    private void setBarProgress(ProgressBar pb, int progress, int fillColor) {
        GradientDrawable track = new GradientDrawable();
        track.setColor(Color.parseColor("#1A2330"));
        track.setCornerRadius(dp(6));
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(fillColor);
        fill.setCornerRadius(dp(6));
        ClipDrawable clip = new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{track, clip});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        pb.setProgressDrawable(layers);
        pb.setProgress(progress);
    }

    private View makeDivider() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        v.setBackgroundColor(COL_BORDER);
        return v;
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
