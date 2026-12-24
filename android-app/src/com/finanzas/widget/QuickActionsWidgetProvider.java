package com.finanzas.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.widget.RemoteViews;

/**
 * Privacy / Quick 4x1 Home Screen Widget ("Norte" design system).
 * Displays ZERO monetary amounts — only the 3 key actions:
 *   1. − Gasto   -> QuickCaptureActivity (expense)
 *   2. + Ingreso -> QuickCaptureActivity (income)
 *   3. Alertas   -> MainActivity straight to Notifications panel
 */
public class QuickActionsWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        renderAll(context, appWidgetManager, appWidgetIds);
    }

    public static void updateAllQuickWidgets(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(context, QuickActionsWidgetProvider.class));
        if (ids != null && ids.length > 0) {
            renderAll(context, mgr, ids);
        }
    }

    private static void renderAll(Context context, AppWidgetManager mgr, int[] ids) {
        NorteTheme theme = NorteTheme.of(context);
        boolean dark = theme.dark;
        int pendingCount = FinanceStore.getPendingDetections(context).length();

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        for (int id : ids) {
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_quick);

            rv.setInt(R.id.quick_widget_root, "setBackgroundResource",
                    dark ? R.drawable.widget_bg : R.drawable.widget_bg_light);

            rv.setInt(R.id.btn_quick_expense, "setBackgroundResource",
                    dark ? R.drawable.widget_btn_secondary : R.drawable.widget_btn_secondary_light);
            rv.setTextColor(R.id.btn_quick_expense, theme.ink);

            rv.setInt(R.id.btn_quick_income, "setBackgroundResource",
                    dark ? R.drawable.widget_btn_pos_dark : R.drawable.widget_btn_pos_light);
            rv.setTextColor(R.id.btn_quick_income, dark ? Color.parseColor("#070C17") : Color.WHITE);

            if (pendingCount > 0) {
                rv.setInt(R.id.btn_quick_notifs, "setBackgroundResource",
                        dark ? R.drawable.widget_pending_strip : R.drawable.widget_pending_strip_light);
                rv.setTextColor(R.id.btn_quick_notifs, theme.accent);
                rv.setTextViewText(R.id.btn_quick_notifs, "Alertas (" + pendingCount + ")");
            } else {
                rv.setInt(R.id.btn_quick_notifs, "setBackgroundResource",
                        dark ? R.drawable.widget_btn_secondary : R.drawable.widget_btn_secondary_light);
                rv.setTextColor(R.id.btn_quick_notifs, theme.muted);
                rv.setTextViewText(R.id.btn_quick_notifs, "Alertas");
            }

            Intent expIntent = new Intent(context, QuickCaptureActivity.class);
            expIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            expIntent.putExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION, "gasto");
            rv.setOnClickPendingIntent(R.id.btn_quick_expense,
                    PendingIntent.getActivity(context, 301, expIntent, flags));

            Intent incIntent = new Intent(context, QuickCaptureActivity.class);
            incIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            incIntent.putExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION, "ingreso");
            rv.setOnClickPendingIntent(R.id.btn_quick_income,
                    PendingIntent.getActivity(context, 302, incIntent, flags));

            Intent notifIntent = new Intent(context, MainActivity.class);
            notifIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            notifIntent.putExtra(FinanzasWidgetProvider.EXTRA_OPEN_NOTIFS, true);
            rv.setOnClickPendingIntent(R.id.btn_quick_notifs,
                    PendingIntent.getActivity(context, 303, notifIntent, flags));

            mgr.updateAppWidget(id, rv);
        }
    }
}
