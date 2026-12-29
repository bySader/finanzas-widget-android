package com.finanzas.widget;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import org.json.JSONObject;

/**
 * Listens for bank / card purchase and deposit notifications in the background
 * (when the user enables Notification Access in Android Settings), saves candidates
 * to FinanceStore's pending queue, and posts a 1-tap confirmation notification.
 *
 * Also supports on-demand scanning of currently visible notifications so the user
 * can immediately review and import existing bank alerts.
 */
public class BankNotificationListener extends NotificationListenerService {

    private static final String CHANNEL_ID = "finanzas_capture_channel";
    private static BankNotificationListener activeInstance;

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        activeInstance = this;
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        if (activeInstance == this) {
            activeInstance = null;
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) return;
        JSONObject detected = processNotification(this, sbn);
        if (detected != null) {
            boolean added = FinanceStore.addPendingDetection(this, detected);
            if (added) {
                showConfirmNotification(this, detected);
            }
        }
    }

    public static boolean isPermissionEnabled(Context ctx) {
        String pkgName = ctx.getPackageName();
        String flat = Settings.Secure.getString(ctx.getContentResolver(), "enabled_notification_listeners");
        if (TextUtils.isEmpty(flat)) return false;
        String[] names = flat.split(":");
        for (String name : names) {
            ComponentName cn = ComponentName.unflattenFromString(name);
            if (cn != null && TextUtils.equals(pkgName, cn.getPackageName())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Scans all currently active notifications sitting in the shade.
     * Returns count of newly discovered bank movement candidates.
     */
    public static int scanActiveNotifications(Context ctx) {
        if (activeInstance == null) {
            return -1; // Service not bound yet
        }
        int addedCount = 0;
        try {
            StatusBarNotification[] list = activeInstance.getActiveNotifications();
            if (list == null) return 0;
            // Pase 1: procesar primero notificaciones de Apps Bancarias nativas (fuente autoritativa)
            for (StatusBarNotification sbn : list) {
                if (sbn != null && BankNotificationParser.isLikelyBankApp(sbn.getPackageName())) {
                    JSONObject detected = processNotification(ctx, sbn);
                    if (detected != null && FinanceStore.addPendingDetection(ctx, detected)) {
                        addedCount++;
                    }
                }
            }
            // Pase 2: procesar correos u otras apps (si ya existe el movimiento por App Bancaria, se fusiona y no se duplica)
            for (StatusBarNotification sbn : list) {
                if (sbn != null && !BankNotificationParser.isLikelyBankApp(sbn.getPackageName())) {
                    JSONObject detected = processNotification(ctx, sbn);
                    if (detected != null && FinanceStore.addPendingDetection(ctx, detected)) {
                        addedCount++;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return addedCount;
    }

    private static JSONObject processNotification(Context ctx, StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return null;
        Notification n = sbn.getNotification();
        // Ignorar encabezados de resumen de grupo (ej. Gmail "3 correos nuevos" o resumen agrupado)
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            return null;
        }
        String pkg = sbn.getPackageName();
        if (pkg == null || pkg.equals(ctx.getPackageName())) return null;

        // Respetar preferencia del usuario si eligió ignorar notificaciones de apps de correo
        if (BankNotificationParser.isEmailApp(pkg) && !FinanceStore.isEmailAlertsEnabled(ctx)) {
            return null;
        }

        Bundle extras = n.extras;
        if (extras == null) return null;

        CharSequence titleCs = extras.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence textCs = extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence bigTextCs = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);

        String title = titleCs == null ? "" : titleCs.toString();
        String text = bigTextCs != null && bigTextCs.length() > (textCs == null ? 0 : textCs.length())
                ? bigTextCs.toString()
                : (textCs == null ? "" : textCs.toString());

        String appLabel = resolveAppLabel(ctx, pkg);
        return BankNotificationParser.parse(pkg, appLabel, title, text);
    }

    private static String resolveAppLabel(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence lbl = pm.getApplicationLabel(ai);
            return lbl != null ? lbl.toString() : pkg;
        } catch (Exception e) {
            return pkg;
        }
    }

    private static void showConfirmNotification(Context ctx, JSONObject item) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "Detección de gastos e ingresos",
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("Avisa cuando se detecta una compra o abono bancario para confirmar con 1 toque.");
                nm.createNotificationChannel(ch);
            }

            boolean isExpense = "gasto".equalsIgnoreCase(item.optString("tipo", "gasto"));
            String montoStr = FinanceStore.formatMxn(item.optDouble("monto", 0));
            String title = (isExpense ? "¿Registrar gasto de " : "¿Registrar ingreso de ") + montoStr + "?";
            String desc = item.optString("descripcion", "") + " · " + item.optString("metodoPago", "");

            Intent intent = new Intent(ctx, QuickCaptureActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            intent.putExtra(FinanzasWidgetProvider.EXTRA_QUICK_ACTION, isExpense ? "gasto" : "ingreso");
            intent.putExtra(QuickCaptureActivity.EXTRA_PREFILL_AMOUNT, String.format(java.util.Locale.US, "%.2f", item.optDouble("monto", 0)));
            intent.putExtra(QuickCaptureActivity.EXTRA_PREFILL_DESC, item.optString("descripcion", ""));
            intent.putExtra(QuickCaptureActivity.EXTRA_PREFILL_CAT, item.optString("categoria", "Comida"));
            intent.putExtra(QuickCaptureActivity.EXTRA_PREFILL_METHOD, item.optString("metodoPago", "Efectivo"));
            intent.putExtra(QuickCaptureActivity.EXTRA_PENDING_ID, item.optString("id", ""));

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            int notifId = Math.abs(item.optString("id", "1").hashCode() % 100000) + 5000;
            PendingIntent pi = PendingIntent.getActivity(ctx, notifId, intent, flags);

            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, CHANNEL_ID)
                    : new Notification.Builder(ctx);

            b.setSmallIcon(R.mipmap.ic_launcher)
             .setContentTitle(title)
             .setContentText(desc)
             .setAutoCancel(true)
             .setContentIntent(pi);

            nm.notify(notifId, b.build());
        } catch (Exception ignored) {
        }
    }
}
