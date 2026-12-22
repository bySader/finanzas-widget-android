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
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int COL_BG = Color.parseColor("#0B131E");
    private static final int COL_CARD = Color.parseColor("#121D2B");
    private static final int COL_SURFACE_2 = Color.parseColor("#19273A");
    private static final int COL_BORDER = Color.parseColor("#24364E");
    private static final int COL_TEXT = Color.parseColor("#F1F5F9");
    private static final int COL_MUTED = Color.parseColor("#94A3B8");
    private static final int COL_ACCENT = Color.parseColor("#10B981");
    private static final int COL_ACCENT_TEXT = Color.parseColor("#042419");
    private static final int COL_WARN = Color.parseColor("#F59E0B");
    private static final int COL_DANGER = Color.parseColor("#EF4444");

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private JSONObject currentState;
    private String filterType = "todos"; // todos | gasto | ingreso
    private String filterCategory = "";
    private String filterPayment = "";
    private String filterQuery = "";

    private TextView tvSubtitle;
    private TextView btnSheetPicker;
    private LinearLayout setupBanner;
    private TextView tvLiquidezTotal;
    private LinearLayout liquidezContainer;
    private TextView tvPresSummary;
    private ProgressBar pbPresTotal;
    private LinearLayout alertsContainer;
    private LinearLayout budgetListContainer;
    private TextView btnTypeFilter;
    private TextView btnCatFilter;
    private TextView btnPayFilter;
    private TextView tvMovSummary;
    private LinearLayout movementsContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        if (w != null) {
            w.setStatusBarColor(COL_BG);
            w.setNavigationBarColor(COL_BG);
        }

        currentState = FinanceStore.getCachedOrDemoJson(this);
        setContentView(buildRootLayout());
        renderState();

        if (FinanceStore.isConfigured(this)) {
            syncFromSheet(null, false);
        }

        handleQuickActionIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleQuickActionIntent(intent);
    }

    private void handleQuickActionIntent(Intent intent) {
        if (intent == null) return;
        String quick = intent.getStringExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION);
        if ("gasto".equals(quick) || "ingreso".equals(quick)) {
            intent.removeExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION);
            mainHandler.postDelayed(() -> showAddMovementDialog(quick), 120);
        }
    }

    private View buildRootLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COL_BG);

        // 1. Header fijo superior
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(14), dp(16), dp(12));
        header.setBackgroundColor(COL_BG);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleCol.setLayoutParams(titleLp);

        TextView tvTitle = makeText("Mis Finanzas", 19, COL_TEXT, true);
        tvSubtitle = makeText("Cargando...", 12, COL_MUTED, false);
        titleCol.addView(tvTitle);
        titleCol.addView(tvSubtitle);
        header.addView(titleCol);

        btnSheetPicker = makePillButton("Hoja ▼", COL_SURFACE_2, COL_TEXT);
        btnSheetPicker.setOnClickListener(v -> showSheetPickerDialog());
        header.addView(btnSheetPicker);

        TextView btnRefresh = makePillButton("↻", COL_SURFACE_2, COL_TEXT);
        LinearLayout.LayoutParams refLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        refLp.leftMargin = dp(8);
        btnRefresh.setLayoutParams(refLp);
        btnRefresh.setOnClickListener(v -> {
            if (!FinanceStore.isConfigured(this)) {
                showConfigDialog();
            } else {
                syncFromSheet(null, true);
            }
        });
        header.addView(btnRefresh);

        TextView btnSettings = makePillButton("⚙", COL_SURFACE_2, COL_TEXT);
        LinearLayout.LayoutParams setLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        setLp.leftMargin = dp(8);
        btnSettings.setLayoutParams(setLp);
        btnSettings.setOnClickListener(v -> showConfigDialog());
        header.addView(btnSettings);

        root.addView(header);
        root.addView(makeDivider());

        // 2. Contenido scrollable
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(14), dp(16), dp(24));

        // Banner de conexión inicial
        setupBanner = makeCard(Color.parseColor("#112E28"), Color.parseColor("#1D594A"));
        setupBanner.setOnClickListener(v -> showConfigDialog());
        TextView bannerTitle = makeText("Conecta tu hoja \"Registro de Movimientos\"", 14, Color.parseColor("#6EE7B7"), true);
        TextView bannerDesc = makeText("Estás viendo datos de demostración. Toca aquí para pegar la URL de tu Google Apps Script y sincronizar tu Sheet y tu Widget en vivo.", 12.5f, Color.parseColor("#D1FAE5"), false);
        bannerDesc.setPadding(0, dp(4), 0, 0);
        setupBanner.addView(bannerTitle);
        setupBanner.addView(bannerDesc);
        content.addView(setupBanner);

        // Tarjeta 1: Liquidez Disponible
        LinearLayout liqCard = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(liqCard, 12);
        liqCard.addView(makeSectionLabel("LIQUIDEZ DISPONIBLE"));
        tvLiquidezTotal = makeText("$0.00", 28, COL_TEXT, true);
        tvLiquidezTotal.setPadding(0, dp(4), 0, dp(10));
        liqCard.addView(tvLiquidezTotal);

        liquidezContainer = new LinearLayout(this);
        liquidezContainer.setOrientation(LinearLayout.VERTICAL);
        liqCard.addView(liquidezContainer);
        content.addView(liqCard);

        // Tarjeta 2: Presupuesto Mensual con Alertas
        LinearLayout presCard = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(presCard, 14);
        presCard.addView(makeSectionLabel("PRESUPUESTO MENSUAL Y ALERTAS"));

        tvPresSummary = makeText("Gastado $0 de $0", 13, COL_MUTED, false);
        tvPresSummary.setPadding(0, dp(4), 0, dp(8));
        presCard.addView(tvPresSummary);

        pbPresTotal = makeHorizontalBar(COL_ACCENT);
        presCard.addView(pbPresTotal);

        alertsContainer = new LinearLayout(this);
        alertsContainer.setOrientation(LinearLayout.VERTICAL);
        alertsContainer.setPadding(0, dp(10), 0, dp(6));
        presCard.addView(alertsContainer);

        budgetListContainer = new LinearLayout(this);
        budgetListContainer.setOrientation(LinearLayout.VERTICAL);
        presCard.addView(budgetListContainer);
        content.addView(presCard);

        // Tarjeta 3: Movimientos y Filtros Interactivos
        LinearLayout movCard = makeCard(COL_CARD, COL_BORDER);
        setTopMargin(movCard, 14);
        movCard.addView(makeSectionLabel("MOVIMIENTOS Y FILTROS"));

        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setPadding(0, dp(10), 0, dp(8));

        btnTypeFilter = makeFilterChip("Tipo: Todos");
        btnTypeFilter.setOnClickListener(v -> cycleTypeFilter());
        filterRow.addView(btnTypeFilter);

        btnCatFilter = makeFilterChip("Categoría: Todas");
        setLeftMargin(btnCatFilter, 6);
        btnCatFilter.setOnClickListener(v -> showCategoryFilterDialog());
        filterRow.addView(btnCatFilter);

        btnPayFilter = makeFilterChip("Pago: Todos");
        setLeftMargin(btnPayFilter, 6);
        btnPayFilter.setOnClickListener(v -> showPaymentFilterDialog());
        filterRow.addView(btnPayFilter);

        movCard.addView(filterRow);

        EditText etSearch = makeInput("Buscar concepto o descripción...", InputType.TYPE_CLASS_TEXT);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterQuery = s == null ? "" : s.toString().trim().toLowerCase();
                renderMovementsOnly();
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        movCard.addView(etSearch);

        tvMovSummary = makeText("", 12, COL_MUTED, false);
        tvMovSummary.setPadding(0, dp(10), 0, dp(6));
        movCard.addView(tvMovSummary);

        movementsContainer = new LinearLayout(this);
        movementsContainer.setOrientation(LinearLayout.VERTICAL);
        movCard.addView(movementsContainer);
        content.addView(movCard);

        scroll.addView(content);
        root.addView(scroll);

        // 3. Barra inferior fija: + Registrar Gasto / + Ingreso
        root.addView(makeDivider());
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setPadding(dp(16), dp(10), dp(16), dp(14));
        bottomBar.setBackgroundColor(COL_BG);

        TextView btnAddExpense = makeActionButton("+ Registrar Gasto", COL_ACCENT, COL_ACCENT_TEXT);
        LinearLayout.LayoutParams expLp = new LinearLayout.LayoutParams(0, dp(46), 1.3f);
        expLp.rightMargin = dp(8);
        btnAddExpense.setLayoutParams(expLp);
        btnAddExpense.setOnClickListener(v -> showAddMovementDialog("gasto"));
        bottomBar.addView(btnAddExpense);

        TextView btnAddIncome = makeActionButton("+ Ingreso", COL_SURFACE_2, COL_TEXT);
        LinearLayout.LayoutParams incLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        btnAddIncome.setLayoutParams(incLp);
        btnAddIncome.setOnClickListener(v -> showAddMovementDialog("ingreso"));
        bottomBar.addView(btnAddIncome);

        root.addView(bottomBar);
        return root;
    }

    private void renderState() {
        if (currentState == null) return;

        boolean configured = FinanceStore.isConfigured(this);
        setupBanner.setVisibility(configured ? View.GONE : View.VISIBLE);

        String activeSheet = currentState.optString("activeSheet", "Datos");
        String updatedAt = currentState.optString("updatedAt", "");
        btnSheetPicker.setText(activeSheet + " ▼");
        tvSubtitle.setText(configured ? ("En vivo · " + updatedAt) : "Modo Vista Previa (Demo)");

        // 1. Liquidez
        JSONObject liq = currentState.optJSONObject("liquidez");
        double liqTotal = liq != null ? liq.optDouble("total", 0) : 0;
        tvLiquidezTotal.setText(FinanceStore.formatMxn(liqTotal));

        liquidezContainer.removeAllViews();
        if (liq != null) {
            JSONArray cuentas = liq.optJSONArray("cuentas");
            if (cuentas != null) {
                LinearLayout currentRow = null;
                for (int i = 0; i < cuentas.length(); i++) {
                    JSONObject c = cuentas.optJSONObject(i);
                    if (c == null) continue;
                    if (i % 2 == 0) {
                        currentRow = new LinearLayout(this);
                        currentRow.setOrientation(LinearLayout.HORIZONTAL);
                        if (i > 0) setTopMargin(currentRow, 8);
                        liquidezContainer.addView(currentRow);
                    }
                    LinearLayout cell = makeSubCard();
                    LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (i % 2 == 0) cellLp.rightMargin = dp(4);
                    else cellLp.leftMargin = dp(4);
                    cell.setLayoutParams(cellLp);

                    cell.addView(makeText(c.optString("nombre", ""), 12, COL_MUTED, false));
                    TextView valTv = makeText(FinanceStore.formatMxn(c.optDouble("monto", 0)), 15, COL_TEXT, true);
                    valTv.setPadding(0, dp(2), 0, 0);
                    cell.addView(valTv);
                    if (currentRow != null) currentRow.addView(cell);
                }
            }
        }

        // 2. Presupuesto Mensual
        JSONObject pres = currentState.optJSONObject("presupuesto");
        alertsContainer.removeAllViews();
        budgetListContainer.removeAllViews();

        if (pres != null) {
            double ini = pres.optDouble("inicial", 0);
            double act = pres.optDouble("actual", 0);
            double rest = pres.optDouble("restante", 0);
            double pct = pres.optDouble("pct", 0);

            tvPresSummary.setText("Gastado " + FinanceStore.formatMxn(act)
                    + " de " + FinanceStore.formatMxn(ini)
                    + "  ·  Libre: " + FinanceStore.formatMxn(rest));

            int mainBarColor = rest < 0 ? COL_DANGER : (pct >= 80 ? COL_WARN : COL_ACCENT);
            updateProgressBar(pbPresTotal, (int) Math.round(Math.min(100, Math.max(0, pct))), mainBarColor);

            JSONArray alertas = pres.optJSONArray("alertas");
            if (alertas != null && alertas.length() > 0) {
                for (int i = 0; i < alertas.length(); i++) {
                    JSONObject a = alertas.optJSONObject(i);
                    if (a == null) continue;
                    boolean exceeded = "exceeded".equals(a.optString("status"));
                    String msg = (exceeded ? "⚠ Presupuesto excedido en " : "⚡ Cerca del límite (")
                            + (exceeded ? a.optString("concepto") + ": Libre " + FinanceStore.formatMxn(a.optDouble("restante", 0))
                            : (int) a.optDouble("pct", 80) + "%) en " + a.optString("concepto"));
                    TextView chip = makeAlertBanner(msg, exceeded);
                    if (i > 0) setTopMargin(chip, 6);
                    alertsContainer.addView(chip);
                }
            } else {
                alertsContainer.addView(makeHealthyBanner("✓ Todas las categorías operativas están bajo control"));
            }

            JSONArray cats = pres.optJSONArray("categorias");
            if (cats != null) {
                for (int i = 0; i < cats.length(); i++) {
                    JSONObject cat = cats.optJSONObject(i);
                    if (cat == null) continue;
                    double cIni = cat.optDouble("inicial", 0);
                    double cAct = cat.optDouble("actual", 0);
                    double cRest = cat.optDouble("restante", 0);
                    boolean op = cat.optBoolean("operativo", true);
                    if (cIni == 0 && cAct == 0) continue; // ocultar filas 0/0 vacías para mantener limpieza visual

                    LinearLayout rowWrap = new LinearLayout(this);
                    rowWrap.setOrientation(LinearLayout.VERTICAL);
                    setTopMargin(rowWrap, 10);

                    LinearLayout topLine = new LinearLayout(this);
                    topLine.setOrientation(LinearLayout.HORIZONTAL);

                    String label = cat.optString("concepto", "") + (op ? "" : " (informativo)");
                    TextView tvName = makeText(label, 13.5f, COL_TEXT, true);
                    tvName.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    String rightInfo = FinanceStore.formatMxn(cAct) + (cIni > 0 ? " / " + FinanceStore.formatMxn(cIni) : "");
                    TextView tvNums = makeText(rightInfo, 13, COL_MUTED, false);
                    topLine.addView(tvName);
                    topLine.addView(tvNums);
                    rowWrap.addView(topLine);

                    if (cIni > 0) {
                        String st = cat.optString("status", "ok");
                        int cColor = "exceeded".equals(st) ? COL_DANGER : ("warning".equals(st) ? COL_WARN : COL_ACCENT);
                        ProgressBar bar = makeHorizontalBar(cColor);
                        setTopMargin(bar, 4);
                        updateProgressBar(bar, (int) Math.round(Math.min(100, Math.max(0, cat.optDouble("pct", 0)))), cColor);
                        rowWrap.addView(bar);

                        TextView tvRem = makeText(
                                cRest >= 0 ? ("Disponible: " + FinanceStore.formatMxn(cRest))
                                        : ("Excedido por " + FinanceStore.formatMxn(Math.abs(cRest))),
                                11.5f, cRest >= 0 ? COL_MUTED : Color.parseColor("#FCA5A5"), false);
                        tvRem.setPadding(0, dp(2), 0, 0);
                        rowWrap.addView(tvRem);
                    }
                    budgetListContainer.addView(rowWrap);
                }
            }
        }

        // 3. Movimientos
        renderMovementsOnly();
    }

    private void renderMovementsOnly() {
        if (currentState == null) return;
        movementsContainer.removeAllViews();

        String typeLabel = "todos".equals(filterType) ? "Todos"
                : ("gasto".equals(filterType) ? "Gastos" : "Ingresos");
        btnTypeFilter.setText("Tipo: " + typeLabel);
        btnCatFilter.setText("Cat: " + (filterCategory.isEmpty() ? "Todas" : filterCategory));
        btnPayFilter.setText("Pago: " + (filterPayment.isEmpty() ? "Todos" : filterPayment));

        JSONArray movs = currentState.optJSONArray("movimientos");
        int count = 0;
        double sumGastos = 0;
        double sumIngresos = 0;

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
                if (!filterQuery.isEmpty()) {
                    String hay = (desc + " " + cat + " " + pay).toLowerCase();
                    if (!hay.contains(filterQuery)) continue;
                }

                double amt = m.optDouble("monto", 0);
                if ("ingreso".equalsIgnoreCase(tipo)) sumIngresos += amt;
                else sumGastos += amt;

                if (count < 50) {
                    LinearLayout row = makeSubCard();
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    if (count > 0) setTopMargin(row, 8);

                    LinearLayout left = new LinearLayout(this);
                    left.setOrientation(LinearLayout.VERTICAL);
                    left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView title = makeText(desc, 14, COL_TEXT, true);
                    String meta = m.optString("fecha", "") + "  ·  " + cat + "  ·  " + pay;
                    TextView sub = makeText(meta, 12, COL_MUTED, false);
                    sub.setPadding(0, dp(2), 0, 0);
                    left.addView(title);
                    left.addView(sub);

                    boolean isIncome = "ingreso".equalsIgnoreCase(tipo);
                    TextView amountTv = makeText(
                            (isIncome ? "+" : "-") + FinanceStore.formatMxn(amt),
                            14, isIncome ? COL_ACCENT : COL_TEXT, true);

                    row.addView(left);
                    row.addView(amountTv);
                    movementsContainer.addView(row);
                }
                count++;
            }
        }

        if (count == 0) {
            TextView empty = makeText("No hay movimientos con los filtros seleccionados.", 13, COL_MUTED, false);
            empty.setPadding(0, dp(8), 0, dp(8));
            movementsContainer.addView(empty);
            tvMovSummary.setText("0 movimientos encontrados");
        } else {
            String summary = count + " mov.  ·  Gastos: " + FinanceStore.formatMxn(sumGastos);
            if (sumIngresos > 0) {
                summary += "  ·  Ingresos: +" + FinanceStore.formatMxn(sumIngresos);
            }
            tvMovSummary.setText(summary);
        }
    }

    private void syncFromSheet(final String sheetOverride, final boolean showToast) {
        tvSubtitle.setText("Sincronizando con Google Sheets...");
        final ContextHolder holder = new ContextHolder(this);
        executor.execute(() -> {
            try {
                final JSONObject res = FinanceStore.fetchSummary(holder.ctx, sheetOverride);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(holder.ctx);
                mainHandler.post(() -> {
                    if (res.optBoolean("ok", false)) {
                        currentState = res;
                        renderState();
                        if (showToast) {
                            Toast.makeText(MainActivity.this, "Sincronizado con Google Sheets", Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        tvSubtitle.setText("Error de sincronización");
                        Toast.makeText(MainActivity.this, res.optString("error", "Error desconocido"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> {
                    tvSubtitle.setText("Sin conexión o URL inválida");
                    Toast.makeText(MainActivity.this, "No se pudo conectar: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void showConfigDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(14), dp(20), dp(8));

        TextView help = new TextView(this);
        help.setText("Pega la URL (/exec) generada al implementar Code.gs como Aplicación Web en tu Google Sheet \"Registro de Movimientos\":");
        help.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        box.addView(help);

        final EditText etUrl = new EditText(this);
        etUrl.setHint("https://script.google.com/macros/s/.../exec");
        etUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        etUrl.setText(FinanceStore.getScriptUrl(this));
        box.addView(etUrl);

        final EditText etToken = new EditText(this);
        etToken.setHint("PIN / API_TOKEN opcional (dejar vacío si no usas)");
        etToken.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        etToken.setText(FinanceStore.getApiToken(this));
        box.addView(etToken);

        new AlertDialog.Builder(this)
                .setTitle("Conectar Google Sheet")
                .setView(box)
                .setPositiveButton("Guardar y Sincronizar", (d, w) -> {
                    String url = etUrl.getText().toString().trim();
                    String token = etToken.getText().toString().trim();
                    FinanceStore.saveConfig(this, url, token, "auto");
                    if (url.isEmpty()) {
                        FinanzasWidgetProvider.updateAllWidgetsFromCache(this);
                        renderState();
                        Toast.makeText(this, "Modo Vista Previa activo", Toast.LENGTH_SHORT).show();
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
            for (int i = 0; i < sheetsArr.length(); i++) {
                options.add(sheetsArr.optString(i));
            }
        }
        final String suggested = currentState.optString("suggestedCurrentMonth", "");
        final boolean hasCurrent = currentState.optBoolean("hasCurrentMonthSheet", true);
        final String createOption = (!suggested.isEmpty() && !hasCurrent && FinanceStore.isConfigured(this))
                ? ("+ Crear pestaña \"" + suggested + "\" desde Datos")
                : null;
        if (createOption != null) {
            options.add(createOption);
        }

        if (options.isEmpty()) return;
        String[] items = options.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle("Seleccionar pestaña del mes")
                .setItems(items, (d, which) -> {
                    String picked = items[which];
                    if (createOption != null && createOption.equals(picked)) {
                        createMonthSheet(suggested);
                    } else {
                        FinanceStore.setSelectedSheet(this, picked);
                        if (FinanceStore.isConfigured(this)) {
                            syncFromSheet(picked, true);
                        } else {
                            try {
                                currentState.put("activeSheet", picked);
                                renderState();
                            } catch (Exception ignored) {}
                        }
                    }
                })
                .show();
    }

    private void createMonthSheet(final String monthName) {
        Toast.makeText(this, "Creando pestaña " + monthName + "...", Toast.LENGTH_SHORT).show();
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
                        Toast.makeText(MainActivity.this, "Pestaña " + monthName + " lista", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(MainActivity.this, res.optString("error", "No se pudo crear"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> Toast.makeText(MainActivity.this, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void showAddMovementDialog(final String mode) {
        final boolean isExpense = "gasto".equals(mode);
        String activeSheet = currentState != null ? currentState.optString("activeSheet", "Datos") : "Datos";

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(12), dp(20), dp(6));

        final EditText etMonto = new EditText(this);
        etMonto.setHint("Monto en MXN (ej. 350.00)");
        etMonto.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        form.addView(etMonto);

        JSONObject catalogos = currentState != null ? currentState.optJSONObject("catalogos") : null;

        final Spinner spCategoria = new Spinner(this);
        if (isExpense) {
            TextView lblCat = new TextView(this);
            lblCat.setText("Categoría:");
            lblCat.setPadding(0, dp(8), 0, dp(2));
            form.addView(lblCat);
            List<String> cats = jsonArrayToList(
                    catalogos != null ? catalogos.optJSONArray("categorias") : null,
                    new String[]{"Comida", "Servicios", "Hijas", "Gasolina", "Entretenimiento", "Salud", "Auto", "Ropa", "Tarjetas de Credito", "Inversión"});
            spCategoria.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, cats));
            form.addView(spCategoria);
        }

        final EditText etDesc = new EditText(this);
        etDesc.setHint(isExpense ? "Descripción (ej. Supermercado, Luz...)" : "Concepto (ej. Nómina, Reembolso...)");
        etDesc.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        form.addView(etDesc);

        TextView lblPay = new TextView(this);
        lblPay.setText(isExpense ? "Método de Pago:" : "Cuenta Destino:");
        lblPay.setPadding(0, dp(8), 0, dp(2));
        form.addView(lblPay);

        final Spinner spMetodo = new Spinner(this);
        List<String> methods = isExpense
                ? jsonArrayToList(catalogos != null ? catalogos.optJSONArray("metodosPago") : null,
                    new String[]{"Efectivo", "Nomina", "TC Banorte Clasic", "TC Amex", "Vales Despensa"})
                : jsonArrayToList(catalogos != null ? catalogos.optJSONArray("destinosIngreso") : null,
                    new String[]{"Nomina", "Efectivo", "Cetes", "GBM", "Vales Despensa"});
        spMetodo.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, methods));
        form.addView(spMetodo);

        final EditText etFecha = new EditText(this);
        etFecha.setHint("Fecha (YYYY-MM-DD)");
        etFecha.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_DATE);
        etFecha.setText(FinanceStore.todayIso());
        form.addView(etFecha);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle((isExpense ? "Registrar Gasto · " : "Registrar Ingreso · ") + activeSheet)
                .setView(form)
                .setPositiveButton("Guardar", null)
                .setNegativeButton("Cancelar", null)
                .create();

        dialog.setOnShowListener(dlg -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String rawMonto = etMonto.getText().toString().trim().replace(",", "");
                double monto;
                try {
                    monto = Double.parseDouble(rawMonto);
                } catch (NumberFormatException ex) {
                    etMonto.setError("Ingresa un monto válido");
                    return;
                }
                if (monto <= 0) {
                    etMonto.setError("El monto debe ser mayor a 0");
                    return;
                }
                String desc = etDesc.getText().toString().trim();
                if (TextUtils.isEmpty(desc)) {
                    etDesc.setError("Escribe una breve descripción");
                    return;
                }
                String metodo = spMetodo.getSelectedItem() != null ? spMetodo.getSelectedItem().toString() : "Efectivo";
                String cat = (isExpense && spCategoria.getSelectedItem() != null)
                        ? spCategoria.getSelectedItem().toString() : "Ingreso";
                String fecha = etFecha.getText().toString().trim();

                dialog.dismiss();
                submitMovement(isExpense, activeSheet, monto, cat, desc, metodo, fecha);
            });
        });

        dialog.show();
        etMonto.requestFocus();
    }

    private void submitMovement(final boolean isExpense, final String sheet, final double monto,
                                final String categoria, final String desc, final String metodo, final String fecha) {
        tvSubtitle.setText("Guardando movimiento...");
        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("action", isExpense ? "addExpense" : "addIncome");
                payload.put("sheet", sheet);
                payload.put("monto", monto);
                payload.put("fecha", fecha);
                if (isExpense) {
                    payload.put("categoria", categoria);
                    payload.put("descripcion", desc);
                    payload.put("metodoPago", metodo);
                } else {
                    payload.put("concepto", desc);
                    payload.put("destino", metodo);
                }

                final JSONObject res = FinanceStore.sendAction(getApplicationContext(), payload);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(getApplicationContext());

                mainHandler.post(() -> {
                    if (res.optBoolean("ok", false)) {
                        currentState = res;
                        renderState();
                        String msg = res.optString("message", "Movimiento guardado y widget actualizado");
                        Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
                    } else {
                        renderState();
                        Toast.makeText(MainActivity.this, res.optString("error", "Error al guardar"), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> {
                    renderState();
                    Toast.makeText(MainActivity.this, "No se pudo guardar: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void cycleTypeFilter() {
        if ("todos".equals(filterType)) filterType = "gasto";
        else if ("gasto".equals(filterType)) filterType = "ingreso";
        else filterType = "todos";
        renderMovementsOnly();
    }

    private void showCategoryFilterDialog() {
        JSONObject catalogos = currentState != null ? currentState.optJSONObject("catalogos") : null;
        List<String> list = new ArrayList<>();
        list.add("Todas las categorías");
        list.addAll(jsonArrayToList(catalogos != null ? catalogos.optJSONArray("categorias") : null, new String[]{"Comida", "Servicios", "Hijas"}));
        list.add("Ingreso");
        String[] items = list.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle("Filtrar por categoría")
                .setItems(items, (d, which) -> {
                    filterCategory = (which == 0) ? "" : items[which];
                    renderMovementsOnly();
                })
                .show();
    }

    private void showPaymentFilterDialog() {
        JSONObject catalogos = currentState != null ? currentState.optJSONObject("catalogos") : null;
        List<String> list = new ArrayList<>();
        list.add("Todos los métodos de pago");
        list.addAll(jsonArrayToList(catalogos != null ? catalogos.optJSONArray("metodosPago") : null, new String[]{"Nomina", "Efectivo", "TC Banorte Clasic", "TC Amex"}));
        String[] items = list.toArray(new String[0]);
        new AlertDialog.Builder(this)
                .setTitle("Filtrar por método de pago")
                .setItems(items, (d, which) -> {
                    filterPayment = (which == 0) ? "" : items[which];
                    renderMovementsOnly();
                })
                .show();
    }

    private List<String> jsonArrayToList(JSONArray arr, String[] fallback) {
        List<String> out = new ArrayList<>();
        if (arr != null && arr.length() > 0) {
            for (int i = 0; i < arr.length(); i++) {
                String val = arr.optString(i, "").trim();
                if (!val.isEmpty() && !out.contains(val)) out.add(val);
            }
        }
        if (out.isEmpty() && fallback != null) {
            for (String f : fallback) out.add(f);
        }
        return out;
    }

    // --- UI Helpers ---

    private LinearLayout makeCard(int bgColor, int strokeColor) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(15), dp(16), dp(15));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(16));
        gd.setStroke(dp(1), strokeColor);
        card.setBackground(gd);
        return card;
    }

    private LinearLayout makeSubCard() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(COL_SURFACE_2);
        gd.setCornerRadius(dp(12));
        box.setBackground(gd);
        return box;
    }

    private TextView makeSectionLabel(String text) {
        TextView tv = makeText(text, 11, COL_MUTED, true);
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

    private TextView makePillButton(String text, int bg, int fg) {
        TextView tv = makeText(text, 13, fg, true);
        tv.setPadding(dp(11), dp(7), dp(11), dp(7));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(10));
        gd.setStroke(dp(1), COL_BORDER);
        tv.setBackground(gd);
        return tv;
    }

    private TextView makeFilterChip(String text) {
        TextView tv = makeText(text, 12, COL_TEXT, true);
        tv.setPadding(dp(10), dp(7), dp(10), dp(7));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(COL_SURFACE_2);
        gd.setCornerRadius(dp(10));
        gd.setStroke(dp(1), COL_BORDER);
        tv.setBackground(gd);
        return tv;
    }

    private TextView makeActionButton(String text, int bg, int fg) {
        TextView tv = makeText(text, 14.5f, fg, true);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(12));
        if (bg == COL_SURFACE_2) {
            gd.setStroke(dp(1), COL_BORDER);
        }
        tv.setBackground(gd);
        return tv;
    }

    private EditText makeInput(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(COL_MUTED);
        et.setTextColor(COL_TEXT);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        et.setInputType(inputType);
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(COL_SURFACE_2);
        gd.setCornerRadius(dp(10));
        gd.setStroke(dp(1), COL_BORDER);
        et.setBackground(gd);
        return et;
    }

    private ProgressBar makeHorizontalBar(int fillColor) {
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)));
        pb.setMax(100);
        updateProgressBar(pb, 0, fillColor);
        return pb;
    }

    private void updateProgressBar(ProgressBar pb, int progress, int fillColor) {
        GradientDrawable track = new GradientDrawable();
        track.setColor(COL_SURFACE_2);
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

    private TextView makeAlertBanner(String text, boolean danger) {
        TextView tv = makeText(text, 12, danger ? Color.parseColor("#FECACA") : Color.parseColor("#FDE68A"), true);
        tv.setPadding(dp(11), dp(8), dp(11), dp(8));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(danger ? Color.parseColor("#2F181D") : Color.parseColor("#2E2412"));
        gd.setCornerRadius(dp(10));
        gd.setStroke(dp(1), danger ? Color.parseColor("#6E2832") : Color.parseColor("#78551B"));
        tv.setBackground(gd);
        return tv;
    }

    private TextView makeHealthyBanner(String text) {
        TextView tv = makeText(text, 12, Color.parseColor("#A7F3D0"), true);
        tv.setPadding(dp(11), dp(8), dp(11), dp(8));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor("#112E28"));
        gd.setCornerRadius(dp(10));
        gd.setStroke(dp(1), Color.parseColor("#1D594A"));
        tv.setBackground(gd);
        return tv;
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

    private static class ContextHolder {
        final android.content.Context ctx;
        ContextHolder(Activity a) { this.ctx = a.getApplicationContext(); }
    }
}
