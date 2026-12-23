package com.finanzas.widget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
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
    private static final String PREFS_NAME = "finanzas_widget_prefs";
    private static final String KEY_SCRIPT_URL = "script_url";
    private static final String KEY_API_TOKEN = "api_token";
    private static final String KEY_SELECTED_SHEET = "selected_sheet";
    private static final String KEY_CACHED_JSON = "cached_json";
    private static final String KEY_PENDING_DETECTIONS = "pending_detections_json";
    private static final String KEY_THEME_MODE = "theme_mode";
    private static final String KEY_HIDE_BALANCE = "hide_balance";
    private static final String KEY_SAVINGS_GOALS = "savings_goals_json";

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

    public static JSONArray getSavingsGoals(Context ctx) {
        String raw = prefs(ctx).getString(KEY_SAVINGS_GOALS, null);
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
                    .put("meta", 50000)
                    .put("nota", "Respaldo de liquidez"));
        } catch (JSONException ignored) {
        }
        return defaults;
    }

    public static void saveSavingsGoals(Context ctx, JSONArray goals) {
        if (goals == null) goals = new JSONArray();
        prefs(ctx).edit().putString(KEY_SAVINGS_GOALS, goals.toString()).apply();
    }

    public static synchronized JSONArray getPendingDetections(Context ctx) {
        String raw = prefs(ctx).getString(KEY_PENDING_DETECTIONS, "[]");
        try {
            return new JSONArray(raw);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    public static synchronized boolean addPendingDetection(Context ctx, JSONObject item) {
        if (item == null) return false;
        String dedup = item.optString("dedupKey", "");
        long now = System.currentTimeMillis();
        JSONArray existing = getPendingDetections(ctx);

        // Deduplicate identical notification within 5 minutes
        for (int i = 0; i < existing.length(); i++) {
            JSONObject e = existing.optJSONObject(i);
            if (e == null) continue;
            if (!dedup.isEmpty() && dedup.equals(e.optString("dedupKey", ""))) {
                long prevAt = e.optLong("detectedAt", 0);
                if (Math.abs(now - prevAt) < 300000L) {
                    return false;
                }
            }
        }

        JSONArray next = new JSONArray();
        next.put(item);
        for (int i = 0; i < existing.length() && i < 24; i++) {
            next.put(existing.opt(i));
        }
        prefs(ctx).edit().putString(KEY_PENDING_DETECTIONS, next.toString()).apply();
        FinanzasWidgetProvider.updateAllWidgetsFromCache(ctx);
        return true;
    }

    public static synchronized void removePendingDetection(Context ctx, String id) {
        if (id == null || id.isEmpty()) return;
        JSONArray existing = getPendingDetections(ctx);
        JSONArray next = new JSONArray();
        for (int i = 0; i < existing.length(); i++) {
            JSONObject e = existing.optJSONObject(i);
            if (e != null && !id.equals(e.optString("id", ""))) {
                next.put(e);
            }
        }
        prefs(ctx).edit().putString(KEY_PENDING_DETECTIONS, next.toString()).apply();
        FinanzasWidgetProvider.updateAllWidgetsFromCache(ctx);
    }

    public static synchronized void clearPendingDetections(Context ctx) {
        prefs(ctx).edit().putString(KEY_PENDING_DETECTIONS, "[]").apply();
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
        return prefs(ctx).getString(KEY_API_TOKEN, "").trim();
    }

    public static String getSelectedSheet(Context ctx) {
        return prefs(ctx).getString(KEY_SELECTED_SHEET, "auto");
    }

    public static void saveConfig(Context ctx, String url, String token, String sheet) {
        SharedPreferences.Editor ed = prefs(ctx).edit();
        ed.putString(KEY_SCRIPT_URL, normalizeUrl(url));
        ed.putString(KEY_API_TOKEN, token == null ? "" : token.trim());
        if (sheet != null && !sheet.isEmpty()) {
            ed.putString(KEY_SELECTED_SHEET, sheet);
        }
        ed.apply();
    }

    public static void setSelectedSheet(Context ctx, String sheet) {
        prefs(ctx).edit().putString(KEY_SELECTED_SHEET, sheet == null ? "auto" : sheet).apply();
    }

    public static boolean isConfigured(Context ctx) {
        String url = getScriptUrl(ctx);
        return url.startsWith("https://") || url.startsWith("http://");
    }

    public static String validateScriptUrl(String rawUrl) {
        String url = normalizeUrl(rawUrl);
        if (url.isEmpty()) return null; // empty = demo mode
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
            prefs(ctx).edit().putString(KEY_CACHED_JSON, json.toString()).apply();
        }
    }

    public static JSONObject getCachedOrDemoJson(Context ctx) {
        String raw = prefs(ctx).getString(KEY_CACHED_JSON, null);
        if (raw != null && !raw.isEmpty()) {
            try {
                return new JSONObject(raw);
            } catch (JSONException ignored) {
            }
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
     * Consulta ?action=summary en el Google Apps Script del usuario.
     */
    public static JSONObject fetchSummary(Context ctx, String sheetOverride) throws Exception {
        String baseUrl = getScriptUrl(ctx);
        if (baseUrl.isEmpty()) {
            return getCachedOrDemoJson(ctx);
        }
        String urlErr = validateScriptUrl(baseUrl);
        if (urlErr != null) {
            throw new Exception(urlErr);
        }
        String token = getApiToken(ctx);
        String sheet = (sheetOverride != null && !sheetOverride.isEmpty())
                ? sheetOverride
                : getSelectedSheet(ctx);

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
            saveCachedJson(ctx, obj);
            String active = obj.optString("activeSheet", "");
            if (!active.isEmpty() && !"auto".equals(sheet)) {
                setSelectedSheet(ctx, active);
            }
        }
        return obj;
    }

    /**
     * Envía addExpense, addIncome o createMonth al Google Apps Script.
     * Si el usuario aún está en Modo Demo (sin URL), actualiza el estado local de prueba
     * para que pueda probar tanto la app como el widget de inmediato.
     */
    public static JSONObject sendAction(Context ctx, JSONObject payload) throws Exception {
        String baseUrl = getScriptUrl(ctx);
        if (baseUrl.isEmpty()) {
            return applyLocalDemoMutation(ctx, payload);
        }
        String urlErr = validateScriptUrl(baseUrl);
        if (urlErr != null) {
            throw new Exception(urlErr);
        }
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
        if (obj.optBoolean("ok", false)) {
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
                // Google Apps Script ejecuta doPost y redirige con 302 al resultado JSON vía GET
                if (code == HttpURLConnection.HTTP_MOVED_TEMP || code == HttpURLConnection.HTTP_SEE_OTHER) {
                    currentMethod = "GET";
                    currentBody = null;
                }
                continue;
            }

            InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
            StringBuilder sb = new StringBuilder();
            if (is != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                }
            }
            conn.disconnect();
            String body = sb.toString().trim();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code + ": " + (body.length() > 140 ? body.substring(0, 140) : body));
            }
            return body;
        }
        throw new Exception("Demasiadas redirecciones al conectar con Google Apps Script.");
    }

    /**
     * Permite probar "+ Gasto" y "+ Ingreso" localmente antes de pegar la URL del Google Apps Script.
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
            mov.put("id", "DEMO-" + System.currentTimeMillis());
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

            // Actualizar liquidez si aplica
            JSONObject liq = state.getJSONObject("liquidez");
            JSONArray cuentas = liq.getJSONArray("cuentas");
            double newLiqTotal = 0;
            for (int i = 0; i < cuentas.length(); i++) {
                JSONObject c = cuentas.getJSONObject(i);
                if (c.optString("nombre").equalsIgnoreCase(metodo)) {
                    c.put("monto", c.optDouble("monto", 0) - monto);
                }
                newLiqTotal += c.optDouble("monto", 0);
            }
            liq.put("total", newLiqTotal);

            // Actualizar presupuesto
            JSONObject pres = state.getJSONObject("presupuesto");
            JSONArray cats = pres.getJSONArray("categorias");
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
            state.put("updatedAt", nowShortTime() + " (Demo)");
            state.put("message", "Gasto guardado en Modo Demo. Conecta tu URL para escribir en Google Sheets.");
        } else if ("addIncome".equals(action) && monto > 0) {
            String concepto = payload.optString("concepto", "Ingreso");
            String destino = payload.optString("destino", "Nomina");
            String fecha = payload.optString("fecha", todayIso());

            JSONObject mov = new JSONObject();
            mov.put("id", "DEMO-" + System.currentTimeMillis());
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

            JSONObject liq = state.getJSONObject("liquidez");
            JSONArray cuentas = liq.getJSONArray("cuentas");
            double newLiqTotal = 0;
            for (int i = 0; i < cuentas.length(); i++) {
                JSONObject c = cuentas.getJSONObject(i);
                if (c.optString("nombre").equalsIgnoreCase(destino)) {
                    c.put("monto", c.optDouble("monto", 0) + monto);
                }
                newLiqTotal += c.optDouble("monto", 0);
            }
            liq.put("total", newLiqTotal);
            state.put("updatedAt", nowShortTime() + " (Demo)");
            state.put("message", "Ingreso guardado en Modo Demo. Conecta tu URL para escribir en Google Sheets.");
        }

        saveCachedJson(ctx, state);
        return state;
    }

    /**
     * Estado inicial con la estructura exacta de "Registro de Movimientos" para mostrar desde el primer segundo.
     */
    private static JSONObject buildDefaultDemoJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("ok", true);
            root.put("isDemo", true);
            root.put("spreadsheetTitle", "Registro de Movimientos");
            root.put("activeSheet", "Vista Previa (Demo)");
            root.put("sheets", new JSONArray()
                    .put("Vista Previa (Demo)")
                    .put("Octubre 2026")
                    .put("Datos"));
            root.put("updatedAt", "Modo Demo · Conecta tu Sheet");

            JSONObject liq = new JSONObject();
            liq.put("total", 18450.00);
            JSONArray cuentas = new JSONArray();
            cuentas.put(new JSONObject().put("nombre", "Nomina").put("monto", 8450.00));
            cuentas.put(new JSONObject().put("nombre", "Efectivo").put("monto", 2800.00));
            cuentas.put(new JSONObject().put("nombre", "Cetes").put("monto", 6125.00));
            cuentas.put(new JSONObject().put("nombre", "GBM").put("monto", 975.00));
            cuentas.put(new JSONObject().put("nombre", "Vales Despensa").put("monto", 100.00));
            liq.put("cuentas", cuentas);
            root.put("liquidez", liq);

            JSONObject pres = new JSONObject();
            pres.put("inicial", 19450.00);
            pres.put("actual", 14210.00);
            pres.put("restante", 5240.00);
            pres.put("pct", 73.1);

            JSONArray cats = new JSONArray();
            cats.put(makeCat("Hijas", 7000, 5000, true));
            cats.put(makeCat("Servicios", 3500, 3850, true));
            cats.put(makeCat("Comida", 6000, 3420, true));
            cats.put(makeCat("Gasolina", 1200, 990, true));
            cats.put(makeCat("Entretenimiento", 1000, 600, true));
            cats.put(makeCat("Auto", 0, 0, true));
            cats.put(makeCat("Salud", 400, 350, true));
            cats.put(makeCat("Ropa", 350, 0, true));
            cats.put(makeCat("Tarjetas de Credito", 0, 14636, false));
            cats.put(makeCat("Inversión", 3500, 1100, false));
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
            movs.put(makeMov("2", "gasto", "20/12/2026", "Servicios", "Recibo Luz + Internet", 1950, "TC Banorte Clasic"));
            movs.put(makeMov("3", "gasto", "19/12/2026", "Gasolina", "Carga tanque completo", 990, "TC Amex"));
            movs.put(makeMov("4", "ingreso", "15/12/2026", "Ingreso", "Quincena Nómina", 10900, "Nomina"));
            root.put("movimientos", movs);

            JSONObject catalogos = new JSONObject();
            catalogos.put("categorias", new JSONArray()
                    .put("Hijas").put("Servicios").put("Comida").put("Gasolina")
                    .put("Entretenimiento").put("Auto").put("Salud").put("Ropa")
                    .put("Tarjetas de Credito").put("Inversión").put("Ajuste").put("Traspaso"));
            catalogos.put("metodosPago", new JSONArray()
                    .put("Nomina").put("Efectivo").put("TC Banorte Clasic")
                    .put("TC Amex").put("Vales Despensa").put("TC Banorte Gold"));
            catalogos.put("destinosIngreso", new JSONArray()
                    .put("Nomina").put("Efectivo").put("Cetes").put("GBM").put("Vales Despensa"));
            root.put("catalogos", catalogos);

            return root;
        } catch (JSONException e) {
            return new JSONObject();
        }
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
