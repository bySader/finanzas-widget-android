package com.finanzas.widget;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.widget.TextView;

/**
 * Design system tokens ("Norte") with Light and Dark modes, static IBM Plex font cache,
 * and tabular-nums helper. 100% compatible with minSdk 23 / Java 8.
 */
public class NorteTheme {

    public final boolean dark;
    public final int bg;
    public final int surface;
    public final int surface2;
    public final int ink;
    public final int ink2;
    public final int muted;
    public final int line;
    public final int lineStrong;
    public final int primary;
    public final int primarySoft;
    public final int onPrimary;
    public final int accent;
    public final int accentInk;
    public final int accentSoft;
    public final int positive;
    public final int positiveSoft;
    public final int negative;
    public final int negativeSoft;
    public final int hero;
    public final int heroFg;
    public final int heroMuted;
    public final int heroUp;
    public final int heroUpBg;
    public final int heroDot;
    public final int heroSparkLine;
    public final int heroSparkArea;
    public final int[] chartPalette;

    private static Typeface fontRegular;
    private static Typeface fontMedium;
    private static Typeface fontSemiBold;
    private static Typeface fontMonoRegular;
    private static Typeface fontMonoMedium;
    private static boolean fontsLoaded = false;

    private NorteTheme(boolean dark) {
        this.dark = dark;
        if (dark) {
            bg = Color.parseColor("#070C17");
            surface = Color.parseColor("#0F1829");
            surface2 = Color.parseColor("#18253C");
            ink = Color.parseColor("#F1F5F9");
            ink2 = Color.parseColor("#CBD5E1");
            muted = Color.parseColor("#94A3B8");
            line = Color.parseColor("#22314B");
            lineStrong = Color.parseColor("#33456A");
            primary = Color.parseColor("#8AA6FF");
            primarySoft = Color.parseColor("#1B2A48");
            onPrimary = Color.parseColor("#070C17");
            accent = Color.parseColor("#E0B25C");
            accentInk = Color.parseColor("#1A1205");
            accentSoft = Color.parseColor("#2A2417");
            positive = Color.parseColor("#4FD1A1");
            positiveSoft = Color.parseColor("#102C26");
            negative = Color.parseColor("#F58C8C");
            negativeSoft = Color.parseColor("#331B1D");
            hero = Color.parseColor("#16233C");
            heroFg = Color.parseColor("#F8FAFC");
            heroMuted = Color.argb(173, 248, 250, 252); // 0.68
            heroUp = Color.parseColor("#6EE7B7");
            heroUpBg = Color.argb(33, 110, 231, 183);   // 0.13
            heroDot = Color.parseColor("#E0B25C");
            heroSparkLine = Color.argb(199, 248, 250, 252); // 0.78
            heroSparkArea = Color.argb(20, 248, 250, 252);  // ~0.08
            chartPalette = new int[]{
                    Color.parseColor("#8AA6FF"),
                    Color.parseColor("#4FD1A1"),
                    Color.parseColor("#E0B25C"),
                    Color.parseColor("#F58C8C"),
                    Color.parseColor("#64748B")
            };
        } else {
            bg = Color.parseColor("#F3F5F9");
            surface = Color.parseColor("#FFFFFF");
            surface2 = Color.parseColor("#E9EDF3");
            ink = Color.parseColor("#0F172A");
            ink2 = Color.parseColor("#334155");
            muted = Color.parseColor("#5A6B82");
            line = Color.parseColor("#E1E7EF");
            lineStrong = Color.parseColor("#CBD5E1");
            primary = Color.parseColor("#1E3A8A");
            primarySoft = Color.parseColor("#E3EAFB");
            onPrimary = Color.parseColor("#FFFFFF");
            accent = Color.parseColor("#A16207");
            accentInk = Color.parseColor("#FFFFFF");
            accentSoft = Color.parseColor("#F7EDD6");
            positive = Color.parseColor("#047857");
            positiveSoft = Color.parseColor("#E1F3EC");
            negative = Color.parseColor("#B91C1C");
            negativeSoft = Color.parseColor("#FBE8E8");
            hero = Color.parseColor("#0F172A");
            heroFg = Color.parseColor("#F8FAFC");
            heroMuted = Color.argb(173, 248, 250, 252); // 0.68
            heroUp = Color.parseColor("#6EE7B7");
            heroUpBg = Color.argb(33, 110, 231, 183);   // 0.13
            heroDot = Color.parseColor("#E0B25C");
            heroSparkLine = Color.argb(199, 248, 250, 252); // 0.78
            heroSparkArea = Color.argb(20, 248, 250, 252);  // ~0.08
            chartPalette = new int[]{
                    Color.parseColor("#1E3A8A"),
                    Color.parseColor("#047857"),
                    Color.parseColor("#A16207"),
                    Color.parseColor("#B91C1C"),
                    Color.parseColor("#5A6B82")
            };
        }
    }

    public static NorteTheme of(Context ctx) {
        ensureFonts(ctx);
        String mode = FinanceStore.getThemeMode(ctx);
        boolean isDark;
        if ("light".equals(mode)) {
            isDark = false;
        } else if ("system".equals(mode)) {
            int uiMode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            isDark = (uiMode == Configuration.UI_MODE_NIGHT_YES);
        } else {
            isDark = true; // default: "dark"
        }
        return new NorteTheme(isDark);
    }

    public static synchronized void ensureFonts(Context ctx) {
        if (fontsLoaded || ctx == null) return;
        fontsLoaded = true;
        fontRegular = loadAssetFont(ctx, "fonts/IBMPlexSans-Regular.ttf", Typeface.DEFAULT);
        fontMedium = loadAssetFont(ctx, "fonts/IBMPlexSans-Medium.ttf", Typeface.DEFAULT);
        fontSemiBold = loadAssetFont(ctx, "fonts/IBMPlexSans-SemiBold.ttf", Typeface.DEFAULT_BOLD);
        fontMonoRegular = loadAssetFont(ctx, "fonts/IBMPlexMono-Regular.ttf", Typeface.MONOSPACE);
        fontMonoMedium = loadAssetFont(ctx, "fonts/IBMPlexMono-Medium.ttf", Typeface.MONOSPACE);
    }

    private static Typeface loadAssetFont(Context ctx, String path, Typeface fallback) {
        try {
            return Typeface.createFromAsset(ctx.getAssets(), path);
        } catch (Exception e) {
            return fallback;
        }
    }

    public static Typeface sansRegular(Context ctx) {
        ensureFonts(ctx);
        return fontRegular != null ? fontRegular : Typeface.DEFAULT;
    }

    public static Typeface sansMedium(Context ctx) {
        ensureFonts(ctx);
        return fontMedium != null ? fontMedium : Typeface.DEFAULT;
    }

    public static Typeface sansSemiBold(Context ctx) {
        ensureFonts(ctx);
        return fontSemiBold != null ? fontSemiBold : Typeface.DEFAULT_BOLD;
    }

    public static Typeface monoRegular(Context ctx) {
        ensureFonts(ctx);
        return fontMonoRegular != null ? fontMonoRegular : Typeface.MONOSPACE;
    }

    public static Typeface monoMedium(Context ctx) {
        ensureFonts(ctx);
        return fontMonoMedium != null ? fontMonoMedium : Typeface.MONOSPACE;
    }

    public static void applyTabular(TextView tv) {
        if (tv != null && Build.VERSION.SDK_INT >= 21) {
            tv.setFontFeatureSettings("tnum");
        }
    }

    @SuppressWarnings("deprecation")
    public void applySystemBars(Window window) {
        if (window == null || Build.VERSION.SDK_INT < 21) return;
        window.setStatusBarColor(bg);
        window.setNavigationBarColor(dark ? surface : bg);
        View decor = window.getDecorView();
        if (decor != null && Build.VERSION.SDK_INT >= 23) {
            int flags = decor.getSystemUiVisibility();
            if (!dark) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                if (!dark) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                } else {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    public int alphaColor(int color, int alpha255) {
        return Color.argb(Math.max(0, Math.min(255, alpha255)),
                Color.red(color), Color.green(color), Color.blue(color));
    }
}
