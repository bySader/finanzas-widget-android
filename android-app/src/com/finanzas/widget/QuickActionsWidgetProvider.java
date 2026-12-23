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
 * Privacy / Quick 4x1 Home Screen Widget.
 * Displays ZERO monetary amounts — only the 3 key actions:
 *   1. - Gasto   -> QuickCaptureActivity (expense)
 *   2. + Ingreso -> QuickCaptureActivity (income)
 *   3. 🔔 [N]    -> MainActivity straight to Notifications panel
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
        int pendingCount = FinanceStore.getPendingDetections(context).length();
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        for (int id : ids) {
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_quick);

            if (pendingCount > 0) {
                rv.setInt(R.id.btn_quick_notifs, "setBackgroundResource", R.drawable.widget_pending_strip);
                rv.setTextColor(R.id.btn_quick_notifs, Color.parseColor("#D1FAE5"));
                rv.setTextViewText(R.id.btn_quick_notifs, "🔔 " + pendingCount);
            } else {
                rv.setInt(R.id.btn_quick_notifs, "setBackgroundResource", R.drawable.widget_btn_secondary);
                rv.setTextColor(R.id.btn_quick_notifs, Color.parseColor("#8B98A9"));
                rv.setTextViewText(R.id.btn_quick_notifs, "🔔");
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
