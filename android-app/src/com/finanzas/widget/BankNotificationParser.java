package com.finanzas.widget;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Validador semántico y analizador de notificaciones bancarias y correos transaccionales (México).
 * - Distingue el canal de origen ("bank_app" vs "email") y la institución bancaria ("banorte", "bbva", etc.).
 * - Neutraliza falsos positivos comunes en correos bancarios (ej. "cuenta de depósito" o "cuenta de abono"
 *   en transferencias enviadas o cargos) antes de puntuar la dirección real del flujo de dinero.
 * - Genera huellas transaccionales agnósticas de canal para evitar duplicados entre App Bancaria y Correo.
 */
public class BankNotificationParser {

    public static final String CHANNEL_BANK_APP = "bank_app";
    public static final String CHANNEL_EMAIL = "email";
    public static final String CHANNEL_OTHER = "other";

    // Paquetes conocidos de apps bancarias / tarjetas / billeteras en México
    private static final String[] BANK_PACKAGES = new String[]{
            "banorte", "amex", "americanexpress", "liverpool", "bbva", "bancomer",
            "citibanamex", "banamex", "santander", "hsbc", "scotiabank", "inbursa",
            "nu.", "nubank", "mercadopago", "heybanco", "bancoazteca", "azteca",
            "google.android.apps.walletnfcrel", "gms.tapandpay", "samsung.android.spay",
            "uala", "klar", "stori", "plata", "rappi", "spin", "albo", "finsus",
            "cetes", "gbm"
    };

    // Paquetes conocidos de clientes de correo electrónico
    private static final String[] EMAIL_PACKAGES = new String[]{
            "com.google.android.gm",
            "com.microsoft.office.outlook",
            "com.samsung.android.email",
            "com.yahoo.mobile.client.android.mail",
            "com.android.email",
            "com.readdle.spark",
            "ch.protonmail.android",
            "com.zoho.mail",
            "me.bluemail.mail",
            "com.fsck.k9",
            "com.apple.android"
    };

    // menciones de instituciones financieras requeridas cuando la alerta proviene de una app de correo
    private static final String[] BANK_MENTIONS_IN_TEXT = new String[]{
            "banorte", "bbva", "bancomer", "santander", "banamex", "citibanamex",
            "american express", "amex", "hsbc", "scotiabank", "inbursa", "nubank",
            "cuenta nu", "tarjeta nu", "mercado pago", "mercadopago", "hey banco",
            "heybanco", "banco azteca", "liverpool", "stori", "klar", "plata card",
            "spin by oxxo", "albo", "cetesdirecto", "cetes", "gbm", "spei",
            "edenred", "pluxee", "sivale"
    };

    // Montos en MXN como "$1,234.56", "$ 450", "MXN 99.50", "MN 1200.00", "importe: 500.00"
    private static final Pattern AMOUNT_PATTERN = Pattern.compile(
            "(?:\\$|mxn\\s*\\$?|m\\.n\\.\\s*\\$?|pesos\\s*|importe\\s*:?\\s*\\$?|monto\\s*:?\\s*\\$?)\\s*([0-9]{1,3}(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?|[0-9]+(?:\\.[0-9]{1,2})?)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern LAST4_PATTERN = Pattern.compile(
            "(?:terminaci[oó]n|tarjeta|cuenta|cta|\\*{2,4}|finalizada en)\\s*[:#*\\-]*\\s*([0-9]{4})\\b",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern MERCHANT_AFTER_EN = Pattern.compile(
            "(?:\\ben\\b|\\bcomercio\\b\\s*:?|\\bestablecimiento\\b\\s*:?)\\s+([A-Za-zÁÉÍÓÚáéíóúÑñ0-9&.*'\\- ]{2,42})",
            Pattern.CASE_INSENSITIVE);

    // Frases nominales bancarias que contienen "abono" o "deposito" pero NO significan ingreso recibido
    private static final String[] NEUTRALIZE_FALSE_INCOME_PHRASES = new String[]{
            "cuenta de deposito",
            "cuenta eje de deposito",
            "cuentas de deposito",
            "contrato de deposito",
            "producto de deposito",
            "cuenta de abono",
            "cuenta destino de abono",
            "clabe de abono",
            "banco de abono",
            "referencia de abono",
            "beneficiario del abono",
            "datos de abono",
            "sin abono",
            "abono a capital",
            "abono puntual",
            "bonificacion de puntos",
            "puntos banorte"
    };

    // Patrones fuertes de SALIDA / GASTO (+4 puntos cada coincidencia)
    private static final String[] STRONG_EXPENSE_PHRASES = new String[]{
            "compra aprobada", "compra realizada", "compra con", "compra en", "compra por",
            "se realizo un cargo", "se ha realizado un cargo", "cargo realizado", "cargo aplicado",
            "cargo a tu cuenta", "cargo en tu cuenta", "cargo a tu tarjeta", "cargo por",
            "notificacion de cargo", "aviso de cargo", "instruccion de cargo",
            "retiro de efectivo", "retiro sin tarjeta", "retiro en cajero", "retiro realizado", "se realizo un retiro",
            "pagaste", "pago realizado", "pago exitoso", "pago aplicado", "pago de servicio",
            "pago de impuestos", "realizaste un pago", "se realizo un pago", "pago en ", "pago a ",
            "enviaste", "transferencia enviada", "transferencia realizada", "traspaso enviado",
            "traspaso realizado", "traspaso a terceros", "envio de transferencia", "envio spei",
            "spei enviado", "orden de pago enviada", "instruccion de traspaso",
            "domiciliacion", "cobro automatico", "cobro realizado", "consumo realizado",
            "consumo por", "consumo en", "disposicion de efectivo", "retiro por"
    };

    // Palabras medias de SALIDA / GASTO (+2 puntos)
    private static final String[] MEDIUM_EXPENSE_WORDS = new String[]{
            "compra", "cargo", "retiro", "consumo", "cobro", "suscripcion",
            "aprobada", "aprobado", "autorizacion", "usaste", "gasto"
    };

    // Patrones fuertes de ENTRADA / INGRESO REAL (+4 puntos)
    private static final String[] STRONG_INCOME_PHRASES = new String[]{
            "recibiste un", "recibiste una", "recibiste $", "recibiste mxn", "recibiste transferencia",
            "recibiste dinero", "recibiste un pago", "recibiste un deposito", "recibiste un abono",
            "recibiste tu nomina", "has recibido",
            "transferencia recibida", "spei recibido", "deposito recibido", "abono recibido", "pago recibido",
            "pago de nomina", "deposito de nomina", "abono de nomina", "dispersion de nomina",
            "te transfirieron", "te depositaron", "te enviaron",
            "se abono a tu cuenta", "abono a tu cuenta", "abono en tu cuenta", "abono aplicado a tu cuenta",
            "deposito a tu cuenta", "deposito en tu cuenta", "se deposito en tu cuenta",
            "reembolso", "devolucion aprobada", "devolucion aplicada", "devolucion en tu"
    };

    // Palabras medias de ENTRADA / INGRESO (+1 punto, nunca le ganan a un verbo fuerte de cargo/envío)
    private static final String[] MEDIUM_INCOME_WORDS = new String[]{
            "abono", "abono por", "deposito", "deposito por", "rendimiento",
            "cashback", "acreditado", "bonificacion"
    };

    private static final String[] IGNORE_KEYWORDS = new String[]{
            "codigo de verificacion", "token", "otp", "clave dinamica",
            "iniciaste sesion", "inicio de sesion", "intento de acceso",
            "estado de cuenta disponible", "consulta tu estado de cuenta",
            "fecha limite de pago", "recordatorio de pago",
            "promocion exclusiva", "meses sin intereses en", "cashback disponible",
            "actualizacion de datos", "cambio de contrasena", "cambio de nip"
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

    public static boolean isEmailApp(String pkg) {
        if (pkg == null) return false;
        String lower = pkg.toLowerCase(Locale.US);
        for (String e : EMAIL_PACKAGES) {
            if (lower.contains(e)) return true;
        }
        return lower.contains(".mail") || lower.contains(".email") || lower.endsWith("gm");
    }

    public static String resolveSourceChannel(String pkg) {
        if (isLikelyBankApp(pkg)) return CHANNEL_BANK_APP;
        if (isEmailApp(pkg)) return CHANNEL_EMAIL;
        return CHANNEL_OTHER;
    }

    public static String normalizeText(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.US);
        s = s.replace("á", "a").replace("é", "e").replace("í", "i")
             .replace("ó", "o").replace("ú", "u").replace("ñ", "n");
        return s.replaceAll("\\s+", " ");
    }

    public static String detectBankBrand(String pkg, String normalizedFull) {
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.US);
        String t = normalizedFull == null ? "" : normalizedFull;
        if (p.contains("banorte") || t.contains("banorte")) return "banorte";
        if (p.contains("bbva") || p.contains("bancomer") || t.contains("bbva") || t.contains("bancomer")) return "bbva";
        if (p.contains("santander") || t.contains("santander")) return "santander";
        if (p.contains("banamex") || t.contains("banamex") || t.contains("citibanamex")) return "banamex";
        if (p.contains("amex") || p.contains("americanexpress") || t.contains("american express") || t.contains("amex")) return "amex";
        if (p.contains("nubank") || p.contains("nu.") || t.contains("nubank") || t.contains("cuenta nu") || t.contains("tarjeta nu")) return "nu";
        if (p.contains("hsbc") || t.contains("hsbc")) return "hsbc";
        if (p.contains("scotiabank") || t.contains("scotiabank")) return "scotiabank";
        if (p.contains("mercadopago") || t.contains("mercado pago") || t.contains("mercadopago")) return "mercadopago";
        if (p.contains("liverpool") || t.contains("liverpool")) return "liverpool";
        if (p.contains("heybanco") || t.contains("hey banco") || t.contains("heybanco")) return "heybanco";
        if (p.contains("azteca") || t.contains("banco azteca")) return "azteca";
        if (p.contains("inbursa") || t.contains("inbursa")) return "inbursa";
        if (p.contains("stori") || t.contains("stori")) return "stori";
        if (p.contains("klar") || t.contains("klar")) return "klar";
        if (p.contains("plata") || t.contains("plata card")) return "plata";
        if (p.contains("cetes") || t.contains("cetes")) return "cetes";
        if (p.contains("gbm") || t.contains("gbm")) return "gbm";
        return "";
    }

    public static String extractCardLast4(String text) {
        if (text == null || text.isEmpty()) return "";
        Matcher m = LAST4_PATTERN.matcher(text);
        if (m.find()) {
            String g = m.group(1);
            return g == null ? "" : g.trim();
        }
        return "";
    }

    public static boolean isOwnCreditCardPaymentText(String text) {
        String n = normalizeText(text);
        if (n.isEmpty()) return false;
        String[] phrases = new String[]{
                "pago de tarjetas de credito propias",
                "pago de tarjeta de credito propia",
                "tarjetas de credito propias",
                "tarjeta de credito propia",
                "pago de tarjetas propias",
                "pago tarjeta propia",
                "pago de tarjetas de credito",
                "pago de tarjeta de credito",
                "pago a tarjeta de credito",
                "pago tarjeta de credito",
                "pago de tdc",
                "pago a tdc",
                "pago tdc"
        };
        return containsAny(n, phrases);
    }

    public static String guessTargetCreditCard(String text) {
        String n = normalizeText(text);
        if (n.isEmpty()) return "";
        if (n.contains("gold") || n.contains("oro")) return "Banorte Gold";
        if (n.contains("amex") || n.contains("american express")) return "AMEX";
        if (n.contains("liverpool")) return "Liverpool TC";
        if (n.contains("clasica") || n.contains("clasic") || n.contains("classic")) return "Banorte Clásica";
        return "";
    }

    /**
     * Clasifica semánticamente si el texto corresponde a "gasto", "ingreso", o null (si no es movimiento claro).
     */
    public static String classifyMovementDirection(String fullText) {
        if (isOwnCreditCardPaymentText(fullText)) {
            return "gasto";
        }
        String clean = normalizeText(fullText);
        if (clean.isEmpty()) return null;

        // 1. Neutralizar frases nominales como "cuenta de depósito" o "cuenta de abono"
        for (String fp : NEUTRALIZE_FALSE_INCOME_PHRASES) {
            clean = clean.replace(fp, " ");
        }
        clean = clean.replaceAll("\\s+", " ").trim();

        // 2. Puntuación contextual de verbos de salida vs entrada
        int expenseScore = countMatches(clean, STRONG_EXPENSE_PHRASES) * 4
                + countMatches(clean, MEDIUM_EXPENSE_WORDS) * 2;
        int incomeScore = countMatches(clean, STRONG_INCOME_PHRASES) * 4
                + countMatches(clean, MEDIUM_INCOME_WORDS);

        // Regla especial: si un correo SPEI dice "realizaste una transferencia / cargo ... abono",
        // siempre es un gasto enviado por el usuario ( a menos que diga explícitamente "recibiste / spei recibido").
        if (containsAny(clean, new String[]{
                "se realizo un cargo", "cargo realizado", "cargo a tu cuenta", "cargo a tu tarjeta",
                "compra aprobada", "compra realizada", "retiro realizado", "retiro sin tarjeta",
                "transferencia enviada", "traspaso enviado", "spei enviado", "enviaste", "pagaste"
        }) && !containsAny(clean, new String[]{
                "transferencia recibida", "spei recibido", "deposito recibido", "abono recibido",
                "pago de nomina", "dispersion de nomina", "reembolso", "devolucion"
        })) {
            return "gasto";
        }

        if (expenseScore == 0 && incomeScore == 0) {
            return null;
        }
        if (expenseScore >= incomeScore) {
            return "gasto";
        }
        return "ingreso";
    }

    /**
     * Analiza una notificación entrante y devuelve un candidato estructurado o null si debe ignorarse.
     */
    public static JSONObject parse(String pkg, String appLabel, String title, String text) {
        if (pkg != null && pkg.toLowerCase(Locale.US).contains("finanzas.widget")) {
            return null;
        }

        String safeTitle = title == null ? "" : title.trim();
        String safeText = text == null ? "" : text.trim();
        String full = (safeTitle + " " + safeText).trim();
        if (full.length() < 8) return null;

        String normFull = normalizeText(full);

        // Ignorar OTPs, inicios de sesión, promociones y avisos informativos sin movimiento
        for (String ig : IGNORE_KEYWORDS) {
            if (normFull.contains(ig)) return null;
        }

        String sourceChannel = resolveSourceChannel(pkg);
        boolean knownBankApp = CHANNEL_BANK_APP.equals(sourceChannel);

        // Si proviene de correo u otra app no bancaria, exigir mención explícita de un banco/SPEI
        if (!knownBankApp && !containsAny(normFull, BANK_MENTIONS_IN_TEXT)) {
            return null;
        }

        String tipo = classifyMovementDirection(full);
        if (tipo == null) {
            return null;
        }

        // Extraer el monto principal de la operación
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

        boolean ownCardPay = isOwnCreditCardPaymentText(full);
        String bankBrand = detectBankBrand(pkg, normFull);
        String last4 = extractCardLast4(normFull);

        String desc;
        String metodoPago;
        String categoria;
        String tarjetaAbono = "";

        if (ownCardPay) {
            tipo = "gasto";
            categoria = "Tarjetas de Credito";
            metodoPago = "Nomina";
            tarjetaAbono = guessTargetCreditCard(full);
            desc = normFull.contains("propias") || normFull.contains("propia")
                    ? "Pago de tarjetas de crédito propias"
                    : "Pago de tarjeta de crédito";
        } else {
            desc = extractDescription(safeTitle, safeText, tipo, bankBrand);
            metodoPago = guessPaymentMethod(pkg, normFull, tipo, bankBrand);
            categoria = "ingreso".equals(tipo) ? "Ingreso" : guessCategory(normFull);
        }

        double roundedAmount = Math.round(amount * 100.0) / 100.0;
        String amountCentsKey = String.format(Locale.US, "%.2f", roundedAmount);
        // Huella transaccional cruzada (independiente de si vino por App Banorte o Gmail y de variaciones de título)
        String txFingerprint = (bankBrand.isEmpty() ? "bank" : bankBrand) + "|" + amountCentsKey;

        try {
            JSONObject obj = new JSONObject();
            String dedupKey = (pkg == null ? "" : pkg) + "|" + amountCentsKey + "|" + safeTitle;
            obj.put("id", "N-" + System.currentTimeMillis() + "-" + Math.abs(dedupKey.hashCode() % 10000));
            obj.put("dedupKey", dedupKey);
            obj.put("txFingerprint", txFingerprint);
            obj.put("sourceChannel", sourceChannel);
            obj.put("bankBrand", bankBrand);
            obj.put("cardLast4", last4);
            obj.put("pkg", pkg == null ? "" : pkg);
            obj.put("appLabel", appLabel == null ? "" : appLabel);
            obj.put("tipo", tipo);
            obj.put("monto", roundedAmount);
            obj.put("descripcion", desc);
            obj.put("categoria", categoria);
            obj.put("metodoPago", metodoPago);
            if (!tarjetaAbono.isEmpty()) {
                obj.put("tarjetaAbono", tarjetaAbono);
            }
            obj.put("rawTitle", safeTitle);
            obj.put("rawText", safeText);
            obj.put("fecha", FinanceStore.todayIso());
            obj.put("detectedAt", System.currentTimeMillis());
            return obj;
        } catch (JSONException e) {
            return null;
        }
    }

    private static String extractDescription(String title, String text, String tipo, String bankBrand) {
        String source = text.isEmpty() ? title : text;
        Matcher mm = MERCHANT_AFTER_EN.matcher(source);
        if (mm.find()) {
            String candidate = mm.group(1).trim();
            candidate = candidate.replaceAll("(?i)\\s+(por|con|el|la|tu|tarjeta|cuenta|terminaci[oó]n|por un monto|aprobada|el d[ií]a|fecha|hora|referencia).*$", "").trim();
            candidate = candidate.replaceAll("[.,;:]+$", "").trim();
            String candLower = normalizeText(candidate);
            // Evitar tomar "tu cuenta", "linea", "banca movil" como nombre de comercio
            if (candidate.length() >= 2 && candidate.length() <= 38
                    && !candLower.startsWith("tu cuenta")
                    && !candLower.startsWith("tu tarjeta")
                    && !candLower.equals("linea")
                    && !candLower.startsWith("banca ")) {
                return capitalize(candidate);
            }
        }
        // Limpiar encabezados genéricos de correos ("Servicio de Alertas Banorte", "Notificación Banorte")
        String cleanTitle = title.replaceAll("(?i)^(servicio de alertas|notificaci[oó]n|aviso|alerta)\\s*", "").trim();
        String fallback = !cleanTitle.isEmpty() && cleanTitle.length() <= 36 ? cleanTitle : source;
        if (fallback.length() > 38) fallback = fallback.substring(0, 38).trim() + "…";
        if (fallback.isEmpty()) {
            String brandCap = bankBrand.isEmpty() ? "" : (" " + capitalize(bankBrand));
            return ("ingreso".equals(tipo) ? "Abono" : "Cargo") + brandCap;
        }
        return fallback;
    }

    private static String guessPaymentMethod(String pkg, String normLower, String tipo, String bankBrand) {
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.US);
        if ("amex".equals(bankBrand) || normLower.contains("amex") || p.contains("amex")) {
            return "TC Amex";
        }
        if ("liverpool".equals(bankBrand) || normLower.contains("liverpool")) {
            return "Liverpool TC";
        }
        if (normLower.contains("vales") || normLower.contains("despensa") || normLower.contains("edenred")
                || normLower.contains("sivale") || normLower.contains("pluxee")) {
            return "Vales Despensa";
        }
        if (normLower.contains("gold") || normLower.contains("oro")) {
            return "TC Banorte Gold";
        }
        if (normLower.contains("clasica") || ("banorte".equals(bankBrand) && normLower.contains("tarjeta de credito"))
                || ("banorte".equals(bankBrand) && normLower.contains("t.c."))) {
            return "TC Banorte Clasic";
        }
        if ("ingreso".equals(tipo) || normLower.contains("nomina")
                || normLower.contains("debito") || normLower.contains("spei")
                || "banorte".equals(bankBrand)) {
            return "Nomina";
        }
        return "Efectivo";
    }

    private static String guessCategory(String normLower) {
        if (containsAny(normLower, new String[]{"gasolina", "pemex", "bp ", "shell", "mobil", "total ", "costco gas", "oxxo gas"})) {
            return "Transporte y Gasolina";
        }
        if (containsAny(normLower, new String[]{"oxxo", "soriana", "walmart", "heb", "costco", "chedraui", "7-eleven",
                "7eleven", "tacos", "pizza", "burger", "mcdonald", "starbucks", "cafe", "restaurante",
                "uber eats", "didi food", "rappi", "carniceria", "tortilla", "panaderia", "super"})) {
            return "Comida";
        }
        if (containsAny(normLower, new String[]{"cfe", "luz", "agua", "telcel", "at&t", "movistar", "izzi",
                "totalplay", "infinitum", "telmex", "internet", "netflix", "spotify", "disney", "hbo",
                "amazon prime", "youtube", "icloud", "google one", "mtto", "mantenimiento"})) {
            return "Servicios";
        }
        if (containsAny(normLower, new String[]{"farmacia", "guadalajara", "benavides", "similares", "san pablo",
                "hospital", "clinica", "doctor", "dentista", "laboratorio", "salud"})) {
            return "Salud";
        }
        if (containsAny(normLower, new String[]{"uber", "didi", "estacionamiento", "parquimetro", "caseta",
                "autozone", "taller", "llanta", "refaccion", "verificacion"})) {
            return "Transporte y Gasolina";
        }
        if (containsAny(normLower, new String[]{"cine", "cinepolis", "cinemex", "ticketmaster", "bar ", "antro",
                "boliche", "entretenimiento", "juego", "steam", "playstation", "xbox"})) {
            return "Entretenimiento";
        }
        if (containsAny(normLower, new String[]{"zara", "bershka", "pull", "h&m", "nike", "adidas", "ropa", "zapato"})) {
            return "Ropa";
        }
        if (containsAny(normLower, new String[]{"colegiatura", "escuela", "guarderia", "pediatra", "manutencion"})) {
            return "Hogar y Familia";
        }
        if (containsAny(normLower, new String[]{"cetes", "gbm", "inversion"})) {
            return "Inversión";
        }
        return "Comida";
    }

    private static int countMatches(String haystack, String[] needles) {
        int count = 0;
        for (String n : needles) {
            if (haystack.contains(n)) count++;
        }
        return count;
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
