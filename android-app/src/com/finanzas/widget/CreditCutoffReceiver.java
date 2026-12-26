package com.finanzas.widget;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

/**
 * Motor de notificaciones inteligentes de fecha de corte de tarjetas de crédito:
 * - Evalúa cada tarjeta cuando se acerca su fecha de corte (3 días antes, 1 día antes y el día de corte).
 * - Si la tarjeta YA ESTÁ PAGADA (deuda/saldo pendiente <= $0.50), NO envía notificación y cancela
 *   automáticamente cualquier alerta activa de esa tarjeta.
 * - Funciona en segundo plano mediante AlarmManager inexacto (compatible con Android 6 a Android 15 / targetSdk 35).
 */
public class CreditCutoffReceiver extends BroadcastReceiver {

    public static final String ACTION_CHECK_CUTOFFS = "com.finanzas.widget.ACTION_CHECK_CREDIT_CUTOFFS";
    public static final String EXTRA_OPEN_CREDITOS_TAB = "open_creditos_tab";
    public static final int CUTOFF_WINDOW_DAYS = 3;

    private static final String CHANNEL_ID = "credit_cutoff_alerts";
    private static final String PREFS_CUTOFF = "finanzas_cutoff_alerts_prefs";
    private static final int ALARM_REQ_CODE = 7410;
    private static final int NOTIF_BASE_ID = 8200;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null) return;
        schedulePeriodicChecks(context);
        evaluateAndNotify(context);
    }

    public static void schedulePeriodicChecks(Context ctx) {
        if (ctx == null) return;
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ctx, CreditCutoffReceiver.class);
            i.setAction(ACTION_CHECK_CUTOFFS);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getBroadcast(ctx, ALARM_REQ_CODE, i, flags);

            Calendar first = Calendar.getInstance();
            first.add(Calendar.HOUR_OF_DAY, 6);
            am.setInexactRepeating(
                    AlarmManager.RTC_WAKEUP,
                    first.getTimeInMillis(),
                    AlarmManager.INTERVAL_HALF_DAY,
                    pi);
        } catch (Throwable ignored) {
        }
    }

    public static void evaluateAndNotify(Context ctx) {
        if (ctx == null) return;
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            if (!FinanceStore.isCutoffAlertsEnabled(ctx)) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 33) {
                if (ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
                    return;
                }
            }

            ensureChannel(nm);

            JSONObject state = FinanceStore.getCachedOrDemoJson(ctx);
            if (state == null || state.optBoolean("isDemo", false)) {
                return;
            }
            JSONObject cred = state.optJSONObject("creditos");
            if (cred == null || !cred.optBoolean("disponible", false)) {
                return;
            }
            JSONArray tarjetas = cred.optJSONArray("tarjetas");
            if (tarjetas == null || tarjetas.length() == 0) {
                return;
            }

            SharedPreferences sp = ctx.getSharedPreferences(PREFS_CUTOFF, Context.MODE_PRIVATE);

            for (int i = 0; i < tarjetas.length(); i++) {
                JSONObject card = tarjetas.optJSONObject(i);
                if (card == null) continue;

                String nombre = card.optString("nombre", "").trim();
                if (nombre.isEmpty()) continue;

                int notifId = notifIdForCard(nombre);

                // Determinar si la tarjeta ya está pagada (saldo total y saldo a la fecha en $0)
                double saldoTotal = card.optDouble("saldoTotal", 0);
                double saldoFecha = card.optDouble("saldoFecha", 0);
                double saldoFuturo = card.optDouble("saldoFuturo", 0);
                double pendiente = Math.max(saldoTotal, Math.max(saldoFecha, saldoFuturo));

                if (pendiente <= 0.50) {
                    // La tarjeta YA ESTÁ PAGADA: no enviar notificación y limpiar alerta previa si existía
                    nm.cancel(notifId);
                    continue;
                }

                int diaCorte = extractCutoffDay(card);
                if (diaCorte <= 0) continue;

                CutoffTarget target = computeNextCutoffTarget(diaCorte);
                if (target.daysRemaining < 0 || target.daysRemaining > CUTOFF_WINDOW_DAYS) {
                    continue;
                }

                // Etapas de aviso dentro de la ventana de 3 días: d3 (2-3 días), d1 (1 día antes), d0 (hoy)
                String stage = target.daysRemaining == 0
                        ? "d0"
                        : (target.daysRemaining == 1 ? "d1" : "d3");
                String dedupKey = "sent_" + normalizeKey(nombre) + "_" + target.cutoffIso + "_" + stage;
                if (sp.getBoolean(dedupKey, false)) {
                    continue;
                }

                String title;
                if (target.daysRemaining == 0) {
                    title = "Hoy es fecha de corte · " + nombre;
                } else if (target.daysRemaining == 1) {
                    title = "Mañana es fecha de corte · " + nombre;
                } else {
                    title = "Fecha de corte en " + target.daysRemaining + " días · " + nombre;
                }

                String body = "Saldo actual en tarjeta: " + FinanceStore.formatMxn(pendiente)
                        + " (corte día " + diaCorte + "). Toca para revisar o registrar pago.";

                postCardCutoffNotification(ctx, nm, notifId, title, body);
                sp.edit().putBoolean(dedupKey, true).apply();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void ensureChannel(NotificationManager nm) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "Alertas de corte de tarjetas",
                    NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Avisa cuando se acerca la fecha de corte de una tarjeta con saldo pendiente.");
            nm.createNotificationChannel(ch);
        }
    }

    @SuppressWarnings("deprecation")
    private static void postCardCutoffNotification(Context ctx,
                                                   NotificationManager nm,
                                                   int notifId,
                                                   String title,
                                                   String body) {
        Intent openIntent = new Intent(ctx, MainActivity.class);
        openIntent.putExtra(EXTRA_OPEN_CREDITOS_TAB, true);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent contentPi = PendingIntent.getActivity(ctx, notifId, openIntent, piFlags);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CHANNEL_ID)
                : new Notification.Builder(ctx);

        b.setSmallIcon(R.drawable.ic_norte_card)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(contentPi)
                .setAutoCancel(true);

        if (Build.VERSION.SDK_INT < 26) {
            b.setPriority(Notification.PRIORITY_DEFAULT);
        }

        nm.notify(notifId, b.build());
    }

    private static int extractCutoffDay(JSONObject card) {
        int explicit = card.optInt("diaCorte", 0);
        if (explicit >= 1 && explicit <= 31) {
            return explicit;
        }
        String raw = card.optString("fechaCorte", "").trim();
        if (raw.isEmpty()) return 0;
        // Soporta formatos "Día 15", "15/12/2026", "2026-12-15", "15"
        if (raw.contains("/")) {
            String[] parts = raw.split("/");
            if (parts.length >= 2) {
                try {
                    int d = Integer.parseInt(parts[0].replaceAll("[^0-9]", ""));
                    if (d >= 1 && d <= 31) return d;
                } catch (Exception ignored) {
                }
            }
        }
        if (raw.matches("^\\d{4}-\\d{2}-\\d{2}$")) {
            try {
                int d = Integer.parseInt(raw.substring(8, 10));
                if (d >= 1 && d <= 31) return d;
            } catch (Exception ignored) {
            }
        }
        String digits = raw.replaceAll("[^0-9]", "");
        if (!digits.isEmpty()) {
            try {
                int d = Integer.parseInt(digits);
                if (d >= 1 && d <= 31) return d;
            } catch (Exception ignored) {
            }
        }
        return 0;
    }

    private static class CutoffTarget {
        final int daysRemaining;
        final String cutoffIso;

        CutoffTarget(int daysRemaining, String cutoffIso) {
            this.daysRemaining = daysRemaining;
            this.cutoffIso = cutoffIso;
        }
    }

    private static CutoffTarget computeNextCutoffTarget(int targetDay) {
        Calendar now = Calendar.getInstance();
        now.set(Calendar.HOUR_OF_DAY, 12);
        now.set(Calendar.MINUTE, 0);
        now.set(Calendar.SECOND, 0);
        now.set(Calendar.MILLISECOND, 0);

        Calendar cand = (Calendar) now.clone();
        int maxThisMonth = cand.getActualMaximum(Calendar.DAY_OF_MONTH);
        cand.set(Calendar.DAY_OF_MONTH, Math.min(targetDay, maxThisMonth));

        if (cand.getTimeInMillis() < now.getTimeInMillis()) {
            cand.set(Calendar.DAY_OF_MONTH, 1);
            cand.add(Calendar.MONTH, 1);
            int maxNextMonth = cand.getActualMaximum(Calendar.DAY_OF_MONTH);
            cand.set(Calendar.DAY_OF_MONTH, Math.min(targetDay, maxNextMonth));
        }

        int diffDays = (int) Math.round((cand.getTimeInMillis() - now.getTimeInMillis()) / 86400000.0);
        String iso = String.format(Locale.US, "%04d-%02d-%02d",
                cand.get(Calendar.YEAR),
                cand.get(Calendar.MONTH) + 1,
                cand.get(Calendar.DAY_OF_MONTH));
        return new CutoffTarget(diffDays, iso);
    }

    private static String normalizeKey(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", "_");
    }

    private static int notifIdForCard(String cardName) {
        return NOTIF_BASE_ID + (Math.abs(normalizeKey(cardName).hashCode()) % 5000);
    }
}
