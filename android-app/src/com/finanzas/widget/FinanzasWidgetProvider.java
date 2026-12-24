package com.finanzas.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FinanzasWidgetProvider extends AppWidgetProvider {

    public static final String ACTION_REFRESH_WIDGET = "com.finanzas.widget.ACTION_REFRESH_WIDGET";
    public static final String EXTRA_QUICK_ACTION = "quick_action";
    public static final String EXTRA_OPEN_NOTIFS = "open_notifications_panel";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        renderWidgetsFromCache(context, appWidgetManager, appWidgetIds);
        QuickActionsWidgetProvider.updateAllQuickWidgets(context);
        if (FinanceStore.isConfigured(context)) {
            final PendingResult pendingResult = goAsync();
            final Context appCtx = context.getApplicationContext();
            EXECUTOR.execute(() -> {
                try {
                    FinanceStore.fetchSummary(appCtx, null);
                } catch (Exception ignored) {
                } finally {
                    updateAllWidgetsFromCache(appCtx);
                    pendingResult.finish();
                }
            });
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent != null && ACTION_REFRESH_WIDGET.equals(intent.getAction())) {
            final Context appCtx = context.getApplicationContext();
            showSyncingIndicator(appCtx);
            final PendingResult pendingResult = goAsync();
            EXECUTOR.execute(() -> {
                try {
                    FinanceStore.fetchSummary(appCtx, null);
                } catch (Exception ignored) {
                } finally {
                    updateAllWidgetsFromCache(appCtx);
                    pendingResult.finish();
                }
            });
        }
    }

    public static void updateAllWidgetsFromCache(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(context, FinanzasWidgetProvider.class));
        if (ids != null && ids.length > 0) {
            renderWidgetsFromCache(context, mgr, ids);
        }
        QuickActionsWidgetProvider.updateAllQuickWidgets(context);
    }

    private static void showSyncingIndicator(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(context, FinanzasWidgetProvider.class));
        if (ids == null || ids.length == 0) return;
        for (int id : ids) {
            RemoteViews rv = buildRemoteViews(context, FinanceStore.getCachedOrDemoJson(context));
            rv.setTextViewText(R.id.tv_widget_updated, "...");
            mgr.updateAppWidget(id, rv);
        }
    }

    private static void renderWidgetsFromCache(Context context, AppWidgetManager mgr, int[] ids) {
        JSONObject data = FinanceStore.getCachedOrDemoJson(context);
        for (int appWidgetId : ids) {
            RemoteViews views = buildRemoteViews(context, data);
            mgr.updateAppWidget(appWidgetId, views);
        }
    }

    private static RemoteViews buildRemoteViews(Context context, JSONObject data) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_finanzas);
        NorteTheme theme = NorteTheme.of(context);
        boolean dark = theme.dark;
        boolean hidden = FinanceStore.isBalanceHidden(context);

        // Apply Norte Dark / Light surfaces dynamically
        views.setInt(R.id.widget_root, "setBackgroundResource",
                dark ? R.drawable.widget_bg : R.drawable.widget_bg_light);
        views.setInt(R.id.widget_hero_box, "setBackgroundResource",
                dark ? R.drawable.widget_hero_dark : R.drawable.widget_hero_light);
        views.setInt(R.id.btn_widget_refresh, "setBackgroundResource",
                dark ? R.drawable.widget_btn_secondary : R.drawable.widget_btn_secondary_light);
        views.setTextColor(R.id.btn_widget_refresh, theme.ink2);
        views.setTextColor(R.id.tv_widget_sheet, theme.muted);
        views.setTextColor(R.id.tv_widget_updated, theme.muted);
        views.setInt(R.id.btn_widget_add_expense, "setBackgroundResource",
                dark ? R.drawable.widget_btn_secondary : R.drawable.widget_btn_secondary_light);
        views.setTextColor(R.id.btn_widget_add_expense, theme.ink);
        views.setInt(R.id.btn_widget_add_income, "setBackgroundResource",
                dark ? R.drawable.widget_btn_primary : R.drawable.widget_btn_primary_light);
        views.setTextColor(R.id.btn_widget_add_income, theme.onPrimary);
        views.setInt(R.id.tv_widget_pending_badge, "setBackgroundResource",
                dark ? R.drawable.widget_badge_amber_dark : R.drawable.widget_badge_amber_light);
        views.setTextColor(R.id.tv_widget_pending_badge, theme.accentInk);
        views.setInt(R.id.widget_pending_strip, "setBackgroundResource",
                dark ? R.drawable.widget_pending_strip : R.drawable.widget_pending_strip_light);
        views.setTextColor(R.id.tv_widget_pending_text, theme.accent);
        views.setTextColor(R.id.tv_widget_pending_action, theme.accent);

        String activeSheet = data.optString("activeSheet", "Mis Finanzas");
        String updatedAt = data.optString("updatedAt", "");
        views.setTextViewText(R.id.tv_widget_sheet, "●  " + activeSheet);
        views.setTextViewText(R.id.tv_widget_updated, FinanceStore.isConfigured(context) ? shortenTimestamp(updatedAt) : "Demo");

        int pendingCount = FinanceStore.getPendingDetections(context).length();
        if (pendingCount > 0) {
            views.setViewVisibility(R.id.tv_widget_pending_badge, View.VISIBLE);
            views.setTextViewText(R.id.tv_widget_pending_badge, "Alertas · " + pendingCount);
            views.setViewVisibility(R.id.widget_pending_strip, View.VISIBLE);
            views.setTextViewText(R.id.tv_widget_pending_text,
                    pendingCount + (pendingCount == 1 ? " movimiento por revisar" : " movimientos por revisar"));
        } else {
            views.setViewVisibility(R.id.tv_widget_pending_badge, View.GONE);
            views.setViewVisibility(R.id.widget_pending_strip, View.GONE);
        }

        // Hero available balance (respects hide_balance)
        JSONObject liq = data.optJSONObject("liquidez");
        double liqTotal = liq != null ? liq.optDouble("total", 0) : 0;
        JSONObject pres = data.optJSONObject("presupuesto");
        double presRestante = pres != null ? pres.optDouble("restante", 0) : 0;
        int pct = pres != null ? (int) Math.round(Math.min(100, Math.max(0, pres.optDouble("pct", 0)))) : 0;

        if (hidden) {
            views.setTextViewText(R.id.tv_widget_liquidez_total, "••••••");
            views.setTextViewText(R.id.tv_widget_liquidez_sub, "Saldos ocultos · Toca para abrir");
        } else {
            views.setTextViewText(R.id.tv_widget_liquidez_total, FinanceStore.formatMxn(liqTotal));
            StringBuilder sub = new StringBuilder();
            if (liq != null) {
                JSONArray cuentas = liq.optJSONArray("cuentas");
                if (cuentas != null) {
                    int shown = 0;
                    for (int i = 0; i < cuentas.length() && shown < 2; i++) {
                        JSONObject c = cuentas.optJSONObject(i);
                        if (c == null) continue;
                        if (shown > 0) sub.append(" · ");
                        sub.append(shortenAccountName(c.optString("nombre", "")))
                                .append(' ')
                                .append(compactAmount(c.optDouble("monto", 0)));
                        shown++;
                    }
                }
            }
            if (pres != null && pres.optDouble("inicial", 0) > 0) {
                if (sub.length() > 0) sub.append(" · ");
                sub.append("Libre ").append(compactAmount(presRestante));
            }
            views.setTextViewText(R.id.tv_widget_liquidez_sub,
                    sub.length() > 0 ? sub.toString() : "Toca para abrir tus finanzas");
        }

        boolean isDanger = presRestante < 0 || pct >= 85;
        if (isDanger) {
            views.setViewVisibility(R.id.pb_widget_ok, View.GONE);
            views.setViewVisibility(R.id.pb_widget_danger, View.VISIBLE);
            views.setProgressBar(R.id.pb_widget_danger, 100, pct, false);
        } else {
            views.setViewVisibility(R.id.pb_widget_danger, View.GONE);
            views.setViewVisibility(R.id.pb_widget_ok, View.VISIBLE);
            views.setProgressBar(R.id.pb_widget_ok, 100, pct, false);
        }

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        Intent openAppIntent = new Intent(context, MainActivity.class);
        openAppIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        views.setOnClickPendingIntent(R.id.widget_root,
                PendingIntent.getActivity(context, 100, openAppIntent, flags));

        Intent openNotifsIntent = new Intent(context, MainActivity.class);
        openNotifsIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        openNotifsIntent.putExtra(EXTRA_OPEN_NOTIFS, true);
        PendingIntent notifPi = PendingIntent.getActivity(context, 104, openNotifsIntent, flags);
        views.setOnClickPendingIntent(R.id.tv_widget_pending_badge, notifPi);
        views.setOnClickPendingIntent(R.id.widget_pending_strip, notifPi);

        Intent addExpenseIntent = new Intent(context, QuickCaptureActivity.class);
        addExpenseIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        addExpenseIntent.putExtra(EXTRA_QUICK_ACTION, "gasto");
        views.setOnClickPendingIntent(R.id.btn_widget_add_expense,
                PendingIntent.getActivity(context, 201, addExpenseIntent, flags));

        Intent addIncomeIntent = new Intent(context, QuickCaptureActivity.class);
        addIncomeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        addIncomeIntent.putExtra(EXTRA_QUICK_ACTION, "ingreso");
        views.setOnClickPendingIntent(R.id.btn_widget_add_income,
                PendingIntent.getActivity(context, 202, addIncomeIntent, flags));

        Intent refreshIntent = new Intent(context, FinanzasWidgetProvider.class);
        refreshIntent.setAction(ACTION_REFRESH_WIDGET);
        views.setOnClickPendingIntent(R.id.btn_widget_refresh,
                PendingIntent.getBroadcast(context, 103, refreshIntent, flags));

        return views;
    }

    private static String shortenAccountName(String raw) {
        if ("Nomina".equalsIgnoreCase(raw)) return "Nóm.";
        if ("Efectivo".equalsIgnoreCase(raw)) return "Efec.";
        if ("Vales Despensa".equalsIgnoreCase(raw)) return "Vales";
        return raw;
    }

    private static String compactAmount(double val) {
        double abs = Math.abs(val);
        String sign = val < 0 ? "-" : "";
        if (abs >= 10000) {
            return String.format("%s$%.1fk", sign, abs / 1000.0);
        }
        return String.format("%s$%.0f", sign, abs);
    }

    private static String shortenTimestamp(String ts) {
        if (ts == null) return "";
        if (ts.length() > 12) {
            return ts.substring(ts.length() - 5);
        }
        return ts;
    }
}
