package com.finanzas.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FinanzasWidgetProvider extends AppWidgetProvider {

    public static final String ACTION_REFRESH_WIDGET = "com.finanzas.widget.ACTION_REFRESH_WIDGET";
    public static final String EXTRA_QUICK_ACTION = "quick_action";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        // Renderizar de inmediato desde caché para cero latencia visual
        renderWidgetsFromCache(context, appWidgetManager, appWidgetIds);
        // Si ya hay URL configurada, actualizar en segundo plano desde Google Sheets
        if (FinanceStore.isConfigured(context)) {
            final PendingResult pendingResult = goAsync();
            final Context appCtx = context.getApplicationContext();
            EXECUTOR.execute(() -> {
                try {
                    FinanceStore.fetchSummary(appCtx, null);
                    updateAllWidgetsFromCache(appCtx);
                } catch (Exception ignored) {
                } finally {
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
    }

    private static void showSyncingIndicator(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(context, FinanzasWidgetProvider.class));
        if (ids == null || ids.length == 0) return;
        for (int id : ids) {
            RemoteViews rv = buildRemoteViews(context, FinanceStore.getCachedOrDemoJson(context));
            rv.setTextViewText(R.id.tv_widget_updated, "Sincronizando...");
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

        String activeSheet = data.optString("activeSheet", "Mis Finanzas");
        String updatedAt = data.optString("updatedAt", "Sincronizado");
        views.setTextViewText(R.id.tv_widget_sheet, "● " + activeSheet);
        views.setTextViewText(R.id.tv_widget_updated, shortenTimestamp(updatedAt));

        // Liquidez
        JSONObject liq = data.optJSONObject("liquidez");
        double liqTotal = liq != null ? liq.optDouble("total", 0) : 0;
        views.setTextViewText(R.id.tv_widget_liquidez_total, FinanceStore.formatMxn(liqTotal));

        StringBuilder liqSub = new StringBuilder();
        if (liq != null) {
            JSONArray cuentas = liq.optJSONArray("cuentas");
            if (cuentas != null) {
                int shown = 0;
                for (int i = 0; i < cuentas.length() && shown < 2; i++) {
                    JSONObject c = cuentas.optJSONObject(i);
                    if (c == null) continue;
                    if (shown > 0) liqSub.append(" · ");
                    String name = shortenAccountName(c.optString("nombre", ""));
                    liqSub.append(name).append(' ').append(compactAmount(c.optDouble("monto", 0)));
                    shown++;
                }
            }
        }
        views.setTextViewText(R.id.tv_widget_liquidez_sub,
                liqSub.length() > 0 ? liqSub.toString() : "Nómina · Efectivo");

        // Presupuesto Mensual
        JSONObject pres = data.optJSONObject("presupuesto");
        double presInicial = pres != null ? pres.optDouble("inicial", 0) : 0;
        double presActual = pres != null ? pres.optDouble("actual", 0) : 0;
        double presRestante = pres != null ? pres.optDouble("restante", 0) : 0;
        int pct = pres != null ? (int) Math.round(Math.min(100, Math.max(0, pres.optDouble("pct", 0)))) : 0;

        views.setTextViewText(R.id.tv_widget_pres_restante, FinanceStore.formatMxn(presRestante));
        views.setTextColor(R.id.tv_widget_pres_restante,
                presRestante < 0 ? Color.parseColor("#F87171") : Color.parseColor("#34D399"));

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

        views.setTextViewText(R.id.tv_widget_pres_sub,
                "Gastado " + compactAmount(presActual) + " / " + compactAmount(presInicial));

        // Alertas de categorías
        boolean configured = FinanceStore.isConfigured(context);
        JSONArray alertas = pres != null ? pres.optJSONArray("alertas") : null;
        if (!configured) {
            views.setInt(R.id.tv_widget_alert, "setBackgroundResource", R.drawable.widget_alert_ok);
            views.setTextColor(R.id.tv_widget_alert, Color.parseColor("#A7F3D0"));
            views.setTextViewText(R.id.tv_widget_alert, "⚙ Modo vista previa · Toca para conectar tu Google Sheet");
        } else if (alertas != null && alertas.length() > 0) {
            StringBuilder alertMsg = new StringBuilder("⚠ Alerta: ");
            int limit = Math.min(2, alertas.length());
            for (int i = 0; i < limit; i++) {
                JSONObject a = alertas.optJSONObject(i);
                if (a == null) continue;
                if (i > 0) alertMsg.append(", ");
                String st = a.optString("status", "warning");
                alertMsg.append(a.optString("concepto", ""));
                if ("exceeded".equals(st)) {
                    alertMsg.append(" (").append(compactAmount(a.optDouble("restante", 0))).append(")");
                } else {
                    alertMsg.append(" (").append((int) a.optDouble("pct", 80)).append("%)");
                }
            }
            if (alertas.length() > 2) {
                alertMsg.append(" +").append(alertas.length() - 2);
            }
            views.setInt(R.id.tv_widget_alert, "setBackgroundResource", R.drawable.widget_alert_warn);
            views.setTextColor(R.id.tv_widget_alert, Color.parseColor("#FECACA"));
            views.setTextViewText(R.id.tv_widget_alert, alertMsg.toString());
        } else {
            views.setInt(R.id.tv_widget_alert, "setBackgroundResource", R.drawable.widget_alert_ok);
            views.setTextColor(R.id.tv_widget_alert, Color.parseColor("#A7F3D0"));
            views.setTextViewText(R.id.tv_widget_alert, "✓ Todas tus categorías dentro del presupuesto mensual");
        }

        // PendingIntents
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

        Intent openAppIntent = new Intent(context, MainActivity.class);
        openAppIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPi = PendingIntent.getActivity(context, 100, openAppIntent, flags);
        views.setOnClickPendingIntent(R.id.widget_root, openPi);

        Intent addExpenseIntent = new Intent(context, MainActivity.class);
        addExpenseIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        addExpenseIntent.putExtra(EXTRA_QUICK_ACTION, "gasto");
        PendingIntent expensePi = PendingIntent.getActivity(context, 101, addExpenseIntent, flags);
        views.setOnClickPendingIntent(R.id.btn_widget_add_expense, expensePi);

        Intent addIncomeIntent = new Intent(context, MainActivity.class);
        addIncomeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        addIncomeIntent.putExtra(EXTRA_QUICK_ACTION, "ingreso");
        PendingIntent incomePi = PendingIntent.getActivity(context, 102, addIncomeIntent, flags);
        views.setOnClickPendingIntent(R.id.btn_widget_add_income, incomePi);

        Intent refreshIntent = new Intent(context, FinanzasWidgetProvider.class);
        refreshIntent.setAction(ACTION_REFRESH_WIDGET);
        PendingIntent refreshPi = PendingIntent.getBroadcast(context, 103, refreshIntent, flags);
        views.setOnClickPendingIntent(R.id.btn_widget_refresh, refreshPi);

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
        if (ts.length() > 16) {
            return ts.substring(ts.length() - 5);
        }
        return ts;
    }
}
