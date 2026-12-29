package com.finanzas.widget;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class FinanceStore {

    public static final String DEFAULT_CLOUD_URL = "https://mis-finanzas-931340445349.us-east1.run.app";

    private static final String PREFS_NAME = "finanzas_widget_prefs";
    private static final String KEY_SCRIPT_URL = "script_url";
    private static final String KEY_API_TOKEN = "api_token";
    private static final String KEY_SELECTED_SHEET = "selected_sheet";
    private static final String KEY_CACHED_JSON = "cached_json";
    private static final String KEY_PENDING_DETECTIONS = "pending_detections_json";
    private static final String KEY_THEME_MODE = "theme_mode";
    private static final String KEY_HIDE_BALANCE = "hide_balance";
    private static final String KEY_SAVINGS_GOALS = "savings_goals_json";
    private static final String KEY_CREDIT_OVERLAYS = "credit_local_overlays_json";

    // Multi-user Cloud Session & Security Preferences (v2.0.0)
    private static final String KEY_CLOUD_UID = "cloud_uid";
    private static final String KEY_CLOUD_EMAIL = "cloud_email";
    private static final String KEY_CLOUD_NAME = "cloud_name";
    private static final String KEY_CLOUD_ID_TOKEN = "cloud_id_token";
    private static final String KEY_CLOUD_REFRESH_TOKEN = "cloud_refresh_token";
    private static final String KEY_CLOUD_TOKEN_EXPIRES_AT = "cloud_token_expires_at";
    private static final String KEY_CLOUD_API_KEY = "cloud_api_key";
    private static final String KEY_CLOUD_PORTAL_URL = "cloud_portal_url";
    private static final String KEY_AUTH_NONCE = "cloud_auth_nonce";
    private static final String KEY_OFFLINE_OUTBOX = "offline_outbox_json";
    private static final String KEY_APP_LOCK_ENABLED = "security_app_lock_enabled";
    private static final String KEY_HIDE_RECENTS_ENABLED = "security_hide_recents_enabled";
    private static final String KEY_EMAIL_ALERTS_ENABLED = "notif_email_alerts_enabled";
    private static final String KEY_RECENT_CONFIRMED_MOVS = "recent_confirmed_movs_json";

    private static final int MAX_OFFLINE_OUTBOX = 30;
    private static final long CROSS_CHANNEL_WINDOW_MS = 30L * 60L * 1000L; // 30 minutos

    private static class HttpStatusException extends Exception {
        final int statusCode;
        final String responseBody;

        HttpStatusException(int statusCode, String responseBody, String message) {
            super(message);
            this.statusCode = statusCode;
            this.responseBody = responseBody;
        }
    }

    public static String getThemeMode(Context ctx) {
        String mode = prefs(ctx).getString(KEY_THEME_MODE, "dark");
        if ("light".equals(mode) || "system".equals(mode) || "dark".equals(mode)) {
            return mode;
        }
        return "dark";
    }

    public static void setThemeMode(Context ctx, String mode) {
        String safe = ("light".equals(mode) || "system".equals(mode)) ? mode : "dark";
        prefs(ctx).edit().putString(KEY_THEME_MODE, safe).apply();
    }

    public static boolean isBalanceHidden(Context ctx) {
        return prefs(ctx).getBoolean(KEY_HIDE_BALANCE, false);
    }

    public static void setBalanceHidden(Context ctx, boolean hidden) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_BALANCE, hidden).apply();
    }

    public static boolean isAppLockEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_APP_LOCK_ENABLED, false);
    }

    public static void setAppLockEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).apply();
    }

    public static boolean isHideRecentsEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_HIDE_RECENTS_ENABLED, true);
    }

    public static void setHideRecentsEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_HIDE_RECENTS_ENABLED, enabled).apply();
    }

    public static boolean isCutoffAlertsEnabled(Context ctx) {
        return prefs(ctx).getBoolean("credit_cutoff_alerts_enabled", true);
    }

    public static void setCutoffAlertsEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean("credit_cutoff_alerts_enabled", enabled).apply();
        if (enabled) {
            CreditCutoffReceiver.schedulePeriodicChecks(ctx);
            CreditCutoffReceiver.evaluateAndNotify(ctx);
        }
    }

    public static boolean isEmailAlertsEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_EMAIL_ALERTS_ENABLED, true);
    }

    public static synchronized void setEmailAlertsEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_EMAIL_ALERTS_ENABLED, enabled).apply();
        if (!enabled) {
            JSONArray existing = getPendingDetections(ctx);
            JSONArray filtered = new JSONArray();
            boolean changed = false;
            for (int i = 0; i < existing.length(); i++) {
                JSONObject e = existing.optJSONObject(i);
                if (e == null) continue;
                String ch = e.optString("sourceChannel", "");
                String pkg = e.optString("pkg", "");
                if (BankNotificationParser.CHANNEL_EMAIL.equals(ch) || BankNotificationParser.isEmailApp(pkg)) {
                    changed = true;
                } else {
                    filtered.put(e);
                }
            }
            if (changed) {
                prefs(ctx).edit().putString(KEY_PENDING_DETECTIONS, SecureVault.encrypt(filtered.toString())).apply();
                FinanzasWidgetProvider.updateAllWidgetsFromCache(ctx);
            }
        }
    }

    // --- Cloud Multi-User Session Management ---

    public static synchronized void savePendingAuthNonce(Context ctx, String nonce) {
        prefs(ctx).edit().putString(KEY_AUTH_NONCE, nonce == null ? "" : nonce.trim()).apply();
    }

    public static synchronized String getPendingAuthNonce(Context ctx) {
        return prefs(ctx).getString(KEY_AUTH_NONCE, "");
    }

    public static synchronized void saveCloudSession(Context ctx,
                                                     String uid,
                                                     String email,
                                                     String name,
                                                     String idToken,
                                                     String refreshToken,
                                                     String portalUrl) {
        String cleanUid = uid == null ? "" : uid.trim();
        String cleanEmail = email == null ? "" : email.trim();
        String cleanName = name == null ? "" : name.trim();
        String cleanIdToken = idToken == null ? "" : idToken.trim();
        String cleanRefresh = refreshToken == null ? "" : refreshToken.trim();
        String cleanPortal = (portalUrl == null || portalUrl.trim().isEmpty())
                ? DEFAULT_CLOUD_URL
                : normalizePortalBaseUrl(portalUrl);

        String prevUid = prefs(ctx).getString(KEY_CLOUD_UID, "");
        boolean switchingAccount = prevUid == null || !prevUid.equals(cleanUid);

        long expiresAt = extractJwtExpiryMs(cleanIdToken);
        if (expiresAt <= 0L) {
            expiresAt = System.currentTimeMillis() + 55L * 60L * 1000L;
        }

        SharedPreferences.Editor ed = prefs(ctx).edit();
        if (switchingAccount) {
            ed.remove(KEY_CACHED_JSON);
            ed.remove(KEY_OFFLINE_OUTBOX);
            ed.remove(KEY_CREDIT_OVERLAYS);
            ed.putString(KEY_SELECTED_SHEET, "auto");
        }
        ed.putString(KEY_CLOUD_UID, cleanUid);
        ed.putString(KEY_CLOUD_EMAIL, cleanEmail);
        ed.putString(KEY_CLOUD_NAME, cleanName);
        ed.putString(KEY_CLOUD_ID_TOKEN, SecureVault.encrypt(cleanIdToken));
        if (!cleanRefresh.isEmpty()) {
            ed.putString(KEY_CLOUD_REFRESH_TOKEN, SecureVault.encrypt(cleanRefresh));
        }
        ed.putLong(KEY_CLOUD_TOKEN_EXPIRES_AT, expiresAt);
        ed.remove(KEY_CLOUD_API_KEY);
        ed.putString(KEY_CLOUD_PORTAL_URL, cleanPortal);
        ed.remove(KEY_AUTH_NONCE);
        ed.apply();
    }

    public static boolean hasCloudSession(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        String uid = sp.getString(KEY_CLOUD_UID, "");
        String idEnc = sp.getString(KEY_CLOUD_ID_TOKEN, "");
        String refEnc = sp.getString(KEY_CLOUD_REFRESH_TOKEN, "");
        return (uid != null && !uid.isEmpty())
                || (idEnc != null && !idEnc.isEmpty())
                || (refEnc != null && !refEnc.isEmpty());
    }

    public static String getCloudUserUid(Context ctx) {
        return prefs(ctx).getString(KEY_CLOUD_UID, "");
    }

    public static String getCloudUserEmail(Context ctx) {
        return prefs(ctx).getString(KEY_CLOUD_EMAIL, "");
    }

    public static String getCloudUserName(Context ctx) {
        return prefs(ctx).getString(KEY_CLOUD_NAME, "");
    }

    public static String getCloudPortalUrl(Context ctx) {
        String stored = prefs(ctx).getString(KEY_CLOUD_PORTAL_URL, "");
        if (stored == null || stored.trim().isEmpty()) {
            return DEFAULT_CLOUD_URL;
        }
        return normalizePortalBaseUrl(stored);
    }

    private static String normalizePortalBaseUrl(String raw) {
        String u = normalizeUrl(raw);
        while (u.endsWith("/")) {
            u = u.substring(0, u.length() - 1);
        }
        return u.isEmpty() ? DEFAULT_CLOUD_URL : u;
    }

    public static synchronized void signOutCloud(Context ctx) {
        prefs(ctx).edit()
                .remove(KEY_CLOUD_UID)
                .remove(KEY_CLOUD_EMAIL)
                .remove(KEY_CLOUD_NAME)
                .remove(KEY_CLOUD_ID_TOKEN)
                .remove(KEY_CLOUD_REFRESH_TOKEN)
                .remove(KEY_CLOUD_TOKEN_EXPIRES_AT)
                .remove(KEY_CLOUD_API_KEY)
                .remove(KEY_CLOUD_PORTAL_URL)
                .remove(KEY_AUTH_NONCE)
                .remove(KEY_CACHED_JSON)
                .remove(KEY_OFFLINE_OUTBOX)
                .remove(KEY_CREDIT_OVERLAYS)
                .remove(KEY_SAVINGS_GOALS)
                .putString(KEY_SELECTED_SHEET, "auto")
                .apply();
        FinanzasWidgetProvider.updateAllWidgetsFromCache(ctx);
    }

    private static long extractJwtExpiryMs(String jwt) {
        if (jwt == null || jwt.isEmpty()) return 0L;
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) return 0L;
            byte[] decoded = Base64.decode(parts[1], Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            JSONObject payload = new JSONObject(new String(decoded, StandardCharsets.UTF_8));
            long expSec = payload.optLong("exp", 0L);
            return expSec > 0L ? (expSec * 1000L) : 0L;
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    public static synchronized String getValidCloudIdToken(Context ctx) throws Exception {
        SharedPreferences sp = prefs(ctx);
        String idToken = SecureVault.decrypt(sp.getString(KEY_CLOUD_ID_TOKEN, ""));
        long expiresAt = sp.getLong(KEY_CLOUD_TOKEN_EXPIRES_AT, 0L);
        long now = System.currentTimeMillis();
        if (!idToken.isEmpty() && (expiresAt - now) > 5L * 60L * 1000L) {
            return idToken;
        }
        String refreshToken = SecureVault.decrypt(sp.getString(KEY_CLOUD_REFRESH_TOKEN, ""));
        if (refreshToken.isEmpty()) {
            if (!idToken.isEmpty()) return idToken;
            throw new Exception("Sesión no disponible. Inicia sesión con Google.");
        }
        return refreshCloudIdToken(ctx);
    }

    public static synchronized String refreshCloudIdToken(Context ctx) throws Exception {
        SharedPreferences sp = prefs(ctx);
        String refreshToken = SecureVault.decrypt(sp.getString(KEY_CLOUD_REFRESH_TOKEN, ""));
        if (refreshToken.isEmpty()) {
            throw new Exception("Tu sesión expiró. Vuelve a iniciar sesión con Google.");
        }

        String endpoint = getCloudPortalUrl(ctx) + "/api/auth/refresh";
        JSONObject reqJson = new JSONObject();
        reqJson.put("refreshToken", refreshToken);

        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        conn.setRequestProperty("Accept", "application/json");

        byte[] outBytes = reqJson.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(outBytes);
        }

        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
        String respBody = readStream(is);
        conn.disconnect();

        if (code < 200 || code >= 300) {
            throw new HttpStatusException(code, respBody,
                    "No se pudo renovar tu sesión (" + code + "). Vuelve a iniciar sesión con Google.");
        }

        JSONObject json = new JSONObject(respBody);
        String newIdToken = json.optString("id_token", "").trim();
        String newRefresh = json.optString("refresh_token", refreshToken).trim();
        long expiresInSec = 3600L;
        try {
            expiresInSec = Long.parseLong(json.optString("expires_in", "3600"));
        } catch (NumberFormatException ignored) {
        }
        if (newIdToken.isEmpty()) {
            throw new Exception("Respuesta inválida al renovar sesión.");
        }

        long newExpiresAt = System.currentTimeMillis() + (expiresInSec * 1000L);
        SharedPreferences.Editor ed = sp.edit();
        ed.putString(KEY_CLOUD_ID_TOKEN, SecureVault.encrypt(newIdToken));
        if (!newRefresh.isEmpty()) {
            ed.putString(KEY_CLOUD_REFRESH_TOKEN, SecureVault.encrypt(newRefresh));
        }
        ed.putLong(KEY_CLOUD_TOKEN_EXPIRES_AT, newExpiresAt);
        String userId = json.optString("user_id", "").trim();
        if (!userId.isEmpty() && sp.getString(KEY_CLOUD_UID, "").isEmpty()) {
            ed.putString(KEY_CLOUD_UID, userId);
        }
        ed.apply();
        return newIdToken;
    }

    // --- Offline Outbox Queue (Encrypted) ---

    private static synchronized JSONArray getOfflineOutbox(Context ctx) {
        String raw = SecureVault.decrypt(prefs(ctx).getString(KEY_OFFLINE_OUTBOX, ""));
        if (raw == null || raw.isEmpty()) return new JSONArray();
        try {
            return new JSONArray(raw);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static synchronized void saveOfflineOutbox(Context ctx, JSONArray arr) {
        if (arr == null || arr.length() == 0) {
            prefs(ctx).edit().remove(KEY_OFFLINE_OUTBOX).apply();
        } else {
            prefs(ctx).edit().putString(KEY_OFFLINE_OUTBOX, SecureVault.encrypt(arr.toString())).apply();
        }
    }

    public static synchronized int getOfflineOutboxCount(Context ctx) {
        return getOfflineOutbox(ctx).length();
    }

    private static synchronized void enqueueOfflineAction(Context ctx, JSONObject payload) {
        if (payload == null) return;
        String action = payload.optString("action", "");
        if ("summary".equals(action)) return;
        try {
            JSONObject copy = new JSONObject(payload.toString());
            copy.remove("rawTitle");
            copy.remove("rawText");

            JSONArray existing = getOfflineOutbox(ctx);
            JSONArray next = new JSONArray();
            int start = Math.max(0, existing.length() - (MAX_OFFLINE_OUTBOX - 1));
            for (int i = start; i < existing.length(); i++) {
                JSONObject item = existing.optJSONObject(i);
                if (item != null) next.put(item);
            }
            next.put(copy);
            saveOfflineOutbox(ctx, next);
        } catch (JSONException ignored) {
        }
    }

    public static synchronized void flushOfflineOutbox(Context ctx) {
        if (!hasCloudSession(ctx)) return;
        JSONArray queue = getOfflineOutbox(ctx);
        if (queue.length() == 0) return;

        int idx = 0;
        while (idx < queue.length()) {
            JSONObject item = queue.optJSONObject(idx);
            if (item == null) {
                idx++;
                continue;
            }
            item.remove("rawTitle");
            item.remove("rawText");
            try {
                executeCloudJson(ctx, "POST", "/api/action", item.toString());
                idx++;
            } catch (IOException netErr) {
                // Still offline; preserve remaining items starting from idx
                break;
            } catch (HttpStatusException httpErr) {
                if (httpErr.statusCode >= 500) {
                    // Server temporary error: retry later
                    break;
                }
                // 4xx validation error: drop malformed item so queue isn't stuck
                idx++;
            } catch (Exception other) {
                break;
            }
        }

        if (idx >= queue.length()) {
            saveOfflineOutbox(ctx, null);
        } else if (idx > 0) {
            JSONArray remaining = new JSONArray();
            for (int i = idx; i < queue.length(); i++) {
                remaining.put(queue.opt(i));
            }
            saveOfflineOutbox(ctx, remaining);
        }
    }

    // --- Savings Goals & Pending Bank Notification Detections ---

    public static JSONArray getSavingsGoals(Context ctx) {
        String stored = prefs(ctx).getString(KEY_SAVINGS_GOALS, null);
        String raw = SecureVault.decrypt(stored);
        if (raw != null && !raw.isEmpty()) {
            try {
                return new JSONArray(raw);
            } catch (JSONException ignored) {
            }
        }
        JSONArray defaults = new JSONArray();
        try {
            defaults.put(new JSONObject()
                    .put("id", "goal-emergencia")
                    .put("nombre", "Fondo de emergencia")
                    .put("actual", 0)
                    .put("meta", hasCloudSession(ctx) ? 30000 : 50000)
                    .put("nota", "Respaldo de liquidez"));
        } catch (JSONException ignored) {
        }
        return defaults;
    }

    public static void saveSavingsGoals(Context ctx, JSONArray goals) {
        if (goals == null) goals = new JSONArray();
        prefs(ctx).edit().putString(KEY_SAVINGS_GOALS, SecureVault.encrypt(goals.toString())).apply();
    }

    private static synchronized JSONArray readRawPendingDetections(Context ctx) {
        String stored = prefs(ctx).getString(KEY_PENDING_DETECTIONS, "[]");
        String raw = SecureVault.decrypt(stored);
        try {
            return new JSONArray(raw.isEmpty() ? "[]" : raw);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    /**
     * Registra temporalmente (30 min) un monto recién confirmado o descartado por el usuario
     * para evitar que un correo bancario tardío (ej. Gmail llegando minutos después de que
     * el usuario ya guardó la alerta de Banorte Móvil) vuelva a disparar una alerta duplicada.
     */
    public static synchronized void recordRecentHandledAmount(Context ctx, double monto, String bankBrand) {
        if (monto <= 0) return;
        long now = System.currentTimeMillis();
        String stored = prefs(ctx).getString(KEY_RECENT_CONFIRMED_MOVS, "[]");
        String raw = SecureVault.decrypt(stored);
        JSONArray current;
        try {
            current = new JSONArray(raw.isEmpty() ? "[]" : raw);
        } catch (JSONException e) {
            current = new JSONArray();
        }
        JSONArray next = new JSONArray();
        try {
            JSONObject entry = new JSONObject();
            entry.put("monto", Math.round(monto * 100.0) / 100.0);
            entry.put("bankBrand", bankBrand == null ? "" : bankBrand);
            entry.put("at", now);
            next.put(entry);
        } catch (JSONException ignored) {
        }
        for (int i = 0; i < current.length() && next.length() < 25; i++) {
            JSONObject e = current.optJSONObject(i);
            if (e != null && Math.abs(now - e.optLong("at", 0)) <= CROSS_CHANNEL_WINDOW_MS) {
                next.put(e);
            }
        }
        prefs(ctx).edit().putString(KEY_RECENT_CONFIRMED_MOVS, SecureVault.encrypt(next.toString())).apply();
    }

    private static synchronized boolean wasRecentlyHandledForSecondaryChannel(Context ctx, double monto, String bankBrand, long now) {
        if (monto <= 0) return false;
        String stored = prefs(ctx).getString(KEY_RECENT_CONFIRMED_MOVS, "[]");
        String raw = SecureVault.decrypt(stored);
        try {
            JSONArray arr = new JSONArray(raw.isEmpty() ? "[]" : raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject e = arr.optJSONObject(i);
                if (e == null) continue;
                long at = e.optLong("at", 0);
                if (Math.abs(now - at) > CROSS_CHANNEL_WINDOW_MS) continue;
                double m = e.optDouble("monto", 0);
                if (Math.abs(m - monto) < 0.009) {
                    String prevBrand = e.optString("bankBrand", "");
                    if (prevBrand.isEmpty() || bankBrand == null || bankBrand.isEmpty() || prevBrand.equals(bankBrand)) {
                        return true;
                    }
                }
            }
        } catch (JSONException ignored) {
        }
        return false;
    }

    private static void enrichLegacyPendingItem(JSONObject item) {
        if (item == null) return;
        String pkg = item.optString("pkg", "");
        String rawFull = (item.optString("rawTitle", "") + " " + item.optString("rawText", "")).trim();
        String normFull = BankNotificationParser.normalizeText(rawFull);
        boolean wasLegacy = !item.has("txFingerprint");

        try {
            String channel = item.optString("sourceChannel", "");
            if (channel.isEmpty()) {
                channel = BankNotificationParser.resolveSourceChannel(pkg);
                item.put("sourceChannel", channel);
            }
            String brand = item.optString("bankBrand", "");
            if (brand.isEmpty()) {
                brand = BankNotificationParser.detectBankBrand(pkg, normFull);
                item.put("bankBrand", brand);
            }
            if (!item.has("cardLast4")) {
                item.put("cardLast4", BankNotificationParser.extractCardLast4(normFull));
            }
            double amt = Math.round(item.optDouble("monto", 0) * 100.0) / 100.0;
            if (!item.has("txFingerprint") && amt > 0) {
                item.put("txFingerprint", (brand.isEmpty() ? "bank" : brand) + "|" + String.format(Locale.US, "%.2f", amt));
            }
            // Re-clasificar ítems heredados con el nuevo motor semántico (corrige falsos "ingreso" por "cuenta de depósito/abono")
            if (wasLegacy && !rawFull.isEmpty()) {
                String fixedTipo = BankNotificationParser.classifyMovementDirection(rawFull);
                if (fixedTipo != null && !fixedTipo.equalsIgnoreCase(item.optString("tipo", ""))) {
                    item.put("tipo", fixedTipo);
                    if ("gasto".equals(fixedTipo) && "Ingreso".equalsIgnoreCase(item.optString("categoria", ""))) {
                        item.put("categoria", "Comida");
                    } else if ("ingreso".equals(fixedTipo)) {
                        item.put("categoria", "Ingreso");
                    }
                }
            }
        } catch (JSONException ignored) {
        }
    }

    /**
     * Determina si dos detecciones representan el mismo movimiento financiero
     * (por ejemplo, push de Banorte Móvil + correo de Alertas Banorte en Gmail).
     */
    private static boolean isSameCrossChannelMovement(JSONObject a, JSONObject b) {
        if (a == null || b == null) return false;
        long atA = a.optLong("detectedAt", 0);
        long atB = b.optLong("detectedAt", 0);
        long diffMs = Math.abs(atA - atB);

        String dedupA = a.optString("dedupKey", "");
        String dedupB = b.optString("dedupKey", "");
        if (!dedupA.isEmpty() && dedupA.equals(dedupB) && diffMs < 300000L) {
            return true;
        }

        if (diffMs > CROSS_CHANNEL_WINDOW_MS) {
            return false;
        }

        double montoA = a.optDouble("monto", 0);
        double montoB = b.optDouble("monto", 0);
        if (montoA <= 0 || Math.abs(montoA - montoB) >= 0.009) {
            return false;
        }

        String chA = a.optString("sourceChannel", BankNotificationParser.resolveSourceChannel(a.optString("pkg", "")));
        String chB = b.optString("sourceChannel", BankNotificationParser.resolveSourceChannel(b.optString("pkg", "")));
        String brandA = a.optString("bankBrand", "");
        String brandB = b.optString("bankBrand", "");

        // Si ambos especifican bancos distintos (ej. Banorte vs BBVA), NO fusionar
        if (!brandA.isEmpty() && !brandB.isEmpty() && !brandA.equals(brandB)) {
            return false;
        }

        // Caso 1: Canales distintos (App Bancaria <-> Correo / Otra app) con el mismo monto y banco compatible
        if (!chA.equals(chB)) {
            return true;
        }

        // Caso 2: Dos correos del mismo banco y mismo monto dentro de 15 minutos (ej. Gmail + Outlook o aviso + comprobante)
        if (BankNotificationParser.CHANNEL_EMAIL.equals(chA) && diffMs <= 900000L) {
            return true;
        }

        return false;
    }

    private static JSONObject pickAuthoritativeMovement(JSONObject existing, JSONObject incoming) {
        String chExisting = existing.optString("sourceChannel", "");
        String chIncoming = incoming.optString("sourceChannel", "");
        boolean existingIsBank = BankNotificationParser.CHANNEL_BANK_APP.equals(chExisting);
        boolean incomingIsBank = BankNotificationParser.CHANNEL_BANK_APP.equals(chIncoming);

        if (incomingIsBank && !existingIsBank) {
            // La App Bancaria nativa reemplaza al correo conservando el ID pendiente
            try {
                JSONObject merged = new JSONObject(incoming.toString());
                String prevId = existing.optString("id", "");
                if (!prevId.isEmpty()) merged.put("id", prevId);
                if (merged.optString("cardLast4", "").isEmpty() && !existing.optString("cardLast4", "").isEmpty()) {
                    merged.put("cardLast4", existing.optString("cardLast4", ""));
                }
                if (merged.optString("tarjetaAbono", "").isEmpty() && !existing.optString("tarjetaAbono", "").isEmpty()) {
                    merged.put("tarjetaAbono", existing.optString("tarjetaAbono", ""));
                }
                merged.put("mergedCrossChannel", true);
                return merged;
            } catch (JSONException e) {
                return incoming;
            }
        }

        // Conservar existente (ya es bank_app o llegó primero en el mismo nivel) y enriquecer metadatos faltantes
        try {
            if (existing.optString("cardLast4", "").isEmpty() && !incoming.optString("cardLast4", "").isEmpty()) {
                existing.put("cardLast4", incoming.optString("cardLast4", ""));
            }
            if (existing.optString("tarjetaAbono", "").isEmpty() && !incoming.optString("tarjetaAbono", "").isEmpty()) {
                existing.put("tarjetaAbono", incoming.optString("tarjetaAbono", ""));
            }
            if (!existingChannelEquals(chExisting, chIncoming)) {
                existing.put("mergedCrossChannel", true);
            }
        } catch (JSONException ignored) {
        }
        return existing;
    }

    private static boolean existingChannelEquals(String a, String b) {
        return a != null && a.equals(b);
    }

    /**
     * Limpia, re-clasifica y fusiona duplicados cruzados (App Bancaria + Correo) ya existentes en la cola.
     */
    public static synchronized JSONArray deduplicatePendingDetections(Context ctx) {
        JSONArray rawArr = readRawPendingDetections(ctx);
        if (rawArr.length() == 0) return rawArr;

        boolean emailAllowed = isEmailAlertsEnabled(ctx);
        java.util.List<JSONObject> mergedList = new java.util.ArrayList<>();
        boolean changed = false;

        for (int i = 0; i < rawArr.length(); i++) {
            JSONObject item = rawArr.optJSONObject(i);
            if (item == null) continue;
            String beforeStr = item.toString();
            enrichLegacyPendingItem(item);
            if (!beforeStr.equals(item.toString())) {
                changed = true;
            }

            String ch = item.optString("sourceChannel", "");
            if (!emailAllowed && BankNotificationParser.CHANNEL_EMAIL.equals(ch)) {
                changed = true;
                continue;
            }

            int matchIdx = -1;
            for (int j = 0; j < mergedList.size(); j++) {
                if (isSameCrossChannelMovement(mergedList.get(j), item)) {
                    matchIdx = j;
                    break;
                }
            }
            if (matchIdx >= 0) {
                JSONObject winner = pickAuthoritativeMovement(mergedList.get(matchIdx), item);
                mergedList.set(matchIdx, winner);
                changed = true;
            } else {
                mergedList.add(item);
            }
        }

        JSONArray out = new JSONArray();
        for (int i = 0; i < mergedList.size() && i < 25; i++) {
            out.put(mergedList.get(i));
        }
        if (changed) {
            prefs(ctx).edit().putString(KEY_PENDING_DETECTIONS, SecureVault.encrypt(out.toString())).apply();
            FinanzasWidgetProvider.updateAllWidgetsFromCache(ctx);
        }
        return out;
    }

    public static synchronized JSONArray getPendingDetections(Context ctx) {
        return deduplicatePendingDetections(ctx);
    }

    public static synchronized boolean addPendingDetection(Context ctx, JSONObject item) {
        if (item == null) return false;
        enrichLegacyPendingItem(item);

        String incomingChannel = item.optString("sourceChannel", "");
        if (BankNotificationParser.CHANNEL_EMAIL.equals(incomingChannel) && !isEmailAlertsEnabled(ctx)) {
            return false;
        }

        long now = System.currentTimeMillis();
        double incomingMonto = item.optDouble("monto", 0);
        String incomingBrand = item.optString("bankBrand", "");

        // Si es un correo/canal secundario pero el usuario ya confirmó o descartó ese mismo monto hace < 30 min, ignorar
        if (!BankNotificationParser.CHANNEL_BANK_APP.equals(incomingChannel)
                && wasRecentlyHandledForSecondaryChannel(ctx, incomingMonto, incomingBrand, now)) {
            return false;
        }

        JSONArray existing = deduplicatePendingDetections(ctx);

        // Coordinación anti-duplicados (mismo canal o cruzado App Bancaria <-> Correo)
        for (int i = 0; i < existing.length(); i++) {
            JSONObject e = existing.optJSONObject(i);
            if (e == null) continue;
            if (isSameCrossChannelMovement(e, item)) {
                JSONObject winner = pickAuthoritativeMovement(e, item);
                try {
                    existing.put(i, winner);
                } catch (JSONException ignored) {
                }
                prefs(ctx).edit().putString(KEY_PENDING_DETECTIONS, SecureVault.encrypt(existing.toString())).apply();
                FinanzasWidgetProvider.updateAllWidgetsFromCache(ctx);
                return false; // Fusionado en el registro existente: no duplicar ni lanzar segunda notificación
            }
        }

        JSONArray next = new JSONArray();
        next.put(item);
        for (int i = 0; i < existing.length() && i < 24; i++) {
            next.put(existing.opt(i));
        }
        prefs(ctx).edit().putString(KEY_PENDING_DETECTIONS, SecureVault.encrypt(next.toString())).apply();
        FinanzasWidgetProvider.updateAllWidgetsFromCache(ctx);
        return true;
    }

    public static synchronized void removePendingDetection(Context ctx, String id) {
        if (id == null || id.isEmpty()) return;
        JSONArray existing = readRawPendingDetections(ctx);
        JSONArray next = new JSONArray();
        for (int i = 0; i < existing.length(); i++) {
            JSONObject e = existing.optJSONObject(i);
            if (e != null) {
                if (id.equals(e.optString("id", ""))) {
                    recordRecentHandledAmount(ctx, e.optDouble("monto", 0), e.optString("bankBrand", ""));
                } else {
                    next.put(e);
                }
            }
        }
        prefs(ctx).edit().putString(KEY_PENDING_DETECTIONS, SecureVault.encrypt(next.toString())).apply();
        FinanzasWidgetProvider.updateAllWidgetsFromCache(ctx);
    }

    public static synchronized void clearPendingDetections(Context ctx) {
        JSONArray existing = readRawPendingDetections(ctx);
        for (int i = 0; i < existing.length(); i++) {
            JSONObject e = existing.optJSONObject(i);
            if (e != null) {
                recordRecentHandledAmount(ctx, e.optDouble("monto", 0), e.optString("bankBrand", ""));
            }
        }
        prefs(ctx).edit().putString(KEY_PENDING_DETECTIONS, SecureVault.encrypt("[]")).apply();
        FinanzasWidgetProvider.updateAllWidgetsFromCache(ctx);
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String normalizeUrl(String raw) {
        if (raw == null) return "";
        return raw.replace("\n", "").replace("\r", "").replace(" ", "").trim();
    }

    public static String getScriptUrl(Context ctx) {
        return normalizeUrl(prefs(ctx).getString(KEY_SCRIPT_URL, ""));
    }

    public static String getApiToken(Context ctx) {
        String stored = prefs(ctx).getString(KEY_API_TOKEN, "");
        return SecureVault.decrypt(stored).trim();
    }

    public static String getSelectedSheet(Context ctx) {
        return prefs(ctx).getString(KEY_SELECTED_SHEET, "auto");
    }

    public static void saveConfig(Context ctx, String url, String token, String sheet) {
        SharedPreferences.Editor ed = prefs(ctx).edit();
        ed.putString(KEY_SCRIPT_URL, normalizeUrl(url));
        String cleanToken = token == null ? "" : token.trim();
        ed.putString(KEY_API_TOKEN, cleanToken.isEmpty() ? "" : SecureVault.encrypt(cleanToken));
        if (sheet != null && !sheet.isEmpty()) {
            ed.putString(KEY_SELECTED_SHEET, sheet);
        }
        ed.apply();
    }

    public static void setSelectedSheet(Context ctx, String sheet) {
        prefs(ctx).edit().putString(KEY_SELECTED_SHEET, sheet == null ? "auto" : sheet).apply();
    }

    public static boolean isConfigured(Context ctx) {
        if (hasCloudSession(ctx)) {
            return true;
        }
        String url = getScriptUrl(ctx);
        return url.startsWith("https://") || url.startsWith("http://");
    }

    public static String validateScriptUrl(String rawUrl) {
        String url = normalizeUrl(rawUrl);
        if (url.isEmpty()) return null; // empty = demo / cloud mode
        if (url.contains("docs.google.com/spreadsheets")) {
            return "Pegaste el enlace de tu hoja de cálculo, no la URL del Apps Script. Ve a Extensiones → Apps Script → Implementar → Nueva implementación y copia la URL que termina en /exec.";
        }
        if (url.endsWith("/dev") || url.contains("/dev?")) {
            return "Tu URL termina en /dev (modo prueba). Debes usar 'Implementar → Nueva implementación → Aplicación web' y copiar la URL que termina en /exec.";
        }
        if (url.endsWith("/edit") || url.contains("/edit?") || url.contains("/projects/")) {
            return "Pegaste la URL del editor (/edit). Debes hacer clic en 'Implementar → Nueva implementación → Aplicación web' y copiar la URL que termina en /exec.";
        }
        if (!url.startsWith("https://")) {
            return "La URL debe comenzar con https://script.google.com/... y terminar en /exec.";
        }
        return null;
    }

    public static void saveCachedJson(Context ctx, JSONObject json) {
        if (json != null) {
            prefs(ctx).edit().putString(KEY_CACHED_JSON, SecureVault.encrypt(json.toString())).apply();
            CreditCutoffReceiver.evaluateAndNotify(ctx);
        }
    }

    public static JSONObject getCachedOrDemoJson(Context ctx) {
        String stored = prefs(ctx).getString(KEY_CACHED_JSON, null);
        String raw = SecureVault.decrypt(stored);
        if (raw != null && !raw.isEmpty()) {
            try {
                return new JSONObject(raw);
            } catch (JSONException ignored) {
            }
        }
        if (hasCloudSession(ctx)) {
            return buildEmptyCloudPlaceholderJson(ctx);
        }
        return buildDefaultDemoJson();
    }

    public static String formatMxn(double value) {
        NumberFormat nf = NumberFormat.getCurrencyInstance(new Locale("es", "MX"));
        return nf.format(value);
    }

    public static String todayIso() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public static String nowShortTime() {
        return new SimpleDateFormat("dd/MM HH:mm", Locale.US).format(new Date());
    }

    /**
     * Checks /api/app-version on the Cloud Run portal for OTA APK updates.
     */
    public static JSONObject checkAppUpdate(Context ctx) throws Exception {
        String portal = getCloudPortalUrl(ctx);
        String fullUrl = portal + "/api/app-version";
        HttpURLConnection conn = (HttpURLConnection) new URL(fullUrl).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("Accept", "application/json");

        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
        String body = readStream(is);
        conn.disconnect();

        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + " al consultar versión.");
        }
        return new JSONObject(body);
    }

    /**
     * Executes an authenticated JSON request against the Cloud Run multi-user backend,
     * automatically refreshing the Firebase ID token once on HTTP 401.
     */
    private static JSONObject executeCloudJson(Context ctx, String method, String pathWithQuery, String jsonBody) throws Exception {
        String baseUrl = getCloudPortalUrl(ctx);
        String token = getValidCloudIdToken(ctx);
        try {
            String resp = executeBearerHttp(baseUrl + pathWithQuery, method, token, jsonBody);
            return new JSONObject(resp);
        } catch (HttpStatusException e) {
            if (e.statusCode == 401) {
                String freshToken = refreshCloudIdToken(ctx);
                String resp = executeBearerHttp(baseUrl + pathWithQuery, method, freshToken, jsonBody);
                return new JSONObject(resp);
            }
            throw e;
        }
    }

    private static String executeBearerHttp(String urlStr, String method, String bearerToken, String jsonBody) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setInstanceFollowRedirects(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestMethod(method);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + bearerToken);

        if ("POST".equals(method) && jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bytes);
            }
        }

        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
        String body = readStream(is);
        conn.disconnect();

        if (code < 200 || code >= 300) {
            String errMsg = "HTTP " + code;
            try {
                JSONObject errJson = new JSONObject(body);
                if (!errJson.optString("error", "").isEmpty()) {
                    errMsg = errJson.optString("error");
                }
            } catch (JSONException ignored) {
                if (!body.isEmpty()) {
                    errMsg = "HTTP " + code + ": " + (body.length() > 140 ? body.substring(0, 140) : body);
                }
            }
            throw new HttpStatusException(code, body, errMsg);
        }
        return body;
    }

    private static String readStream(InputStream is) throws IOException {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString().trim();
    }

    /**
     * Consulta el resumen financiero del usuario:
     * - Si hay sesión Cloud activa: drena cola offline y llama GET /api/summary con Bearer token.
     * - Si no hay sesión Cloud pero sí URL /exec: mantiene el flujo legacy de Google Sheets.
     */
    public static JSONObject fetchSummary(Context ctx, String sheetOverride) throws Exception {
        String sheet = (sheetOverride != null && !sheetOverride.isEmpty())
                ? sheetOverride
                : getSelectedSheet(ctx);

        if (hasCloudSession(ctx)) {
            flushOfflineOutbox(ctx);
            String path = "/api/summary?sheet=" + URLEncoder.encode(sheet, "UTF-8");
            JSONObject obj = executeCloudJson(ctx, "GET", path, null);
            if (obj.optBoolean("ok", false)) {
                clearCreditOverlays(ctx);
                JSONArray cloudGoals = obj.optJSONArray("savingsGoals");
                if (cloudGoals != null) {
                    saveSavingsGoals(ctx, cloudGoals);
                }
                saveCachedJson(ctx, obj);
                String active = obj.optString("activeSheet", "");
                if (!active.isEmpty() && !"auto".equals(sheet)) {
                    setSelectedSheet(ctx, active);
                }
            }
            return obj;
        }

        String baseUrl = getScriptUrl(ctx);
        if (baseUrl.isEmpty()) {
            return getCachedOrDemoJson(ctx);
        }
        String urlErr = validateScriptUrl(baseUrl);
        if (urlErr != null) {
            throw new Exception(urlErr);
        }
        String token = getApiToken(ctx);

        String sep = baseUrl.contains("?") ? "&" : "?";
        String fullUrl = baseUrl + sep + "action=summary"
                + "&sheet=" + URLEncoder.encode(sheet, "UTF-8");
        if (!token.isEmpty()) {
            fullUrl += "&token=" + URLEncoder.encode(token, "UTF-8");
        }

        String responseText = executeHttpWithRedirects(fullUrl, "GET", null);
        String trimmed = responseText.trim();
        if (trimmed.startsWith("<!DOCTYPE") || trimmed.startsWith("<html") || trimmed.startsWith("<HTML")) {
            throw new Exception("Google devolvió una página de inicio de sesión en lugar de datos. Asegúrate de usar la URL /exec y elegir 'Quién tiene acceso: Cualquier persona' en Implementar → Administrar implementaciones.");
        }
        JSONObject obj = new JSONObject(trimmed);
        if (obj.optBoolean("ok", false)) {
            if (obj.optInt("creditEngineVersion", 0) >= 2) {
                clearCreditOverlays(ctx);
            } else {
                applyCreditOverlaysToState(ctx, obj);
            }
            saveCachedJson(ctx, obj);
            String active = obj.optString("activeSheet", "");
            if (!active.isEmpty() && !"auto".equals(sheet)) {
                setSelectedSheet(ctx, active);
            }
        }
        return obj;
    }

    /**
     * Envía acciones financieras (saveOnboarding, addExpense, addIncome, creditPayment,
     * updateInvestment, saveSavingsGoals, upsertCreditCard, resetAccount, createMonth).
     * Garantiza por privacidad que rawTitle / rawText jamás salgan del teléfono.
     */
    public static JSONObject sendAction(Context ctx, JSONObject payload) throws Exception {
        if (payload == null) {
            payload = new JSONObject();
        }
        // Regla estricta de privacidad: jamás enviar texto crudo de notificaciones bancarias
        payload.remove("rawTitle");
        payload.remove("rawText");

        String actName = payload.optString("action", "");
        if ("addExpense".equals(actName) || "addIncome".equals(actName) || "creditPayment".equals(actName)) {
            double mAmt = payload.optDouble("monto", 0);
            if (mAmt > 0) {
                recordRecentHandledAmount(ctx, mAmt, "");
            }
        }

        if (hasCloudSession(ctx)) {
            try {
                flushOfflineOutbox(ctx);
                JSONObject obj = executeCloudJson(ctx, "POST", "/api/action", payload.toString());
                if (obj.optBoolean("ok", false)) {
                    clearCreditOverlays(ctx);
                    JSONArray cloudGoals = obj.optJSONArray("savingsGoals");
                    if (cloudGoals != null) {
                        saveSavingsGoals(ctx, cloudGoals);
                    }
                    saveCachedJson(ctx, obj);
                }
                return obj;
            } catch (IOException offlineErr) {
                enqueueOfflineAction(ctx, payload);
                JSONObject optimistic = applyLocalDemoMutation(ctx, payload);
                optimistic.put("ok", true);
                optimistic.put("cloudMode", true);
                optimistic.put("offlineQueued", true);
                optimistic.put("updatedAt", nowShortTime() + " (Sin conexión)");
                optimistic.put("message", "Guardado sin conexión · Se sincronizará automáticamente");
                saveCachedJson(ctx, optimistic);
                return optimistic;
            }
        }

        String baseUrl = getScriptUrl(ctx);
        if (baseUrl.isEmpty()) {
            return applyLocalDemoMutation(ctx, payload);
        }
        String urlErr = validateScriptUrl(baseUrl);
        if (urlErr != null) {
            throw new Exception(urlErr);
        }
        String action = payload.optString("action", "");
        String token = getApiToken(ctx);
        if (!token.isEmpty()) {
            payload.put("token", token);
        }
        String responseText = executeHttpWithRedirects(baseUrl, "POST", payload.toString());
        String trimmed = responseText.trim();
        if (trimmed.startsWith("<!DOCTYPE") || trimmed.startsWith("<html") || trimmed.startsWith("<HTML")) {
            throw new Exception("Google devolvió una página de inicio de sesión en lugar de datos. Verifica que la URL termine en /exec y que el acceso sea 'Cualquier persona'.");
        }
        JSONObject obj = new JSONObject(trimmed);

        // Fallback automático si el usuario aún no ha re-desplegado Code.gs v2
        if (!obj.optBoolean("ok", false)
                && "creditPayment".equals(action)
                && obj.optString("error", "").toLowerCase(Locale.US).contains("no reconocida")) {
            String origen = payload.optString("origen", "Nomina");
            String tarjeta = payload.optString("tarjeta", "");
            double monto = payload.optDouble("monto", 0);
            if (!"directo".equalsIgnoreCase(origen)) {
                JSONObject expPayload = new JSONObject();
                expPayload.put("action", "addExpense");
                expPayload.put("sheet", payload.optString("sheet", "auto"));
                expPayload.put("monto", monto);
                expPayload.put("fecha", payload.optString("fecha", todayIso()));
                expPayload.put("categoria", "Tarjetas de Credito");
                expPayload.put("descripcion", payload.optString("descripcion", "Abono " + tarjeta));
                expPayload.put("metodoPago", origen);
                if (!token.isEmpty()) expPayload.put("token", token);
                JSONObject expRes = new JSONObject(executeHttpWithRedirects(baseUrl, "POST", expPayload.toString()).trim());
                if (expRes.optBoolean("ok", false)) {
                    recordCreditOverlay(ctx, expRes, tarjeta, -monto);
                    applyCreditOverlaysToState(ctx, expRes);
                    saveCachedJson(ctx, expRes);
                    expRes.put("message", "Abono aplicado a " + tarjeta + " (actualiza Code.gs para persistirlo en hoja Creditos)");
                }
                return expRes;
            } else {
                JSONObject cached = getCachedOrDemoJson(ctx);
                recordCreditOverlay(ctx, cached, tarjeta, -monto);
                applyCreditOverlaysToState(ctx, cached);
                cached.put("ok", true);
                cached.put("updatedAt", nowShortTime() + " (Local)");
                cached.put("message", "Abono aplicado localmente a " + tarjeta + " (actualiza Code.gs para sincronizar en hoja Creditos)");
                saveCachedJson(ctx, cached);
                return cached;
            }
        }

        if (obj.optBoolean("ok", false)) {
            if (obj.optInt("creditEngineVersion", 0) >= 2) {
                clearCreditOverlays(ctx);
            } else {
                if ("addExpense".equals(action)) {
                    double monto = payload.optDouble("monto", 0);
                    String metodo = payload.optString("metodoPago", "");
                    String cat = payload.optString("categoria", "");
                    String abonoHint = payload.optString("tarjetaAbono", payload.optString("descripcion", ""));
                    String payCard = matchCreditCardName(metodo, obj);
                    if (!payCard.isEmpty() && monto > 0) {
                        recordCreditOverlay(ctx, obj, payCard, monto);
                    } else if (monto > 0 && (normalizeCardKey(cat).contains("tarjeta") || !payload.optString("tarjetaAbono", "").isEmpty())) {
                        String tgtCard = matchCreditCardName(abonoHint, obj);
                        if (!tgtCard.isEmpty()) {
                            recordCreditOverlay(ctx, obj, tgtCard, -monto);
                        }
                    }
                } else if ("addIncome".equals(action)) {
                    double monto = payload.optDouble("monto", 0);
                    String destino = payload.optString("destino", "");
                    String destCard = matchCreditCardName(destino, obj);
                    if (!destCard.isEmpty() && monto > 0) {
                        recordCreditOverlay(ctx, obj, destCard, -monto);
                    }
                } else if ("creditPayment".equals(action)) {
                    recordCreditOverlay(ctx, obj, payload.optString("tarjeta", ""), -payload.optDouble("monto", 0));
                }
                applyCreditOverlaysToState(ctx, obj);
            }
            saveCachedJson(ctx, obj);
        }
        return obj;
    }

    private static String executeHttpWithRedirects(String urlStr, String method, String jsonBody) throws Exception {
        String currentUrl = urlStr;
        String currentMethod = method;
        String currentBody = jsonBody;

        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(currentUrl).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setRequestMethod(currentMethod);
            conn.setRequestProperty("Accept", "application/json");

            if ("POST".equals(currentMethod) && currentBody != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                byte[] bytes = currentBody.getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
            }

            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new Exception("Redirección sin destino desde Google Apps Script.");
                }
                currentUrl = new URL(new URL(currentUrl), location).toString();
                if (code == HttpURLConnection.HTTP_MOVED_TEMP || code == HttpURLConnection.HTTP_SEE_OTHER) {
                    currentMethod = "GET";
                    currentBody = null;
                }
                continue;
            }

            InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
            String body = readStream(is);
            conn.disconnect();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code + ": " + (body.length() > 140 ? body.substring(0, 140) : body));
            }
            return body;
        }
        throw new Exception("Demasiadas redirecciones al conectar con Google Apps Script.");
    }

    /**
     * Mutación local optimista (para cola offline en modo Cloud y pruebas en Modo Demo).
     */
    private static JSONObject applyLocalDemoMutation(Context ctx, JSONObject payload) throws JSONException {
        JSONObject state = getCachedOrDemoJson(ctx);
        String action = payload.optString("action", "");
        double monto = payload.optDouble("monto", 0);

        if ("addExpense".equals(action) && monto > 0) {
            String cat = payload.optString("categoria", "Comida");
            String desc = payload.optString("descripcion", cat);
            String metodo = payload.optString("metodoPago", "Efectivo");
            String fecha = payload.optString("fecha", todayIso());

            JSONObject mov = new JSONObject();
            mov.put("id", "LOCAL-" + System.currentTimeMillis());
            mov.put("tipo", "gasto");
            mov.put("fecha", fecha);
            mov.put("fechaIso", fecha);
            mov.put("categoria", cat);
            mov.put("descripcion", desc);
            mov.put("monto", monto);
            mov.put("metodoPago", metodo);

            JSONArray oldMovs = state.optJSONArray("movimientos");
            JSONArray newMovs = new JSONArray();
            newMovs.put(mov);
            if (oldMovs != null) {
                for (int i = 0; i < oldMovs.length(); i++) {
                    newMovs.put(oldMovs.get(i));
                }
            }
            state.put("movimientos", newMovs);

            JSONObject liq = state.optJSONObject("liquidez");
            if (liq != null) {
                JSONArray cuentas = liq.optJSONArray("cuentas");
                if (cuentas != null) {
                    double newLiqTotal = 0;
                    for (int i = 0; i < cuentas.length(); i++) {
                        JSONObject c = cuentas.getJSONObject(i);
                        if (c.optString("nombre").equalsIgnoreCase(metodo)) {
                            c.put("monto", Math.max(0, c.optDouble("monto", 0) - monto));
                        }
                        newLiqTotal += c.optDouble("monto", 0);
                    }
                    liq.put("total", newLiqTotal);
                }
            }

            JSONObject pres = state.optJSONObject("presupuesto");
            if (pres != null) {
                JSONArray cats = pres.optJSONArray("categorias");
                if (cats != null) {
                    JSONArray alertas = new JSONArray();
                    for (int i = 0; i < cats.length(); i++) {
                        JSONObject item = cats.getJSONObject(i);
                        if (item.optString("concepto").equalsIgnoreCase(cat)) {
                            double ini = item.optDouble("inicial", 0);
                            double act = item.optDouble("actual", 0) + monto;
                            double rest = ini - act;
                            double pct = ini > 0 ? Math.round((act / ini) * 1000.0) / 10.0 : 100.0;
                            item.put("actual", act);
                            item.put("restante", rest);
                            item.put("pct", pct);
                            boolean op = item.optBoolean("operativo", true);
                            String st = ((ini > 0 && act > ini) || (op && rest < 0)) ? "exceeded" : (pct >= 80 ? "warning" : "ok");
                            item.put("status", st);
                            if (op) {
                                pres.put("actual", pres.optDouble("actual", 0) + monto);
                                pres.put("restante", pres.optDouble("inicial", 0) - pres.optDouble("actual", 0));
                                double totalIni = pres.optDouble("inicial", 0);
                                pres.put("pct", totalIni > 0 ? Math.round((pres.optDouble("actual", 0) / totalIni) * 1000.0) / 10.0 : 0);
                            }
                        }
                        if (item.optBoolean("operativo", true)) {
                            String st = item.optString("status", "ok");
                            if ("exceeded".equals(st) || "warning".equals(st)) {
                                alertas.put(item);
                            }
                        }
                    }
                    pres.put("alertas", alertas);
                }
            }

            String payCard = matchCreditCardName(metodo, state);
            if (!payCard.isEmpty()) {
                applyCreditDeltaToJson(state, payCard, monto);
            } else {
                String abonoHint = payload.optString("tarjetaAbono", "");
                if (!abonoHint.isEmpty() || normalizeCardKey(cat).contains("tarjeta")) {
                    String target = matchCreditCardName(abonoHint.isEmpty() ? desc : abonoHint, state);
                    if (!target.isEmpty()) applyCreditDeltaToJson(state, target, -monto);
                }
            }

            state.put("updatedAt", nowShortTime() + " (Demo)");
            state.put("message", "Gasto guardado en Modo Demo. Inicia sesión con Google para guardar en tu espacio privado.");
        } else if ("addIncome".equals(action) && monto > 0) {
            String concepto = payload.optString("concepto", "Ingreso");
            String destino = payload.optString("destino", "Nomina");
            String fecha = payload.optString("fecha", todayIso());

            String destCard = matchCreditCardName(destino, state);
            if (!destCard.isEmpty()) {
                applyCreditDeltaToJson(state, destCard, -monto);
                state.put("updatedAt", nowShortTime() + " (Demo)");
                state.put("message", "Abono aplicado a " + destCard + " ✓");
                saveCachedJson(ctx, state);
                return state;
            }

            JSONObject mov = new JSONObject();
            mov.put("id", "LOCAL-" + System.currentTimeMillis());
            mov.put("tipo", "ingreso");
            mov.put("fecha", fecha);
            mov.put("fechaIso", fecha);
            mov.put("categoria", "Ingreso");
            mov.put("descripcion", concepto);
            mov.put("monto", monto);
            mov.put("metodoPago", destino);

            JSONArray oldMovs = state.optJSONArray("movimientos");
            JSONArray newMovs = new JSONArray();
            newMovs.put(mov);
            if (oldMovs != null) {
                for (int i = 0; i < oldMovs.length(); i++) {
                    newMovs.put(oldMovs.get(i));
                }
            }
            state.put("movimientos", newMovs);

            JSONObject liq = state.optJSONObject("liquidez");
            if (liq != null) {
                JSONArray cuentas = liq.optJSONArray("cuentas");
                if (cuentas != null) {
                    double newLiqTotal = 0;
                    for (int i = 0; i < cuentas.length(); i++) {
                        JSONObject c = cuentas.getJSONObject(i);
                        if (c.optString("nombre").equalsIgnoreCase(destino)) {
                            c.put("monto", c.optDouble("monto", 0) + monto);
                        }
                        newLiqTotal += c.optDouble("monto", 0);
                    }
                    liq.put("total", newLiqTotal);
                }
            }
            state.put("updatedAt", nowShortTime() + " (Demo)");
            state.put("message", "Ingreso guardado en Modo Demo. Inicia sesión con Google para guardar en tu espacio privado.");
        } else if ("creditPayment".equals(action) && monto > 0) {
            String tarjeta = payload.optString("tarjeta", "");
            String origen = payload.optString("origen", "Nomina");
            if (!"directo".equalsIgnoreCase(origen)) {
                JSONObject expPayload = new JSONObject();
                expPayload.put("action", "addExpense");
                expPayload.put("monto", monto);
                expPayload.put("fecha", payload.optString("fecha", todayIso()));
                expPayload.put("categoria", "Tarjetas de Credito");
                expPayload.put("descripcion", payload.optString("descripcion", "Abono " + tarjeta));
                expPayload.put("metodoPago", origen);
                expPayload.put("tarjetaAbono", tarjeta);
                return applyLocalDemoMutation(ctx, expPayload);
            } else {
                applyCreditDeltaToJson(state, tarjeta, -monto);
                state.put("updatedAt", nowShortTime() + " (Demo)");
                state.put("message", "Abono aplicado a " + tarjeta + " ✓");
            }
        } else if ("updateInvestment".equals(action)) {
            String cuenta = payload.optString("cuenta", payload.optString("name", "")).trim();
            double rate = payload.optDouble("annualRatePct", 9.5);
            if (!cuenta.isEmpty()) {
                JSONObject inv = state.optJSONObject("inversiones");
                if (inv == null) {
                    inv = new JSONObject();
                    state.put("inversiones", inv);
                }
                JSONArray cuentas = inv.optJSONArray("cuentas");
                if (cuentas == null) {
                    cuentas = new JSONArray();
                    inv.put("cuentas", cuentas);
                }
                boolean found = false;
                for (int i = 0; i < cuentas.length(); i++) {
                    JSONObject c = cuentas.optJSONObject(i);
                    if (c != null && cuenta.equalsIgnoreCase(c.optString("nombre", ""))) {
                        c.put("saldoBase", monto);
                        c.put("saldoProyectadoHoy", monto);
                        if (payload.has("annualRatePct")) c.put("tasaAnualPct", rate);
                        c.put("gananciaAcumulada", 0);
                        c.put("diasTranscurridos", 0);
                        c.put("interesDiario", Math.round(monto * (c.optDouble("tasaAnualPct", rate) / 100.0 / 365.0) * 100.0) / 100.0);
                        c.put("interesMensual", Math.round(monto * (c.optDouble("tasaAnualPct", rate) / 100.0 / 12.0) * 100.0) / 100.0);
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    cuentas.put(new JSONObject()
                            .put("nombre", cuenta)
                            .put("tasaAnualPct", rate)
                            .put("saldoBase", monto)
                            .put("fechaBase", todayIso())
                            .put("diasTranscurridos", 0)
                            .put("saldoProyectadoHoy", monto)
                            .put("gananciaAcumulada", 0)
                            .put("interesDiario", Math.round(monto * (rate / 100.0 / 365.0) * 100.0) / 100.0)
                            .put("interesMensual", Math.round(monto * (rate / 100.0 / 12.0) * 100.0) / 100.0));
                }
                state.put("message", cuenta + " actualizado ✓");
            }
        } else if ("upsertCreditCard".equals(action)) {
            String name = payload.optString("name", payload.optString("nombre", "")).trim();
            if (!name.isEmpty()) {
                double limit = payload.optDouble("creditLimit", payload.optDouble("lineaCredito", 0));
                double debt = payload.optDouble("currentDebt", payload.optDouble("saldoTotal", 0));
                double due = payload.has("statementDue") ? payload.optDouble("statementDue", debt) : debt;
                double disp = Math.max(0, limit - debt);
                int cDay = Math.max(1, Math.min(31, payload.optInt("cutoffDay", 15)));
                int pDay = Math.max(1, Math.min(31, payload.optInt("paymentDay", 5)));
                double uso = limit > 0 ? Math.round((debt / limit) * 1000.0) / 10.0 : 0;

                JSONObject cred = state.optJSONObject("creditos");
                if (cred == null) {
                    cred = new JSONObject().put("disponible", true);
                    state.put("creditos", cred);
                }
                cred.put("disponible", true);
                JSONArray tarjetas = cred.optJSONArray("tarjetas");
                if (tarjetas == null) {
                    tarjetas = new JSONArray();
                    cred.put("tarjetas", tarjetas);
                }
                JSONObject cardObj = new JSONObject()
                        .put("nombre", name)
                        .put("fechaCorte", "Día " + cDay)
                        .put("fechaPago", "Día " + pDay)
                        .put("diaCorte", cDay)
                        .put("diaPago", pDay)
                        .put("diasParaCorte", 10)
                        .put("diasParaPago", 10)
                        .put("saldoDisponible", disp)
                        .put("lineaCredito", limit)
                        .put("saldoTotal", debt)
                        .put("saldoFecha", due)
                        .put("saldoFuturo", 0)
                        .put("usoPct", uso);
                boolean updated = false;
                for (int i = 0; i < tarjetas.length(); i++) {
                    JSONObject t = tarjetas.optJSONObject(i);
                    if (t != null && normalizeCardKey(t.optString("nombre", "")).equals(normalizeCardKey(name))) {
                        tarjetas.put(i, cardObj);
                        updated = true;
                        break;
                    }
                }
                if (!updated) tarjetas.put(cardObj);
                applyCreditDeltaToJson(state, name, 0);
                // Recompute totals explicitly
                double totDisp = 0, totLin = 0, totDeuda = 0, totNoInt = 0;
                for (int i = 0; i < tarjetas.length(); i++) {
                    JSONObject t = tarjetas.optJSONObject(i);
                    if (t == null) continue;
                    totDisp += t.optDouble("saldoDisponible", 0);
                    totLin += t.optDouble("lineaCredito", 0);
                    totDeuda += t.optDouble("saldoTotal", 0);
                    totNoInt += t.optDouble("saldoFecha", 0);
                }
                cred.put("totalDisponible", totDisp);
                cred.put("totalLinea", totLin);
                cred.put("totalDeuda", totDeuda);
                cred.put("totalPagoNoIntereses", totNoInt);
                cred.put("usoGlobalPct", totLin > 0 ? Math.round((totDeuda / totLin) * 1000.0) / 10.0 : 0);
                state.put("message", "Tarjeta " + name + " guardada ✓");
            }
        } else if ("saveSavingsGoals".equals(action)) {
            JSONArray goals = payload.optJSONArray("goals");
            if (goals != null) {
                saveSavingsGoals(ctx, goals);
                state.put("savingsGoals", goals);
                state.put("message", "Metas de ahorro guardadas ✓");
            }
        } else if ("saveOnboarding".equals(action)) {
            state.put("onboardingCompleted", true);
            JSONArray accs = payload.optJSONArray("accounts");
            if (accs != null) {
                JSONArray cuentasOut = new JSONArray();
                double totalLiq = 0;
                for (int i = 0; i < accs.length(); i++) {
                    JSONObject a = accs.optJSONObject(i);
                    if (a == null) continue;
                    double bal = a.optDouble("balance", a.optDouble("monto", 0));
                    totalLiq += bal;
                    cuentasOut.put(new JSONObject()
                            .put("nombre", a.optString("name", a.optString("nombre", "Cuenta")))
                            .put("monto", bal));
                }
                state.put("liquidez", new JSONObject().put("total", totalLiq).put("cuentas", cuentasOut));
            }
            JSONArray cats = payload.optJSONArray("categories");
            if (cats != null) {
                JSONArray presCats = new JSONArray();
                JSONArray catNames = new JSONArray();
                double totalIni = 0;
                for (int i = 0; i < cats.length(); i++) {
                    JSONObject c = cats.optJSONObject(i);
                    if (c == null) continue;
                    String nm = c.optString("name", c.optString("concepto", "")).trim();
                    if (nm.isEmpty()) continue;
                    double bud = c.optDouble("budget", c.optDouble("inicial", 0));
                    boolean op = c.optBoolean("operational", true);
                    if (op) totalIni += bud;
                    presCats.put(makeCat(nm, bud, 0, op));
                    catNames.put(nm);
                }
                state.put("presupuesto", new JSONObject()
                        .put("inicial", totalIni)
                        .put("actual", 0)
                        .put("restante", totalIni)
                        .put("pct", 0)
                        .put("categorias", presCats)
                        .put("alertas", new JSONArray()));
                JSONObject catalogos = state.optJSONObject("catalogos");
                if (catalogos == null) catalogos = new JSONObject();
                catalogos.put("categorias", catNames);
                state.put("catalogos", catalogos);
            }
            state.put("message", "Configuración inicial guardada ✓");
        }

        state.put("ok", true);
        saveCachedJson(ctx, state);
        return state;
    }

    // --- Smart Credit Card Matching & v1 Local Overlay Engine ---

    public static String normalizeCardKey(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.US);
        s = s.replace("á", "a").replace("é", "e").replace("í", "i").replace("ó", "o").replace("ú", "u").replace("ñ", "n");
        s = s.replaceAll("\\b(t\\.c\\.|tc|tarjeta|tarjetas|de|credito)\\b", " ");
        s = s.replaceAll("american\\s*express", "amex");
        s = s.replaceAll("\\bclassic\\b|\\bclasic\\b", "clasica");
        s = s.replaceAll("\\boro\\b", "gold");
        s = s.replaceAll("[^a-z0-9]+", " ").trim();
        return s;
    }

    public static java.util.List<String> getCreditCardNames(JSONObject state) {
        java.util.List<String> names = new java.util.ArrayList<>();
        if (state == null) return names;
        JSONObject cred = state.optJSONObject("creditos");
        JSONArray arr = cred != null ? cred.optJSONArray("tarjetas") : null;
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject t = arr.optJSONObject(i);
                if (t != null) {
                    String n = t.optString("nombre", "").trim();
                    if (!n.isEmpty()) names.add(n);
                }
            }
        }
        return names;
    }

    public static String matchCreditCardName(String raw, JSONObject state) {
        String target = normalizeCardKey(raw);
        if (target.isEmpty()) return "";
        if ("nomina".equals(target) || "efectivo".equals(target)
                || "vales despensa".equals(target) || "cetes".equals(target) || "gbm".equals(target)) {
            return "";
        }
        java.util.List<String> cardNames = getCreditCardNames(state);
        for (String name : cardNames) {
            if (normalizeCardKey(name).equals(target)) return name;
        }
        for (String name : cardNames) {
            String nk = normalizeCardKey(name);
            if (!nk.isEmpty() && (target.contains(nk) || nk.contains(target))) return name;
        }
        String[] tTokens = target.split(" ");
        String best = "";
        int bestScore = 0;
        for (String name : cardNames) {
            String nk = normalizeCardKey(name);
            if (nk.isEmpty()) continue;
            String[] cTokens = nk.split(" ");
            int score = 0;
            for (String ct : cTokens) {
                if (ct.length() < 2) continue;
                for (String tt : tTokens) {
                    if (ct.equals(tt)) {
                        score++;
                        break;
                    }
                }
            }
            if (score == cTokens.length && score > bestScore) {
                best = name;
                bestScore = score;
            }
        }
        return best;
    }

    public static boolean isCreditCardMethod(String raw, JSONObject state) {
        if (!matchCreditCardName(raw, state).isEmpty()) return true;
        String lower = raw == null ? "" : raw.toLowerCase(Locale.US);
        return lower.startsWith("tc ") || lower.contains(" amex") || lower.contains("liverpool tc");
    }

    private static synchronized void clearCreditOverlays(Context ctx) {
        prefs(ctx).edit().remove(KEY_CREDIT_OVERLAYS).apply();
    }

    private static synchronized void recordCreditOverlay(Context ctx, JSONObject state, String cardName, double deltaDeuda) {
        if (cardName == null || cardName.isEmpty() || deltaDeuda == 0) return;
        String resolved = matchCreditCardName(cardName, state);
        String finalName = resolved.isEmpty() ? cardName : resolved;
        String key = normalizeCardKey(finalName);
        if (key.isEmpty()) return;

        double baseSheetTotal = -1;
        JSONObject cred = state != null ? state.optJSONObject("creditos") : null;
        JSONArray tarjetas = cred != null ? cred.optJSONArray("tarjetas") : null;
        if (tarjetas != null) {
            for (int i = 0; i < tarjetas.length(); i++) {
                JSONObject t = tarjetas.optJSONObject(i);
                if (t != null && normalizeCardKey(t.optString("nombre", "")).equals(key)) {
                    baseSheetTotal = t.optDouble("saldoTotal", 0);
                    break;
                }
            }
        }
        if (baseSheetTotal < 0) return;

        try {
            JSONArray overlays = new JSONArray(prefs(ctx).getString(KEY_CREDIT_OVERLAYS, "[]"));
            boolean merged = false;
            for (int i = 0; i < overlays.length(); i++) {
                JSONObject o = overlays.optJSONObject(i);
                if (o != null && key.equals(o.optString("cardKey", ""))) {
                    double prevDelta = o.optDouble("deltaDeuda", 0);
                    o.put("deltaDeuda", Math.round((prevDelta + deltaDeuda) * 100.0) / 100.0);
                    merged = true;
                    break;
                }
            }
            if (!merged) {
                overlays.put(new JSONObject()
                        .put("cardKey", key)
                        .put("cardName", cardName)
                        .put("baseSheetTotal", baseSheetTotal)
                        .put("deltaDeuda", Math.round(deltaDeuda * 100.0) / 100.0));
            }
            prefs(ctx).edit().putString(KEY_CREDIT_OVERLAYS, overlays.toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    private static synchronized void applyCreditOverlaysToState(Context ctx, JSONObject state) {
        String raw = prefs(ctx).getString(KEY_CREDIT_OVERLAYS, "[]");
        if (raw == null || "[]".equals(raw)) return;
        try {
            JSONArray overlays = new JSONArray(raw);
            JSONArray kept = new JSONArray();
            for (int i = 0; i < overlays.length(); i++) {
                JSONObject o = overlays.optJSONObject(i);
                if (o == null) continue;
                String key = o.optString("cardKey", "");
                double baseTotal = o.optDouble("baseSheetTotal", -1);
                double delta = o.optDouble("deltaDeuda", 0);

                JSONObject cred = state != null ? state.optJSONObject("creditos") : null;
                JSONArray tarjetas = cred != null ? cred.optJSONArray("tarjetas") : null;
                if (tarjetas == null) continue;

                boolean found = false;
                for (int j = 0; j < tarjetas.length(); j++) {
                    JSONObject t = tarjetas.optJSONObject(j);
                    if (t != null && normalizeCardKey(t.optString("nombre", "")).equals(key)) {
                        found = true;
                        double sheetTotal = t.optDouble("saldoTotal", 0);
                        if (Math.abs(sheetTotal - baseTotal) < 0.02) {
                            applyCreditDeltaToJson(state, t.optString("nombre", ""), delta);
                            kept.put(o);
                        }
                        break;
                    }
                }
                if (!found) {
                    kept.put(o);
                }
            }
            prefs(ctx).edit().putString(KEY_CREDIT_OVERLAYS, kept.toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    public static void applyCreditDeltaToJson(JSONObject state, String cardName, double deltaDeuda) {
        if (state == null || cardName == null || cardName.isEmpty() || deltaDeuda == 0) return;
        JSONObject cred = state.optJSONObject("creditos");
        JSONArray tarjetas = cred != null ? cred.optJSONArray("tarjetas") : null;
        if (tarjetas == null) return;
        String resolved = matchCreditCardName(cardName, state);
        String key = normalizeCardKey(resolved.isEmpty() ? cardName : resolved);
        try {
            double totalDisp = 0, totalLinea = 0, totalDeuda = 0, totalNoInt = 0, totalFut = 0;
            for (int i = 0; i < tarjetas.length(); i++) {
                JSONObject t = tarjetas.optJSONObject(i);
                if (t == null) continue;
                if (normalizeCardKey(t.optString("nombre", "")).equals(key)) {
                    double linea = t.optDouble("lineaCredito", 0);
                    double oldTotal = t.optDouble("saldoTotal", 0);
                    double oldDisp = t.optDouble("saldoDisponible", 0);
                    double oldFecha = t.optDouble("saldoFecha", 0);

                    double newTotal = Math.max(0, Math.round((oldTotal + deltaDeuda) * 100.0) / 100.0);
                    double newDisp = linea > 0
                            ? Math.min(linea, Math.max(0, Math.round((oldDisp - deltaDeuda) * 100.0) / 100.0))
                            : Math.max(0, Math.round((oldDisp - deltaDeuda) * 100.0) / 100.0);
                    double uso = linea > 0 ? Math.round((newTotal / linea) * 1000.0) / 10.0 : 0;

                    t.put("saldoTotal", newTotal);
                    t.put("saldoDisponible", newDisp);
                    t.put("usoPct", uso);
                    if (deltaDeuda < 0 && oldFecha > 0) {
                        t.put("saldoFecha", Math.max(0, Math.round((oldFecha + deltaDeuda) * 100.0) / 100.0));
                    }
                }
                totalDisp += t.optDouble("saldoDisponible", 0);
                totalLinea += t.optDouble("lineaCredito", 0);
                totalDeuda += t.optDouble("saldoTotal", 0);
                totalNoInt += t.optDouble("saldoFecha", 0);
                totalFut += t.optDouble("saldoFuturo", 0);
            }
            cred.put("totalDisponible", Math.round(totalDisp * 100.0) / 100.0);
            cred.put("totalLinea", Math.round(totalLinea * 100.0) / 100.0);
            cred.put("totalDeuda", Math.round(totalDeuda * 100.0) / 100.0);
            cred.put("totalPagoNoIntereses", Math.round(totalNoInt * 100.0) / 100.0);
            cred.put("totalFuturo", Math.round(totalFut * 100.0) / 100.0);
            cred.put("usoGlobalPct", totalLinea > 0 ? Math.round((totalDeuda / totalLinea) * 1000.0) / 10.0 : 0);
        } catch (JSONException ignored) {
        }
    }

    private static JSONObject buildEmptyCloudPlaceholderJson(Context ctx) {
        try {
            JSONObject root = new JSONObject();
            root.put("ok", true);
            root.put("cloudMode", true);
            root.put("onboardingCompleted", true);
            root.put("spreadsheetTitle", "Mis Finanzas");
            root.put("activeSheet", "Sincronizando...");
            root.put("sheets", new JSONArray());
            root.put("updatedAt", "Conectando cuenta...");
            root.put("userProfile", new JSONObject()
                    .put("uid", getCloudUserUid(ctx))
                    .put("email", getCloudUserEmail(ctx))
                    .put("displayName", getCloudUserName(ctx)));
            root.put("liquidez", new JSONObject().put("total", 0).put("cuentas", new JSONArray()));
            root.put("presupuesto", new JSONObject()
                    .put("inicial", 0).put("actual", 0).put("restante", 0).put("pct", 0)
                    .put("categorias", new JSONArray()).put("alertas", new JSONArray()));
            root.put("creditos", new JSONObject()
                    .put("disponible", true)
                    .put("totalDisponible", 0).put("totalLinea", 0)
                    .put("totalDeuda", 0).put("totalPagoNoIntereses", 0)
                    .put("usoGlobalPct", 0).put("tarjetas", new JSONArray()));
            root.put("inversiones", new JSONObject().put("cuentas", new JSONArray()));
            root.put("movimientos", new JSONArray());
            root.put("catalogos", new JSONObject()
                    .put("categorias", new JSONArray().put("Comida").put("Servicios").put("Transporte y Gasolina"))
                    .put("metodosPago", new JSONArray().put("Nomina").put("Efectivo"))
                    .put("destinosIngreso", new JSONArray().put("Nomina").put("Efectivo")));
            return root;
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    /**
     * Estado inicial de vista previa antes de iniciar sesión con Google o conectar Sheet.
     */
    private static JSONObject buildDefaultDemoJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("ok", true);
            root.put("isDemo", true);
            root.put("spreadsheetTitle", "Mis Finanzas");
            root.put("activeSheet", "Vista Previa");
            root.put("sheets", new JSONArray().put("Vista Previa"));
            root.put("updatedAt", "Vista previa · Inicia sesión");

            JSONObject liq = new JSONObject();
            liq.put("total", 18450.00);
            JSONArray cuentas = new JSONArray();
            cuentas.put(new JSONObject().put("nombre", "Nomina").put("monto", 11450.00));
            cuentas.put(new JSONObject().put("nombre", "Efectivo").put("monto", 2000.00));
            cuentas.put(new JSONObject().put("nombre", "Cetes").put("monto", 5000.00));
            liq.put("cuentas", cuentas);
            root.put("liquidez", liq);

            JSONObject pres = new JSONObject();
            pres.put("inicial", 15800.00);
            pres.put("actual", 9240.00);
            pres.put("restante", 6560.00);
            pres.put("pct", 58.5);

            JSONArray cats = new JSONArray();
            cats.put(makeCat("Comida", 5000, 3120, true));
            cats.put(makeCat("Hogar y Familia", 4000, 2400, true));
            cats.put(makeCat("Servicios", 3000, 2150, true));
            cats.put(makeCat("Gasolina", 1800, 990, true));
            cats.put(makeCat("Entretenimiento", 1000, 580, true));
            cats.put(makeCat("Salud", 1000, 0, true));
            cats.put(makeCat("Tarjetas de Credito", 0, 0, false));
            pres.put("categorias", cats);

            JSONArray alertas = new JSONArray();
            for (int i = 0; i < cats.length(); i++) {
                JSONObject c = cats.getJSONObject(i);
                String st = c.optString("status");
                if (c.optBoolean("operativo", true) && ("exceeded".equals(st) || "warning".equals(st))) {
                    alertas.put(c);
                }
            }
            pres.put("alertas", alertas);
            root.put("presupuesto", pres);

            JSONArray movs = new JSONArray();
            movs.put(makeMov("1", "gasto", "21/12/2026", "Comida", "Supermercado despensa", 1420, "Efectivo"));
            movs.put(makeMov("2", "gasto", "20/12/2026", "Servicios", "Recibo Luz + Internet", 1150, "TC Banorte Clásica"));
            movs.put(makeMov("3", "gasto", "19/12/2026", "Gasolina", "Carga tanque", 990, "TC BBVA"));
            movs.put(makeMov("4", "ingreso", "15/12/2026", "Ingreso", "Quincena Nómina", 12500, "Nomina"));
            root.put("movimientos", movs);

            JSONObject catalogos = new JSONObject();
            catalogos.put("categorias", new JSONArray()
                    .put("Comida").put("Hogar y Familia").put("Servicios").put("Gasolina")
                    .put("Entretenimiento").put("Salud").put("Tarjetas de Credito"));
            catalogos.put("metodosPago", new JSONArray()
                    .put("Nomina").put("Efectivo").put("TC Banorte Clásica").put("TC BBVA"));
            catalogos.put("destinosIngreso", new JSONArray()
                    .put("Nomina").put("Efectivo").put("Cetes"));
            root.put("catalogos", catalogos);

            JSONObject cred = new JSONObject();
            cred.put("disponible", true);
            cred.put("totalDisponible", 38400.00);
            cred.put("totalLinea", 50000.00);
            cred.put("totalDeuda", 11600.00);
            cred.put("totalPagoNoIntereses", 6400.00);
            cred.put("totalFuturo", 0.00);
            cred.put("usoGlobalPct", 23.2);
            JSONArray tarjetas = new JSONArray();
            tarjetas.put(makeDemoCard("Banorte Clásica", "Día 15", "Día 5", 11, 22400, 30000, 7600, 4200));
            tarjetas.put(makeDemoCard("BBVA", "Día 20", "Día 10", 16, 16000, 20000, 4000, 2200));
            cred.put("tarjetas", tarjetas);
            root.put("creditos", cred);

            JSONObject inv = new JSONObject();
            JSONArray invCuentas = new JSONArray();
            invCuentas.put(new JSONObject()
                    .put("nombre", "Cetes")
                    .put("tasaAnualPct", 9.5)
                    .put("saldoBase", 5000)
                    .put("fechaBase", "01/12/2026")
                    .put("diasTranscurridos", 20)
                    .put("saldoProyectadoHoy", 5026.08)
                    .put("gananciaAcumulada", 26.08)
                    .put("interesDiario", 1.31)
                    .put("interesMensual", 39.79));
            inv.put("cuentas", invCuentas);
            root.put("inversiones", inv);

            return root;
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static JSONObject makeDemoCard(String nombre, String fCorte, String fPago, int dPago,
                                           double disp, double linea, double total, double noInt) throws JSONException {
        double uso = linea > 0 ? Math.round((total / linea) * 1000.0) / 10.0 : 0;
        return new JSONObject()
                .put("nombre", nombre)
                .put("fechaCorte", fCorte)
                .put("fechaPago", fPago)
                .put("diasParaCorte", Math.max(0, dPago - 10))
                .put("diasParaPago", dPago)
                .put("saldoDisponible", disp)
                .put("lineaCredito", linea)
                .put("saldoTotal", total)
                .put("saldoFecha", noInt)
                .put("saldoFuturo", 0)
                .put("usoPct", uso);
    }

    private static JSONObject makeCat(String concepto, double ini, double act, boolean op) throws JSONException {
        JSONObject o = new JSONObject();
        double rest = ini - act;
        double pct = ini > 0 ? Math.round((act / ini) * 1000.0) / 10.0 : (act > 0 ? 100.0 : 0.0);
        String st = ((ini > 0 && act > ini) || (op && rest < 0))
                ? "exceeded"
                : (ini > 0 && pct >= 80 ? "warning" : "ok");
        o.put("concepto", concepto);
        o.put("inicial", ini);
        o.put("actual", act);
        o.put("restante", rest);
        o.put("pct", pct);
        o.put("status", st);
        o.put("operativo", op);
        return o;
    }

    private static JSONObject makeMov(String id, String tipo, String fecha, String cat, String desc, double monto, String metodo) throws JSONException {
        JSONObject m = new JSONObject();
        m.put("id", id);
        m.put("tipo", tipo);
        m.put("fecha", fecha);
        m.put("categoria", cat);
        m.put("descripcion", desc);
        m.put("monto", monto);
        m.put("metodoPago", metodo);
        return m;
    }
}
