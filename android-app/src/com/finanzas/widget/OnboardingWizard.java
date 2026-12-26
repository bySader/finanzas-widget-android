package com.finanzas.widget;

import android.app.Activity;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen 5-step Norte Onboarding Wizard for new multi-user accounts
 * (and re-configurable anytime from Ajustes → "Asistente inicial (5 pasos)").
 * Optimized for 360dp viewports (Samsung Galaxy S23 FE), Dark/Light themes, IBM Plex & tabular nums.
 */
public class OnboardingWizard {

    public interface Listener {
        void onCompleted(JSONObject updatedState);
    }

    private static class AccountDraft {
        String name;
        String type;
        double balance;

        AccountDraft(String name, String type, double balance) {
            this.name = name;
            this.type = type;
            this.balance = balance;
        }
    }

    private static class CategoryDraft {
        String name;
        double budget;

        CategoryDraft(String name, double budget) {
            this.name = name;
            this.budget = budget;
        }
    }

    private static class CardDraft {
        String name;
        double creditLimit;
        double currentDebt;
        double statementDue;
        int cutoffDay;
        int paymentDay;

        CardDraft(String name, double creditLimit, double currentDebt, double statementDue, int cutoffDay, int paymentDay) {
            this.name = name;
            this.creditLimit = creditLimit;
            this.currentDebt = currentDebt;
            this.statementDue = statementDue;
            this.cutoffDay = cutoffDay;
            this.paymentDay = paymentDay;
        }
    }

    private static class InvestmentDraft {
        String name;
        double balance;
        double annualRatePct;

        InvestmentDraft(String name, double balance, double annualRatePct) {
            this.name = name;
            this.balance = balance;
            this.annualRatePct = annualRatePct;
        }
    }

    private final Activity activity;
    private final NorteTheme theme;
    private final Listener listener;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private Dialog dialog;
    private int step = 1;
    private boolean saving = false;

    private final List<AccountDraft> accounts = new ArrayList<>();
    private final List<CategoryDraft> categories = new ArrayList<>();
    private boolean useCreditCards = false;
    private final List<CardDraft> cards = new ArrayList<>();
    private boolean useInvestments = false;
    private final List<InvestmentDraft> investments = new ArrayList<>();

    // Root views
    private TextView tvStepMono;
    private final View[] stepBars = new View[5];
    private TextView tvTitle;
    private TextView tvSub;
    private ScrollView stepScroll;
    private LinearLayout stepContainer;
    private TextView btnBack;
    private TextView btnNext;

    public static void show(Activity activity, JSONObject currentState, Listener listener) {
        if (activity == null || activity.isFinishing()) return;
        new OnboardingWizard(activity, currentState, listener).open();
    }

    private OnboardingWizard(Activity activity, JSONObject currentState, Listener listener) {
        this.activity = activity;
        this.theme = NorteTheme.of(activity);
        this.listener = listener;
        seedFromState(currentState);
    }

    private void seedFromState(JSONObject state) {
        boolean alreadyOnboarded = state != null
                && !state.optBoolean("isDemo", false)
                && state.optBoolean("onboardingCompleted", false);

        Set<String> invNamesLower = new HashSet<>();
        if (alreadyOnboarded) {
            JSONObject invObj = state.optJSONObject("inversiones");
            JSONArray invArr = invObj != null ? invObj.optJSONArray("cuentas") : null;
            if (invArr != null && invArr.length() > 0) {
                useInvestments = true;
                for (int i = 0; i < invArr.length(); i++) {
                    JSONObject item = invArr.optJSONObject(i);
                    if (item == null) continue;
                    String nm = item.optString("nombre", "").trim();
                    if (nm.isEmpty()) continue;
                    invNamesLower.add(nm.toLowerCase(Locale.US));
                    investments.add(new InvestmentDraft(
                            nm,
                            item.optDouble("saldoBase", 0),
                            item.optDouble("tasaAnualPct", 9.5)));
                }
            }

            JSONObject liq = state.optJSONObject("liquidez");
            JSONArray cArr = liq != null ? liq.optJSONArray("cuentas") : null;
            if (cArr != null) {
                for (int i = 0; i < cArr.length(); i++) {
                    JSONObject c = cArr.optJSONObject(i);
                    if (c == null) continue;
                    String nm = c.optString("nombre", "").trim();
                    if (nm.isEmpty() || invNamesLower.contains(nm.toLowerCase(Locale.US))) continue;
                    String type = nm.toLowerCase(Locale.US).contains("efectivo") ? "cash" : "debit";
                    accounts.add(new AccountDraft(nm, type, c.optDouble("monto", 0)));
                }
            }

            JSONObject pres = state.optJSONObject("presupuesto");
            JSONArray pCats = pres != null ? pres.optJSONArray("categorias") : null;
            if (pCats != null) {
                for (int i = 0; i < pCats.length(); i++) {
                    JSONObject c = pCats.optJSONObject(i);
                    if (c == null) continue;
                    String nm = c.optString("concepto", "").trim();
                    boolean op = c.optBoolean("operativo", true);
                    if (nm.isEmpty() || !op) continue;
                    categories.add(new CategoryDraft(nm, c.optDouble("inicial", 0)));
                }
            }

            JSONObject cred = state.optJSONObject("creditos");
            JSONArray tArr = cred != null ? cred.optJSONArray("tarjetas") : null;
            if (tArr != null && tArr.length() > 0) {
                useCreditCards = true;
                for (int i = 0; i < tArr.length(); i++) {
                    JSONObject t = tArr.optJSONObject(i);
                    if (t == null) continue;
                    String nm = t.optString("nombre", "").trim();
                    if (nm.isEmpty()) continue;
                    cards.add(new CardDraft(
                            nm,
                            t.optDouble("lineaCredito", 20000),
                            t.optDouble("saldoTotal", 0),
                            t.optDouble("saldoFecha", t.optDouble("saldoTotal", 0)),
                            t.optInt("diaCorte", 15),
                            t.optInt("diaPago", 5)));
                }
            }
        }

        if (accounts.isEmpty()) {
            accounts.add(new AccountDraft("Nomina", "debit", 0));
            accounts.add(new AccountDraft("Efectivo", "cash", 0));
        }

        if (categories.isEmpty()) {
            categories.add(new CategoryDraft("Comida", 5000));
            categories.add(new CategoryDraft("Servicios", 3000));
            categories.add(new CategoryDraft("Gasolina", 1800));
            categories.add(new CategoryDraft("Hogar y Familia", 4000));
            categories.add(new CategoryDraft("Salud", 1000));
            categories.add(new CategoryDraft("Entretenimiento", 1200));
        }
    }

    private void open() {
        dialog = new Dialog(activity, android.R.style.Theme_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);

        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            theme.applySystemBars(w);
            if (FinanceStore.isHideRecentsEnabled(activity)) {
                w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
        }

        dialog.setContentView(buildRootView());
        renderCurrentStep();
        dialog.show();
    }

    private View buildRootView() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.bg);

        // Top Bar
        LinearLayout top = new LinearLayout(activity);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setPadding(dp(18), dp(14), dp(18), dp(10));

        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        tvStepMono = makeMono("PASO 1 DE 5 · CONFIGURACIÓN INICIAL");
        tvStepMono.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topRow.addView(tvStepMono);

        TextView btnClose = makePill("Más tarde", theme.surface2, theme.muted, theme.line);
        btnClose.setOnClickListener(v -> {
            if (!saving && dialog != null) dialog.dismiss();
        });
        topRow.addView(btnClose);
        top.addView(topRow);

        // 5-segment progress bar
        LinearLayout progRow = new LinearLayout(activity);
        progRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = dp(10);
        progRow.setLayoutParams(prLp);

        for (int i = 0; i < 5; i++) {
            View seg = new View(activity);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(0, dp(5), 1f);
            if (i > 0) sLp.leftMargin = dp(5);
            seg.setLayoutParams(sLp);
            stepBars[i] = seg;
            progRow.addView(seg);
        }
        top.addView(progRow);

        tvTitle = makeText("Tu liquidez inicial", 21, theme.ink, true);
        tvTitle.setPadding(0, dp(12), 0, dp(3));
        top.addView(tvTitle);

        tvSub = makeText("", 12.5f, theme.muted, false);
        top.addView(tvSub);
        root.addView(top);

        // Scrollable Step Content
        stepScroll = new ScrollView(activity);
        stepScroll.setVerticalScrollBarEnabled(false);
        stepScroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        stepContainer = new LinearLayout(activity);
        stepContainer.setOrientation(LinearLayout.VERTICAL);
        stepContainer.setPadding(dp(18), dp(6), dp(18), dp(22));
        stepScroll.addView(stepContainer);
        root.addView(stepScroll);

        // Bottom Navigation Bar
        View divider = new View(activity);
        divider.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        divider.setBackgroundColor(theme.line);
        root.addView(divider);

        LinearLayout foot = new LinearLayout(activity);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setBackgroundColor(theme.surface);
        foot.setPadding(dp(16), dp(12), dp(16), dp(16));

        btnBack = makeActionBtn("Anterior", theme.surface2, theme.ink, theme.line);
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(0, dp(46), 0.85f);
        backLp.rightMargin = dp(10);
        btnBack.setLayoutParams(backLp);
        btnBack.setOnClickListener(v -> {
            if (saving) return;
            if (step > 1) {
                step--;
                renderCurrentStep();
            }
        });
        foot.addView(btnBack);

        btnNext = makeActionBtn("Siguiente →", theme.primary, theme.onPrimary, Color.TRANSPARENT);
        btnNext.setLayoutParams(new LinearLayout.LayoutParams(0, dp(46), 1.35f));
        btnNext.setOnClickListener(v -> {
            if (saving) return;
            if (!validateStepBeforeNext()) return;
            if (step < 5) {
                step++;
                renderCurrentStep();
            } else {
                submitOnboarding();
            }
        });
        foot.addView(btnNext);
        root.addView(foot);

        if (android.os.Build.VERSION.SDK_INT >= 21) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                int topInset = insets.getSystemWindowInsetTop();
                int bottomInset = insets.getSystemWindowInsetBottom();
                top.setPadding(dp(18), dp(14) + topInset, dp(18), dp(10));
                foot.setPadding(dp(16), dp(12), dp(16), dp(16) + bottomInset);
                return insets.consumeSystemWindowInsets();
            });
        }

        return root;
    }

    private boolean validateStepBeforeNext() {
        if (step == 1) {
            int valid = 0;
            for (AccountDraft a : accounts) {
                if (a.name != null && !a.name.trim().isEmpty()) valid++;
            }
            if (valid == 0) {
                Toast.makeText(activity, "Agrega al menos 1 cuenta de liquidez", Toast.LENGTH_SHORT).show();
                return false;
            }
        } else if (step == 2) {
            int valid = 0;
            for (CategoryDraft c : categories) {
                if (c.name != null && !c.name.trim().isEmpty()) valid++;
            }
            if (valid == 0) {
                Toast.makeText(activity, "Agrega al menos 1 categoría de presupuesto", Toast.LENGTH_SHORT).show();
                return false;
            }
        }
        return true;
    }

    private void renderCurrentStep() {
        tvStepMono.setText("PASO " + step + " DE 5 · ESPACIO PERSONAL");
        for (int i = 0; i < 5; i++) {
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(dp(99));
            gd.setColor(i < step ? theme.primary : theme.surface2);
            stepBars[i].setBackground(gd);
        }

        btnBack.setVisibility(step == 1 ? View.GONE : View.VISIBLE);
        btnNext.setText(step == 5 ? "Comenzar con mis finanzas" : "Siguiente →");

        stepContainer.removeAllViews();
        if (step == 1) {
            tvTitle.setText("1. Tu liquidez inicial");
            tvSub.setText("Configura tus cuentas disponibles hoy (débito, nómina, efectivo o vales) y su saldo real.");
            renderStep1Accounts();
        } else if (step == 2) {
            tvTitle.setText("2. Categorías y presupuesto");
            tvSub.setText("Personaliza en qué gastas cada mes y define tu límite mensual por categoría.");
            renderStep2Categories();
        } else if (step == 3) {
            tvTitle.setText("3. Tarjetas de crédito");
            tvSub.setText("Opcional: registra tus tarjetas para controlar fechas de corte, pago y saldo sin intereses.");
            renderStep3Cards();
        } else if (step == 4) {
            tvTitle.setText("4. Inversiones y ahorro");
            tvSub.setText("Opcional: proyecta rendimientos diarios y mensuales de Cetes, GBM, Nu u otros.");
            renderStep4Investments();
        } else {
            tvTitle.setText("5. Seguridad y notificaciones");
            tvSub.setText("Protege tu app, configura alertas bancarias 100% locales y agrega tus widgets Norte.");
            renderStep5Finish();
        }

        if (stepScroll != null) {
            stepScroll.post(() -> stepScroll.scrollTo(0, 0));
        }
    }

    // --- Step 1: Liquidez Inicial ---

    private void renderStep1Accounts() {
        LinearLayout totalBanner = makeCard(theme.hero, Color.TRANSPARENT, 18);
        totalBanner.addView(makeMonoColor("LIQUIDEZ INICIAL TOTAL", theme.heroMuted));
        final TextView tvTotal = makeText(FinanceStore.formatMxn(sumAccounts()), 25, theme.heroFg, true);
        NorteTheme.applyTabular(tvTotal);
        tvTotal.setPadding(0, dp(3), 0, 0);
        totalBanner.addView(tvTotal);
        stepContainer.addView(totalBanner);

        // Quick preset pills
        HorizontalScrollView chipScroll = new HorizontalScrollView(activity);
        chipScroll.setHorizontalScrollBarEnabled(false);
        setTopMargin(chipScroll, 12);
        LinearLayout chipRow = new LinearLayout(activity);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);

        String[] presets = new String[]{"Vales Despensa", "Ahorro Banco", "Cuenta Secundaria"};
        for (int i = 0; i < presets.length; i++) {
            final String p = presets[i];
            TextView chip = makePill("+ " + p, theme.surface, theme.primary, theme.line);
            if (i > 0) setLeftMargin(chip, 6);
            chip.setOnClickListener(v -> {
                accounts.add(new AccountDraft(p, "debit", 0));
                renderCurrentStep();
            });
            chipRow.addView(chip);
        }
        chipScroll.addView(chipRow);
        stepContainer.addView(chipScroll);

        for (int i = 0; i < accounts.size(); i++) {
            final int idx = i;
            final AccountDraft item = accounts.get(i);

            LinearLayout card = makeCard(theme.surface, theme.line, 18);
            setTopMargin(card, 10);

            LinearLayout head = new LinearLayout(activity);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView lbl = makeMono("CUENTA #" + (i + 1));
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(lbl);

            if (accounts.size() > 1) {
                TextView btnDel = makePill("Quitar", theme.negativeSoft, theme.negative, Color.TRANSPARENT);
                btnDel.setOnClickListener(v -> {
                    accounts.remove(idx);
                    renderCurrentStep();
                });
                head.addView(btnDel);
            }
            card.addView(head);

            EditText etName = makeInput("Nombre (ej. Nomina, Efectivo, Vales)", item.name, false);
            setTopMargin(etName, 8);
            etName.addTextChangedListener(simpleWatcher(s -> item.name = s));
            card.addView(etName);

            card.addView(makeFieldCaption("Saldo actual disponible ($ MXN)"));
            EditText etBal = makeInput("0.00", item.balance > 0 ? trimZero(item.balance) : "", true);
            NorteTheme.applyTabular(etBal);
            etBal.addTextChangedListener(simpleWatcher(s -> {
                item.balance = parseDouble(s);
                tvTotal.setText(FinanceStore.formatMxn(sumAccounts()));
            }));
            card.addView(etBal);

            stepContainer.addView(card);
        }

        TextView btnAdd = makeActionBtn("+ Agregar otra cuenta", theme.primarySoft, theme.primary, theme.alphaColor(theme.primary, 90));
        setTopMargin(btnAdd, 12);
        btnAdd.setOnClickListener(v -> {
            accounts.add(new AccountDraft("", "debit", 0));
            renderCurrentStep();
        });
        stepContainer.addView(btnAdd);
    }

    // --- Step 2: Categorías y Presupuesto Mensual ---

    private void renderStep2Categories() {
        LinearLayout totalBanner = makeCard(theme.surface, theme.line, 18);
        totalBanner.addView(makeMono("PRESUPUESTO MENSUAL TOTAL"));
        final TextView tvTotal = makeText(FinanceStore.formatMxn(sumBudgets()), 24, theme.primary, true);
        NorteTheme.applyTabular(tvTotal);
        tvTotal.setPadding(0, dp(3), 0, 0);
        totalBanner.addView(tvTotal);
        stepContainer.addView(totalBanner);

        for (int i = 0; i < categories.size(); i++) {
            final int idx = i;
            final CategoryDraft cat = categories.get(i);

            LinearLayout card = makeCard(theme.surface, theme.line, 16);
            card.setPadding(dp(13), dp(11), dp(13), dp(11));
            setTopMargin(card, 9);

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            EditText etName = makeInput("Categoría", cat.name, false);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, dp(42), 1.25f);
            etName.setLayoutParams(nLp);
            etName.addTextChangedListener(simpleWatcher(s -> cat.name = s));
            row.addView(etName);

            EditText etBud = makeInput("$ Mensual", cat.budget > 0 ? trimZero(cat.budget) : "", true);
            NorteTheme.applyTabular(etBud);
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, dp(42), 0.95f);
            bLp.leftMargin = dp(8);
            etBud.setLayoutParams(bLp);
            etBud.addTextChangedListener(simpleWatcher(s -> {
                cat.budget = parseDouble(s);
                tvTotal.setText(FinanceStore.formatMxn(sumBudgets()));
            }));
            row.addView(etBud);

            if (categories.size() > 1) {
                TextView btnDel = makePill("✕", theme.surface2, theme.muted, theme.line);
                setLeftMargin(btnDel, 6);
                btnDel.setOnClickListener(v -> {
                    categories.remove(idx);
                    renderCurrentStep();
                });
                row.addView(btnDel);
            }

            card.addView(row);
            stepContainer.addView(card);
        }

        TextView btnAdd = makeActionBtn("+ Nueva categoría", theme.primarySoft, theme.primary, theme.alphaColor(theme.primary, 90));
        setTopMargin(btnAdd, 12);
        btnAdd.setOnClickListener(v -> {
            categories.add(new CategoryDraft("", 1000));
            renderCurrentStep();
        });
        stepContainer.addView(btnAdd);
    }

    // --- Step 3: Tarjetas de Crédito (Opcional Sí / No) ---

    private void renderStep3Cards() {
        LinearLayout toggleRow = new LinearLayout(activity);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView chipNo = makeChoiceChip("No uso por ahora", !useCreditCards);
        LinearLayout.LayoutParams noLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        noLp.rightMargin = dp(8);
        chipNo.setLayoutParams(noLp);
        chipNo.setOnClickListener(v -> {
            useCreditCards = false;
            renderCurrentStep();
        });

        TextView chipYes = makeChoiceChip("Sí, agregar tarjetas", useCreditCards);
        chipYes.setLayoutParams(new LinearLayout.LayoutParams(0, dp(42), 1f));
        chipYes.setOnClickListener(v -> {
            useCreditCards = true;
            if (cards.isEmpty()) {
                cards.add(new CardDraft("BBVA", 25000, 0, 0, 15, 5));
            }
            renderCurrentStep();
        });

        toggleRow.addView(chipNo);
        toggleRow.addView(chipYes);
        stepContainer.addView(toggleRow);

        if (!useCreditCards) {
            LinearLayout info = makeCard(theme.surface, theme.line, 18);
            setTopMargin(info, 12);
            info.addView(makeText("Sin tarjetas de crédito por ahora", 14, theme.ink, true));
            TextView sub = makeText("Tu espacio se configurará solo con cuentas líquidas. Podrás agregar tarjetas cuando quieras en la pestaña Créditos.", 12.5f, theme.muted, false);
            sub.setPadding(0, dp(4), 0, 0);
            info.addView(sub);
            stepContainer.addView(info);
            return;
        }

        // Quick bank presets
        HorizontalScrollView bankScroll = new HorizontalScrollView(activity);
        bankScroll.setHorizontalScrollBarEnabled(false);
        setTopMargin(bankScroll, 12);
        LinearLayout bankRow = new LinearLayout(activity);
        bankRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] banks = new String[]{"Banorte Clásica", "BBVA", "Nu", "AMEX"};
        for (int i = 0; i < banks.length; i++) {
            final String bName = banks[i];
            TextView chip = makePill("+ " + bName, theme.surface, theme.primary, theme.line);
            if (i > 0) setLeftMargin(chip, 6);
            chip.setOnClickListener(v -> {
                cards.add(new CardDraft(bName, 20000, 0, 0, 15, 5));
                renderCurrentStep();
            });
            bankRow.addView(chip);
        }
        bankScroll.addView(bankRow);
        stepContainer.addView(bankScroll);

        for (int i = 0; i < cards.size(); i++) {
            final int idx = i;
            final CardDraft c = cards.get(i);

            LinearLayout card = makeCard(theme.surface, theme.line, 18);
            setTopMargin(card, 10);

            LinearLayout head = new LinearLayout(activity);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView lbl = makeMono("TARJETA #" + (i + 1));
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(lbl);

            TextView btnDel = makePill("Quitar", theme.negativeSoft, theme.negative, Color.TRANSPARENT);
            btnDel.setOnClickListener(v -> {
                cards.remove(idx);
                if (cards.isEmpty()) useCreditCards = false;
                renderCurrentStep();
            });
            head.addView(btnDel);
            card.addView(head);

            EditText etName = makeInput("Nombre (ej. Banorte Clásica, BBVA, Nu, AMEX)", c.name, false);
            setTopMargin(etName, 8);
            etName.addTextChangedListener(simpleWatcher(s -> c.name = s));
            card.addView(etName);

            // 2-col: Línea de crédito | Deuda actual
            LinearLayout rowAmounts = new LinearLayout(activity);
            rowAmounts.setOrientation(LinearLayout.HORIZONTAL);
            setTopMargin(rowAmounts, 8);

            LinearLayout colLimit = new LinearLayout(activity);
            colLimit.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clLp.rightMargin = dp(6);
            colLimit.setLayoutParams(clLp);
            colLimit.addView(makeFieldCaption("Límite de crédito"));
            EditText etLimit = makeInput("25000", c.creditLimit > 0 ? trimZero(c.creditLimit) : "", true);
            NorteTheme.applyTabular(etLimit);
            etLimit.addTextChangedListener(simpleWatcher(s -> c.creditLimit = parseDouble(s)));
            colLimit.addView(etLimit);

            LinearLayout colDebt = new LinearLayout(activity);
            colDebt.setOrientation(LinearLayout.VERTICAL);
            colDebt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            colDebt.addView(makeFieldCaption("Deuda actual"));
            final EditText etDue = makeInput("0", c.statementDue > 0 ? trimZero(c.statementDue) : "", true);
            NorteTheme.applyTabular(etDue);
            EditText etDebt = makeInput("0", c.currentDebt > 0 ? trimZero(c.currentDebt) : "", true);
            NorteTheme.applyTabular(etDebt);
            etDebt.addTextChangedListener(simpleWatcher(s -> {
                c.currentDebt = parseDouble(s);
                if (TextUtils.isEmpty(etDue.getText().toString().trim())) {
                    c.statementDue = c.currentDebt;
                }
            }));
            colDebt.addView(etDebt);

            rowAmounts.addView(colLimit);
            rowAmounts.addView(colDebt);
            card.addView(rowAmounts);

            card.addView(makeFieldCaption("Saldo para no generar intereses (opcional)"));
            etDue.addTextChangedListener(simpleWatcher(s -> {
                if (s.trim().isEmpty()) {
                    c.statementDue = c.currentDebt;
                } else {
                    c.statementDue = parseDouble(s);
                }
            }));
            card.addView(etDue);

            // 2-col: Día de corte (1-31) | Día de pago (1-31)
            LinearLayout rowDays = new LinearLayout(activity);
            rowDays.setOrientation(LinearLayout.HORIZONTAL);
            setTopMargin(rowDays, 8);

            LinearLayout colCut = new LinearLayout(activity);
            colCut.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams ccLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            ccLp.rightMargin = dp(6);
            colCut.setLayoutParams(ccLp);
            colCut.addView(makeFieldCaption("Día de corte (1-31)"));
            EditText etCut = makeIntegerInput("15", String.valueOf(c.cutoffDay));
            NorteTheme.applyTabular(etCut);
            etCut.addTextChangedListener(simpleWatcher(s -> c.cutoffDay = clampDay(s, 15)));
            colCut.addView(etCut);

            LinearLayout colPay = new LinearLayout(activity);
            colPay.setOrientation(LinearLayout.VERTICAL);
            colPay.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            colPay.addView(makeFieldCaption("Día de pago (1-31)"));
            EditText etPay = makeIntegerInput("5", String.valueOf(c.paymentDay));
            NorteTheme.applyTabular(etPay);
            etPay.addTextChangedListener(simpleWatcher(s -> c.paymentDay = clampDay(s, 5)));
            colPay.addView(etPay);

            rowDays.addView(colCut);
            rowDays.addView(colPay);
            card.addView(rowDays);

            stepContainer.addView(card);
        }

        TextView btnAdd = makeActionBtn("+ Agregar otra tarjeta", theme.primarySoft, theme.primary, theme.alphaColor(theme.primary, 90));
        setTopMargin(btnAdd, 12);
        btnAdd.setOnClickListener(v -> {
            cards.add(new CardDraft("", 20000, 0, 0, 15, 5));
            renderCurrentStep();
        });
        stepContainer.addView(btnAdd);
    }

    // --- Step 4: Inversiones (Opcional Sí / No) ---

    private void renderStep4Investments() {
        LinearLayout toggleRow = new LinearLayout(activity);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView chipNo = makeChoiceChip("No por ahora", !useInvestments);
        LinearLayout.LayoutParams noLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        noLp.rightMargin = dp(8);
        chipNo.setLayoutParams(noLp);
        chipNo.setOnClickListener(v -> {
            useInvestments = false;
            renderCurrentStep();
        });

        TextView chipYes = makeChoiceChip("Sí, tengo inversiones", useInvestments);
        chipYes.setLayoutParams(new LinearLayout.LayoutParams(0, dp(42), 1f));
        chipYes.setOnClickListener(v -> {
            useInvestments = true;
            if (investments.isEmpty()) {
                investments.add(new InvestmentDraft("Cetes", 5000, 9.5));
            }
            renderCurrentStep();
        });

        toggleRow.addView(chipNo);
        toggleRow.addView(chipYes);
        stepContainer.addView(toggleRow);

        if (!useInvestments) {
            LinearLayout info = makeCard(theme.surface, theme.line, 18);
            setTopMargin(info, 12);
            info.addView(makeText("Sin inversiones registradas por ahora", 14, theme.ink, true));
            TextView sub = makeText("Cuando empieces a invertir en Cetes, GBM o Nu Cajita podrás agregarlas con 1 toque desde Resumen.", 12.5f, theme.muted, false);
            sub.setPadding(0, dp(4), 0, 0);
            info.addView(sub);
            stepContainer.addView(info);
            return;
        }

        HorizontalScrollView invScroll = new HorizontalScrollView(activity);
        invScroll.setHorizontalScrollBarEnabled(false);
        setTopMargin(invScroll, 12);
        LinearLayout invRow = new LinearLayout(activity);
        invRow.setOrientation(LinearLayout.HORIZONTAL);
        String[][] presets = new String[][]{
                {"Cetes", "9.5"},
                {"Nu Cajita", "12.0"},
                {"GBM", "8.5"}
        };
        for (int i = 0; i < presets.length; i++) {
            final String pName = presets[i][0];
            final double pRate = Double.parseDouble(presets[i][1]);
            TextView chip = makePill("+ " + pName + " (" + presets[i][1] + "%)", theme.surface, theme.primary, theme.line);
            if (i > 0) setLeftMargin(chip, 6);
            chip.setOnClickListener(v -> {
                investments.add(new InvestmentDraft(pName, 0, pRate));
                renderCurrentStep();
            });
            invRow.addView(chip);
        }
        invScroll.addView(invRow);
        stepContainer.addView(invScroll);

        for (int i = 0; i < investments.size(); i++) {
            final int idx = i;
            final InvestmentDraft inv = investments.get(i);

            LinearLayout card = makeCard(theme.surface, theme.line, 18);
            setTopMargin(card, 10);

            LinearLayout head = new LinearLayout(activity);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView lbl = makeMono("INSTRUMENTO #" + (i + 1));
            lbl.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(lbl);

            TextView btnDel = makePill("Quitar", theme.negativeSoft, theme.negative, Color.TRANSPARENT);
            btnDel.setOnClickListener(v -> {
                investments.remove(idx);
                if (investments.isEmpty()) useInvestments = false;
                renderCurrentStep();
            });
            head.addView(btnDel);
            card.addView(head);

            EditText etName = makeInput("Instrumento (ej. Cetes, GBM, Nu Cajita)", inv.name, false);
            setTopMargin(etName, 8);
            etName.addTextChangedListener(simpleWatcher(s -> inv.name = s));
            card.addView(etName);

            LinearLayout rowVals = new LinearLayout(activity);
            rowVals.setOrientation(LinearLayout.HORIZONTAL);
            setTopMargin(rowVals, 8);

            LinearLayout colBal = new LinearLayout(activity);
            colBal.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f);
            cbLp.rightMargin = dp(6);
            colBal.setLayoutParams(cbLp);
            colBal.addView(makeFieldCaption("Saldo actual ($ MXN)"));
            EditText etBal = makeInput("5000", inv.balance > 0 ? trimZero(inv.balance) : "", true);
            NorteTheme.applyTabular(etBal);
            etBal.addTextChangedListener(simpleWatcher(s -> inv.balance = parseDouble(s)));
            colBal.addView(etBal);

            LinearLayout colRate = new LinearLayout(activity);
            colRate.setOrientation(LinearLayout.VERTICAL);
            colRate.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f));
            colRate.addView(makeFieldCaption("Tasa anual (%)"));
            EditText etRate = makeInput("9.5", trimZero(inv.annualRatePct), true);
            NorteTheme.applyTabular(etRate);
            etRate.addTextChangedListener(simpleWatcher(s -> inv.annualRatePct = parseDouble(s)));
            colRate.addView(etRate);

            rowVals.addView(colBal);
            rowVals.addView(colRate);
            card.addView(rowVals);

            stepContainer.addView(card);
        }

        TextView btnAdd = makeActionBtn("+ Agregar otro instrumento", theme.primarySoft, theme.primary, theme.alphaColor(theme.primary, 90));
        setTopMargin(btnAdd, 12);
        btnAdd.setOnClickListener(v -> {
            investments.add(new InvestmentDraft("", 0, 9.0));
            renderCurrentStep();
        });
        stepContainer.addView(btnAdd);
    }

    // --- Step 5: Seguridad, Notificaciones Bancarias Locales y Widgets ---

    private void renderStep5Finish() {
        // 1. Local Bank Notifications Permission Card
        boolean notifEnabled = BankNotificationListener.isPermissionEnabled(activity);
        LinearLayout notifCard = makeCard(theme.surface, theme.line, 18);
        LinearLayout nh = new LinearLayout(activity);
        nh.setOrientation(LinearLayout.HORIZONTAL);
        nh.setGravity(Gravity.CENTER_VERTICAL);
        TextView nt = makeText("Detector bancario (Opcional)", 14.5f, theme.ink, true);
        nt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nh.addView(nt);
        nh.addView(makePill(notifEnabled ? "Activo ✓" : "100% Local",
                notifEnabled ? theme.positiveSoft : theme.primarySoft,
                notifEnabled ? theme.positive : theme.primary,
                Color.TRANSPARENT));
        notifCard.addView(nh);

        TextView np = makeText(
                "Analiza alertas de compras y abonos de tus bancos exclusivamente en la memoria local de tu teléfono para autocompletar montos. El texto crudo jamás se envía a ningún servidor.",
                12, theme.muted, false);
        np.setPadding(0, dp(6), 0, dp(10));
        notifCard.addView(np);

        TextView btnNotif = makeActionBtn(
                notifEnabled ? "Revisar permiso de notificaciones" : "Activar permiso de notificaciones",
                theme.surface2, theme.ink, theme.line);
        btnNotif.setOnClickListener(v -> {
            if (activity instanceof MainActivity) {
                ((MainActivity) activity).requestNotificationAccessWithDisclosure();
            } else {
                try {
                    activity.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (Exception e) {
                    Toast.makeText(activity, "Ve a Ajustes → Acceso a notificaciones → Mis Finanzas", Toast.LENGTH_LONG).show();
                }
            }
        });
        notifCard.addView(btnNotif);
        stepContainer.addView(notifCard);

        // 2. Security Toggles Card (Biometric/PIN + Hide Recents)
        LinearLayout secCard = makeCard(theme.surface, theme.line, 18);
        setTopMargin(secCard, 10);
        secCard.addView(makeText("Protección en tu dispositivo", 14.5f, theme.ink, true));

        LinearLayout lockRow = new LinearLayout(activity);
        lockRow.setOrientation(LinearLayout.HORIZONTAL);
        lockRow.setGravity(Gravity.CENTER_VERTICAL);
        setTopMargin(lockRow, 10);
        LinearLayout lockCol = new LinearLayout(activity);
        lockCol.setOrientation(LinearLayout.VERTICAL);
        lockCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        lockCol.addView(makeText("Bloqueo con huella / PIN", 13.5f, theme.ink, true));
        lockCol.addView(makeText("Pide desbloqueo del teléfono tras 2 min de inactividad.", 11.5f, theme.muted, false));
        lockRow.addView(lockCol);

        Switch swLock = new Switch(activity);
        styleSwitch(swLock);
        swLock.setChecked(FinanceStore.isAppLockEnabled(activity));
        swLock.setOnCheckedChangeListener((CompoundButton buttonView, boolean isChecked) -> {
            if (isChecked) {
                KeyguardManager km = (KeyguardManager) activity.getSystemService(Context.KEYGUARD_SERVICE);
                if (km == null || !km.isKeyguardSecure()) {
                    buttonView.setChecked(false);
                    Toast.makeText(activity, "Configura primero un PIN o huella en los Ajustes de Android.", Toast.LENGTH_LONG).show();
                    return;
                }
            }
            FinanceStore.setAppLockEnabled(activity, isChecked);
            if (activity instanceof MainActivity) {
                ((MainActivity) activity).markUnlockedNow();
            }
        });
        lockRow.addView(swLock);
        secCard.addView(lockRow);

        LinearLayout hideRow = new LinearLayout(activity);
        hideRow.setOrientation(LinearLayout.HORIZONTAL);
        hideRow.setGravity(Gravity.CENTER_VERTICAL);
        setTopMargin(hideRow, 10);
        LinearLayout hideCol = new LinearLayout(activity);
        hideCol.setOrientation(LinearLayout.VERTICAL);
        hideCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hideCol.addView(makeText("Ocultar pantalla en multitarea", 13.5f, theme.ink, true));
        hideCol.addView(makeText("Oculta tus saldos en la vista de apps recientes.", 11.5f, theme.muted, false));
        hideRow.addView(hideCol);

        Switch swHide = new Switch(activity);
        styleSwitch(swHide);
        swHide.setChecked(FinanceStore.isHideRecentsEnabled(activity));
        swHide.setOnCheckedChangeListener((buttonView, isChecked) -> {
            FinanceStore.setHideRecentsEnabled(activity, isChecked);
            Window w = dialog != null ? dialog.getWindow() : null;
            if (w != null) {
                if (isChecked) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                else w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
            if (activity instanceof MainActivity) {
                ((MainActivity) activity).applyWindowPrivacyFlags();
            }
        });
        hideRow.addView(swHide);
        secCard.addView(hideRow);
        stepContainer.addView(secCard);

        // 3. Quick Widgets Guide Card
        LinearLayout widCard = makeCard(theme.surface, theme.line, 18);
        setTopMargin(widCard, 10);
        widCard.addView(makeText("Widgets Norte para tu pantalla de inicio", 14.5f, theme.ink, true));
        TextView widDesc = makeText(
                "Incluye 2 widgets adaptables a modo oscuro y claro:\n"
                        + "• Resumen (4×2): saldo disponible, ritmo del mes y botones rápidos.\n"
                        + "• Captura rápida (4×1): registra gastos o ingresos en 2 segundos.\n\n"
                        + "Para agregarlos: mantén presionado tu escritorio → Widgets → Mis Finanzas.",
                12, theme.ink2, false);
        widDesc.setPadding(0, dp(6), 0, 0);
        widCard.addView(widDesc);
        stepContainer.addView(widCard);

        // 4. Ready Summary Card
        LinearLayout sumCard = makeCard(theme.hero, Color.TRANSPARENT, 18);
        setTopMargin(sumCard, 12);
        sumCard.addView(makeMonoColor("RESUMEN DE TU ESPACIO", theme.heroMuted));
        int cardCount = useCreditCards ? countNamedCards() : 0;
        int invCount = useInvestments ? countNamedInvestments() : 0;
        TextView sumLines = makeText(
                "• Liquidez inicial: " + FinanceStore.formatMxn(sumAccounts()) + " (" + countNamedAccounts() + " cuentas)\n"
                        + "• Presupuesto mensual: " + FinanceStore.formatMxn(sumBudgets()) + " (" + countNamedCategories() + " categorías)\n"
                        + "• Tarjetas de crédito: " + (cardCount == 0 ? "Ninguna por ahora" : (cardCount + " configurada(s)")) + "\n"
                        + "• Inversiones: " + (invCount == 0 ? "Ninguna por ahora" : (invCount + " instrumento(s)")),
                12.5f, theme.heroFg, false);
        NorteTheme.applyTabular(sumLines);
        sumLines.setPadding(0, dp(6), 0, 0);
        sumCard.addView(sumLines);
        stepContainer.addView(sumCard);
    }

    private void submitOnboarding() {
        saving = true;
        btnNext.setText("Guardando tu espacio...");
        final Context appCtx = activity.getApplicationContext();

        executor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("action", "saveOnboarding");
                String cloudName = FinanceStore.getCloudUserName(appCtx);
                if (!TextUtils.isEmpty(cloudName)) {
                    payload.put("displayName", cloudName);
                }

                JSONArray accArr = new JSONArray();
                int aIdx = 1;
                for (AccountDraft a : accounts) {
                    String nm = a.name == null ? "" : a.name.trim();
                    if (nm.isEmpty()) continue;
                    String type = nm.toLowerCase(Locale.US).contains("efectivo") ? "cash" : a.type;
                    accArr.put(new JSONObject()
                            .put("id", "acc-" + (aIdx++))
                            .put("name", nm)
                            .put("type", type)
                            .put("balance", Math.max(0, a.balance)));
                }
                payload.put("accounts", accArr);

                JSONArray catArr = new JSONArray();
                for (CategoryDraft c : categories) {
                    String nm = c.name == null ? "" : c.name.trim();
                    if (nm.isEmpty()) continue;
                    catArr.put(new JSONObject()
                            .put("name", nm)
                            .put("budget", Math.max(0, c.budget))
                            .put("operational", true));
                }
                payload.put("categories", catArr);

                JSONArray cardArr = new JSONArray();
                if (useCreditCards) {
                    for (CardDraft cd : cards) {
                        String nm = cd.name == null ? "" : cd.name.trim();
                        if (nm.isEmpty()) continue;
                        double limit = Math.max(0, cd.creditLimit);
                        double debt = Math.max(0, cd.currentDebt);
                        double due = Math.max(0, cd.statementDue);
                        cardArr.put(new JSONObject()
                                .put("name", nm)
                                .put("creditLimit", limit)
                                .put("currentDebt", debt)
                                .put("availableCredit", Math.max(0, limit - debt))
                                .put("statementDue", due)
                                .put("cutoffDay", Math.max(1, Math.min(31, cd.cutoffDay)))
                                .put("paymentDay", Math.max(1, Math.min(31, cd.paymentDay))));
                    }
                }
                payload.put("creditCards", cardArr);

                JSONArray invArr = new JSONArray();
                if (useInvestments) {
                    int iIdx = 1;
                    for (InvestmentDraft inv : investments) {
                        String nm = inv.name == null ? "" : inv.name.trim();
                        if (nm.isEmpty()) continue;
                        invArr.put(new JSONObject()
                                .put("id", "inv-" + (iIdx++))
                                .put("name", nm)
                                .put("balance", Math.max(0, inv.balance))
                                .put("annualRatePct", Math.max(0, Math.min(100, inv.annualRatePct))));
                    }
                }
                payload.put("investments", invArr);

                final JSONObject res = FinanceStore.sendAction(appCtx, payload);
                FinanzasWidgetProvider.updateAllWidgetsFromCache(appCtx);

                mainHandler.post(() -> {
                    saving = false;
                    if (res.optBoolean("ok", false)) {
                        Toast.makeText(activity,
                                res.optString("message", "¡Espacio financiero listo! ✓"),
                                Toast.LENGTH_LONG).show();
                        if (dialog != null && dialog.isShowing()) {
                            dialog.dismiss();
                        }
                        if (listener != null) {
                            listener.onCompleted(res);
                        }
                    } else {
                        btnNext.setText("Comenzar con mis finanzas");
                        Toast.makeText(activity,
                                res.optString("error", "No se pudo guardar la configuración"),
                                Toast.LENGTH_LONG).show();
                    }
                });
            } catch (final Exception e) {
                mainHandler.post(() -> {
                    saving = false;
                    btnNext.setText("Comenzar con mis finanzas");
                    Toast.makeText(activity, "Error: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    // --- Calculations & UI Helpers ---

    private double sumAccounts() {
        double s = 0;
        for (AccountDraft a : accounts) {
            if (a.name != null && !a.name.trim().isEmpty()) s += Math.max(0, a.balance);
        }
        return s;
    }

    private double sumBudgets() {
        double s = 0;
        for (CategoryDraft c : categories) {
            if (c.name != null && !c.name.trim().isEmpty()) s += Math.max(0, c.budget);
        }
        return s;
    }

    private int countNamedAccounts() {
        int n = 0;
        for (AccountDraft a : accounts) if (a.name != null && !a.name.trim().isEmpty()) n++;
        return n;
    }

    private int countNamedCategories() {
        int n = 0;
        for (CategoryDraft c : categories) if (c.name != null && !c.name.trim().isEmpty()) n++;
        return n;
    }

    private int countNamedCards() {
        int n = 0;
        for (CardDraft c : cards) if (c.name != null && !c.name.trim().isEmpty()) n++;
        return n;
    }

    private int countNamedInvestments() {
        int n = 0;
        for (InvestmentDraft i : investments) if (i.name != null && !i.name.trim().isEmpty()) n++;
        return n;
    }

    private interface StringConsumer {
        void accept(String s);
    }

    private TextWatcher simpleWatcher(final StringConsumer consumer) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                consumer.accept(s == null ? "" : s.toString());
            }
        };
    }

    private double parseDouble(String raw) {
        if (raw == null) return 0;
        try {
            return Math.max(0, Double.parseDouble(raw.trim().replace(",", "")));
        } catch (Exception e) {
            return 0;
        }
    }

    private int clampDay(String raw, int fallback) {
        try {
            int d = Integer.parseInt(raw.trim());
            return Math.max(1, Math.min(31, d));
        } catch (Exception e) {
            return fallback;
        }
    }

    private String trimZero(double v) {
        if (Math.abs(v - Math.round(v)) < 0.005) {
            return String.valueOf(Math.round(v));
        }
        return String.format(Locale.US, "%.2f", v);
    }

    private EditText makeInput(String hint, String value, boolean decimal) {
        EditText et = new EditText(activity);
        et.setHint(hint);
        et.setHintTextColor(theme.muted);
        et.setText(value == null ? "" : value);
        et.setTextColor(theme.ink);
        et.setTypeface(NorteTheme.sansMedium(activity));
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        et.setSingleLine(true);
        et.setInputType(decimal
                ? (InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL)
                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface2);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), theme.line);
        et.setBackground(bg);
        return et;
    }

    private EditText makeIntegerInput(String hint, String value) {
        EditText et = makeInput(hint, value, false);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        return et;
    }

    private TextView makeFieldCaption(String text) {
        TextView tv = makeText(text, 11.5f, theme.muted, false);
        tv.setPadding(dp(2), dp(8), 0, dp(4));
        return tv;
    }

    private TextView makeChoiceChip(String label, boolean active) {
        TextView tv = makeText(label, 12.5f, active ? theme.primary : theme.ink2, true);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(999));
        gd.setColor(active ? theme.primarySoft : theme.surface);
        gd.setStroke(dp(1), active ? theme.primary : theme.line);
        tv.setBackground(gd);
        return tv;
    }

    private TextView makeActionBtn(String text, int bgCol, int fgCol, int strokeCol) {
        TextView tv = makeText(text, 13.5f, fgCol, true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgCol);
        gd.setCornerRadius(dp(999));
        if (strokeCol != Color.TRANSPARENT) {
            gd.setStroke(dp(1), strokeCol);
        }
        tv.setBackground(gd);
        return tv;
    }

    private LinearLayout makeCard(int bg, int stroke, int radiusDp) {
        LinearLayout c = new LinearLayout(activity);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(15), dp(13), dp(15), dp(13));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(radiusDp));
        if (stroke != Color.TRANSPARENT) {
            gd.setStroke(dp(1), stroke);
        }
        c.setBackground(gd);
        return c;
    }

    private TextView makePill(String text, int bg, int fg, int stroke) {
        TextView tv = makeText(text, 12, fg, true);
        tv.setGravity(Gravity.CENTER);
        tv.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        tv.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(999));
        if (stroke != Color.TRANSPARENT) {
            gd.setStroke(dp(1), stroke);
        }
        tv.setBackground(gd);
        return tv;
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

    private TextView makeMono(String text) {
        return makeMonoColor(text, theme.muted);
    }

    private TextView makeMonoColor(String text, int color) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTextColor(color);
        tv.setTypeface(NorteTheme.monoMedium(activity));
        tv.setLetterSpacing(0.08f);
        return tv;
    }

    private TextView makeText(String text, float sp, int color, boolean bold) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(bold ? NorteTheme.sansSemiBold(activity) : NorteTheme.sansRegular(activity));
        return tv;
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
                TypedValue.COMPLEX_UNIT_DIP, val, activity.getResources().getDisplayMetrics()));
    }
}
