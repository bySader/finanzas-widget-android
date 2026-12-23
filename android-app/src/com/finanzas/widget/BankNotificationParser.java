package com.finanzas.widget;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Mexican bank / card purchase and deposit notifications into structured
 * expense or income candidates ready for 1-tap user confirmation.
 */
public class BankNotificationParser {

    // Known Mexican bank / card / wallet package substrings
    private static final String[] BANK_PACKAGES = new String[]{
            "banorte", "amex", "americanexpress", "liverpool", "bbva", "bancomer",
            "citibanamex", "banamex", "santander", "hsbc", "scotiabank", "inbursa",
            "nu.", "nubank", "mercadopago", "heybanco", "bancoazteca", "azteca",
            "google.android.apps.walletnfcrel", "gms.tapandpay", "samsung.android.spay",
            "uala", "klar", "stori", "plata", "rappi", "spin", "albo", "finsus",
            "cetes", "gbm"
    };

    // Matches MXN currency values like "$1,234.56", "$ 450", "MXN 99.50", "MN 1200.00"
    private static final Pattern AMOUNT_PATTERN = Pattern.compile(
            "(?:\\$|mxn\\s*\\$?|m\\.n\\.\\s*\\$?|pesos\\s*)\\s*([0-9]{1,3}(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?|[0-9]+(?:\\.[0-9]{1,2})?)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern MERCHANT_AFTER_EN = Pattern.compile(
            "(?:\\ben\\b|\\bcomercio\\b|\\bestablecimiento\\b)\\s+([A-Za-zÁÉÍÓÚáéíóúÑñ0-9&.*'\\- ]{2,42})",
            Pattern.CASE_INSENSITIVE);

    private static final String[] INCOME_KEYWORDS = new String[]{
            "abono", "abonó", "deposito", "depósito", "recibiste", "transferencia recibida",
            "pago recibido", "reembolso", "devolucion", "devolución", "nomina", "nómina",
            "spei recibido", "rendimiento", "cashback", "acreditado", "ingreso", "bonificacion",
            "bonificación", "te transfirieron", "te enviaron"
    };

    private static final String[] EXPENSE_KEYWORDS = new String[]{
            "compra", "cargo", "pagaste", "pago en", "pago a", "pago realizado", "retiro",
            "consumo", "autorizacion", "autorización", "aprobada", "aprobado", "cobro",
            "transferencia enviada", "enviaste", "spei enviado", "suscripcion", "suscripción",
            "domiciliacion", "domiciliación", "gasto", "transaccion", "transacción", "usaste"
    };

    private static final String[] IGNORE_KEYWORDS = new String[]{
            "código de verificación", "codigo de verificacion", "token", "otp",
            "iniciaste sesión", "inicio de sesión", "iniciaste sesion",
            "estado de cuenta disponible", "fecha límite", "fecha limite",
            "promoción", "promocion", "meses sin intereses", "puntos", "cashback disponible",
            "clave dinámica", "clave dinamica", "seguridad"
    };

    public static boolean isLikelyBankApp(String pkg) {
        if (pkg == null) return false;
        String lower = pkg.toLowerCase(Locale.US);
        if (lower.contains("finanzas.widget")) return false;
        for (String b : BANK_PACKAGES) {
            if (lower.contains(b)) return true;
        }
        return false;
    }

    /**
     * Attempts to parse a notification into a JSON detection candidate.
     * Returns null if it does not look like a financial movement notification.
     */
    public static JSONObject parse(String pkg, String appLabel, String title, String text) {
        if (pkg != null && pkg.toLowerCase(Locale.US).contains("finanzas.widget")) {
            return null;
        }

        String safeTitle = title == null ? "" : title.trim();
        String safeText = text == null ? "" : text.trim();
        String full = (safeTitle + " " + safeText).trim();
        if (full.length() < 8) return null;

        String lower = full.toLowerCase(Locale.US);

        // Ignore OTPs, logins, marketing alerts
        for (String ig : IGNORE_KEYWORDS) {
            if (lower.contains(ig)) return null;
        }

        boolean knownBank = isLikelyBankApp(pkg);
        boolean isIncome = containsAny(lower, INCOME_KEYWORDS);
        boolean isExpense = containsAny(lower, EXPENSE_KEYWORDS);

        // Require either a known bank app OR explicit movement keywords
        if (!knownBank && !isIncome && !isExpense) {
            return null;
        }

        // Must contain a valid positive monetary amount
        Matcher m = AMOUNT_PATTERN.matcher(full);
        double amount = 0;
        while (m.find()) {
            String rawNum = m.group(1).replace(",", "");
            try {
                double val = Double.parseDouble(rawNum);
                if (val > 0 && val < 5000000) {
                    amount = val;
                    break;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        if (amount <= 0) return null;

        // Determine movement type (income wins if explicitly "abono/depósito/recibiste/reembolso")
        String tipo;
        if (isIncome && !lower.contains("compra")) {
            tipo = "ingreso";
        } else if (isExpense) {
            tipo = "gasto";
        } else if (isIncome) {
            tipo = "ingreso";
        } else {
            return null;
        }

        String desc = extractDescription(safeTitle, safeText, tipo);
        String metodoPago = guessPaymentMethod(pkg, lower, tipo);
        String categoria = "ingreso".equals(tipo) ? "Ingreso" : guessCategory(lower);

        try {
            JSONObject obj = new JSONObject();
            String dedupKey = (pkg == null ? "" : pkg) + "|" + tipo + "|" + String.format(Locale.US, "%.2f", amount) + "|" + safeTitle;
            obj.put("id", "N-" + System.currentTimeMillis() + "-" + Math.abs(dedupKey.hashCode() % 10000));
            obj.put("dedupKey", dedupKey);
            obj.put("pkg", pkg == null ? "" : pkg);
            obj.put("appLabel", appLabel == null ? "" : appLabel);
            obj.put("tipo", tipo);
            obj.put("monto", Math.round(amount * 100.0) / 100.0);
            obj.put("descripcion", desc);
            obj.put("categoria", categoria);
            obj.put("metodoPago", metodoPago);
            obj.put("rawTitle", safeTitle);
            obj.put("rawText", safeText);
            obj.put("fecha", FinanceStore.todayIso());
            obj.put("detectedAt", System.currentTimeMillis());
            return obj;
        } catch (JSONException e) {
            return null;
        }
    }

    private static String extractDescription(String title, String text, String tipo) {
        String source = text.isEmpty() ? title : text;
        Matcher mm = MERCHANT_AFTER_EN.matcher(source);
        if (mm.find()) {
            String candidate = mm.group(1).trim();
            // Trim trailing boilerplate clauses
            candidate = candidate.replaceAll("(?i)\\s+(por|con|el|la|tu|tarjeta|terminaci[oó]n|por un monto|aprobada|el d[ií]a).*$", "").trim();
            candidate = candidate.replaceAll("[.,;:]+$", "").trim();
            if (candidate.length() >= 2 && candidate.length() <= 38) {
                return capitalize(candidate);
            }
        }
        String fallback = !title.isEmpty() && title.length() <= 36 ? title : source;
        if (fallback.length() > 38) fallback = fallback.substring(0, 38).trim() + "…";
        return fallback.isEmpty() ? ("ingreso".equals(tipo) ? "Abono detectado" : "Compra detectada") : fallback;
    }

    private static String guessPaymentMethod(String pkg, String lower, String tipo) {
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.US);
        if (lower.contains("amex") || lower.contains("american express") || p.contains("amex")) {
            return "TC Amex";
        }
        if (lower.contains("liverpool") || p.contains("liverpool")) {
            return "Liverpool TC";
        }
        if (lower.contains("vales") || lower.contains("despensa") || lower.contains("edenred")
                || lower.contains("sivale") || lower.contains("pluxee") || lower.contains("up sí")) {
            return "Vales Despensa";
        }
        if (lower.contains("gold") || lower.contains("oro")) {
            return "TC Banorte Gold";
        }
        if (lower.contains("clásica") || lower.contains("clasica") || (p.contains("banorte") && lower.contains("crédito"))) {
            return "TC Banorte Clasic";
        }
        if ("ingreso".equals(tipo) || lower.contains("nómina") || lower.contains("nomina")
                || lower.contains("débito") || lower.contains("debito") || lower.contains("abono") || lower.contains("spei")) {
            return "Nomina";
        }
        if (p.contains("banorte")) {
            return "Nomina";
        }
        return "Efectivo";
    }

    private static String guessCategory(String lower) {
        if (containsAny(lower, new String[]{"gasolina", "pemex", "bp ", "shell", "mobil", "total ", "costco gas", "oxxo gas"})) {
            return "Gasolina";
        }
        if (containsAny(lower, new String[]{"oxxo", "soriana", "walmart", "heb", "costco", "chedraui", "7-eleven",
                "7eleven", "tacos", "pizza", "burger", "mcdonald", "starbucks", "cafe", "café", "restaurante",
                "uber eats", "didi food", "rappi", "carniceria", "tortilla", "panaderia", "super"})) {
            return "Comida";
        }
        if (containsAny(lower, new String[]{"cfe", "luz", "agua", "telcel", "at&t", "movistar", "izzi",
                "totalplay", "infinitum", "telmex", "internet", "netflix", "spotify", "disney", "hbo",
                "amazon prime", "youtube", "icloud", "google one", "mtto", "mantenimiento"})) {
            return "Servicios";
        }
        if (containsAny(lower, new String[]{"farmacia", "guadalajara", "benavides", "similares", "san pablo",
                "hospital", "clinica", "clínica", "doctor", "dentista", "laboratorio", "salud"})) {
            return "Salud";
        }
        if (containsAny(lower, new String[]{"uber", "didi", "estacionamiento", "parquimetro", "caseta",
                "autozone", "taller", "llanta", "refaccion", "verificacion"})) {
            return "Auto";
        }
        if (containsAny(lower, new String[]{"cine", "cinepolis", "cinemex", "ticketmaster", "bar ", "antro",
                "boliche", "entretenimiento", "juego", "steam", "playstation", "xbox"})) {
            return "Entretenimiento";
        }
        if (containsAny(lower, new String[]{"zara", "bershka", "pull", "h&m", "nike", "adidas", "ropa", "zapato"})) {
            return "Ropa";
        }
        if (containsAny(lower, new String[]{"colegiatura", "escuela", "guarderia", "pediatra", "manutencion", "manutención"})) {
            return "Hijas";
        }
        if (containsAny(lower, new String[]{"cetes", "gbm", "inversion", "inversión"})) {
            return "Inversión";
        }
        return "Comida";
    }

    private static boolean containsAny(String haystack, String[] needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
