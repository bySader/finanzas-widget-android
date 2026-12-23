package com.finanzas.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure native anti-aliased Canvas charts for Mis Finanzas ("Norte" design system).
 * Includes DonutChartView, DailyBarChartView, SparklineView, ProgressRingView, and WeeklyBarChartView.
 * Lightweight, zero external dependencies, 100% API 23+ compatible.
 */
public class ChartsView {

    public static final int[] PALETTE = new int[]{
            Color.parseColor("#8AA6FF"),
            Color.parseColor("#4FD1A1"),
            Color.parseColor("#E0B25C"),
            Color.parseColor("#F58C8C"),
            Color.parseColor("#64748B")
    };

    public static class Slice {
        public final String label;
        public final double value;
        public final int color;

        public Slice(String label, double value, int color) {
            this.label = label;
            this.value = value;
            this.color = color;
        }
    }

    public static class BarPoint {
        public final String label;
        public final double value;

        public BarPoint(String label, double value) {
            this.label = label;
            this.value = value;
        }
    }

    /**
     * Minimalist Donut Chart with centered KPI text and crisp segment gaps.
     */
    public static class DonutChartView extends View {
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();

        private List<Slice> slices = new ArrayList<>();
        private String centerValue = "$0";
        private String centerLabel = "GASTADO";

        public DonutChartView(Context ctx) {
            super(ctx);
            float stroke = dp(ctx, 16);

            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeWidth(stroke);
            arcPaint.setStrokeCap(Paint.Cap.BUTT);

            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(stroke);
            trackPaint.setColor(Color.parseColor("#18253C"));

            titlePaint.setColor(Color.parseColor("#F1F5F9"));
            titlePaint.setTextAlign(Paint.Align.CENTER);
            titlePaint.setTypeface(NorteTheme.sansSemiBold(ctx));
            titlePaint.setTextSize(sp(ctx, 16));
            applyPaintTabular(titlePaint);

            subPaint.setColor(Color.parseColor("#94A3B8"));
            subPaint.setTextAlign(Paint.Align.CENTER);
            subPaint.setTypeface(NorteTheme.monoMedium(ctx));
            subPaint.setTextSize(sp(ctx, 9));
        }

        public void applyTheme(NorteTheme t) {
            trackPaint.setColor(t.surface2);
            titlePaint.setColor(t.ink);
            subPaint.setColor(t.muted);
            invalidate();
        }

        public void setData(List<Slice> data, String centerVal, String centerLbl) {
            this.slices = data != null ? data : new ArrayList<Slice>();
            this.centerValue = centerVal != null ? centerVal : "$0";
            this.centerLabel = centerLbl != null ? centerLbl : "GASTADO";
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float size = Math.min(w, h);
            float pad = arcPaint.getStrokeWidth() * 0.65f;
            float left = (w - size) / 2f + pad;
            float top = (h - size) / 2f + pad;
            oval.set(left, top, left + size - 2 * pad, top + size - 2 * pad);

            canvas.drawArc(oval, 0, 360, false, trackPaint);

            double total = 0;
            for (Slice s : slices) {
                if (s.value > 0) total += s.value;
            }

            if (total > 0) {
                float gap = slices.size() > 1 ? 3.2f : 0f;
                float start = -90f;
                for (Slice s : slices) {
                    if (s.value <= 0) continue;
                    float sweep = (float) ((s.value / total) * 360.0);
                    float drawSweep = Math.max(1.5f, sweep - gap);
                    arcPaint.setColor(s.color);
                    canvas.drawArc(oval, start + gap / 2f, drawSweep, false, arcPaint);
                    start += sweep;
                }
            }

            float cx = w / 2f;
            float cy = h / 2f;
            canvas.drawText(centerLabel, cx, cy - dp(getContext(), 7), subPaint);
            canvas.drawText(centerValue, cx, cy + dp(getContext(), 12), titlePaint);
        }
    }

    /**
     * Minimalist vertical rounded-top Bar Chart with subtle dashed average line.
     */
    public static class DailyBarChartView extends View {
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint avgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint valPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF barRect = new RectF();

        private int normalColor = Color.parseColor("#8AA6FF");
        private int peakColor = Color.parseColor("#E0B25C");
        private List<BarPoint> points = new ArrayList<>();

        public DailyBarChartView(Context ctx) {
            super(ctx);
            barPaint.setStyle(Paint.Style.FILL);

            avgPaint.setStyle(Paint.Style.STROKE);
            avgPaint.setStrokeWidth(dp(ctx, 1));
            avgPaint.setColor(Color.parseColor("#33456A"));
            avgPaint.setPathEffect(new DashPathEffect(new float[]{dp(ctx, 4), dp(ctx, 4)}, 0));

            labelPaint.setColor(Color.parseColor("#94A3B8"));
            labelPaint.setTextAlign(Paint.Align.CENTER);
            labelPaint.setTypeface(NorteTheme.sansMedium(ctx));
            labelPaint.setTextSize(sp(ctx, 10));
            applyPaintTabular(labelPaint);

            valPaint.setColor(Color.parseColor("#CBD5E1"));
            valPaint.setTextAlign(Paint.Align.CENTER);
            valPaint.setTypeface(NorteTheme.sansSemiBold(ctx));
            valPaint.setTextSize(sp(ctx, 9.5f));
            applyPaintTabular(valPaint);
        }

        public void applyTheme(NorteTheme t, int barCol, int highlightCol) {
            normalColor = barCol;
            peakColor = highlightCol;
            avgPaint.setColor(t.lineStrong);
            labelPaint.setColor(t.muted);
            valPaint.setColor(t.ink2);
            invalidate();
        }

        public void setData(List<BarPoint> data) {
            this.points = data != null ? data : new ArrayList<BarPoint>();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (points.isEmpty()) {
                labelPaint.setTextSize(sp(getContext(), 12));
                canvas.drawText("Sin datos diarios para este periodo", w / 2f, h / 2f, labelPaint);
                return;
            }
            labelPaint.setTextSize(sp(getContext(), 10));

            double maxVal = 1;
            double sum = 0;
            int maxIdx = 0;
            for (int i = 0; i < points.size(); i++) {
                double v = points.get(i).value;
                sum += v;
                if (v > maxVal) {
                    maxVal = v;
                    maxIdx = i;
                }
            }
            double avg = sum / points.size();

            float topPad = dp(getContext(), 20);
            float bottomPad = dp(getContext(), 24);
            float sidePad = dp(getContext(), 8);
            float usableH = Math.max(10f, h - topPad - bottomPad);
            float baseLine = h - bottomPad;

            float avgY = baseLine - (float) ((avg / maxVal) * usableH);
            canvas.drawLine(sidePad, avgY, w - sidePad, avgY, avgPaint);

            float slotW = (w - 2 * sidePad) / points.size();
            float barW = Math.min(dp(getContext(), 24), slotW * 0.56f);
            float radius = dp(getContext(), 6);

            for (int i = 0; i < points.size(); i++) {
                BarPoint p = points.get(i);
                float cx = sidePad + slotW * i + slotW / 2f;
                float bh = (float) Math.max(dp(getContext(), 4), (p.value / maxVal) * usableH);
                barRect.set(cx - barW / 2f, baseLine - bh, cx + barW / 2f, baseLine);

                barPaint.setColor(i == maxIdx ? peakColor : normalColor);
                canvas.drawRoundRect(barRect, radius, radius, barPaint);

                canvas.drawText(p.label, cx, h - dp(getContext(), 6), labelPaint);
                if (i == maxIdx || points.size() <= 6) {
                    String compact = p.value >= 1000
                            ? String.format(java.util.Locale.US, "$%.1fk", p.value / 1000.0)
                            : String.format(java.util.Locale.US, "$%.0f", p.value);
                    canvas.drawText(compact, cx, barRect.top - dp(getContext(), 5), valPaint);
                }
            }
        }
    }

    /**
     * Norte Hero Sparkline: thin crisp polyline, subtle translucent area fill, and amber end dot.
     */
    public static class SparklineView extends View {
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path linePath = new Path();
        private final Path areaPath = new Path();
        private double[] values = new double[0];

        public SparklineView(Context ctx) {
            super(ctx);
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeWidth(dp(ctx, 1.8f));
            linePaint.setStrokeCap(Paint.Cap.ROUND);
            linePaint.setStrokeJoin(Paint.Join.ROUND);
            linePaint.setColor(Color.argb(199, 248, 250, 252));

            areaPaint.setStyle(Paint.Style.FILL);
            areaPaint.setColor(Color.argb(20, 248, 250, 252));

            dotPaint.setStyle(Paint.Style.FILL);
            dotPaint.setColor(Color.parseColor("#E0B25C"));
        }

        public void applyTheme(NorteTheme t) {
            linePaint.setColor(t.heroSparkLine);
            areaPaint.setColor(t.heroSparkArea);
            dotPaint.setColor(t.heroDot);
            invalidate();
        }

        public void setData(double[] data) {
            this.values = data != null ? data : new double[0];
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0 || values == null || values.length < 2) {
                return;
            }

            double min = values[0];
            double max = values[0];
            for (double v : values) {
                if (v < min) min = v;
                if (v > max) max = v;
            }
            double span = max - min;
            if (span < 1e-6) {
                span = 1.0;
                min -= 0.5;
            }

            float padTop = dp(getContext(), 6);
            float padBottom = dp(getContext(), 4);
            float padLeft = dp(getContext(), 2);
            float padRight = dp(getContext(), 6);
            float usableW = Math.max(1f, w - padLeft - padRight);
            float usableH = Math.max(1f, h - padTop - padBottom);

            linePath.reset();
            areaPath.reset();

            float lastX = padLeft;
            float lastY = h - padBottom;
            for (int i = 0; i < values.length; i++) {
                float x = padLeft + (usableW * i) / (values.length - 1);
                float norm = (float) ((values[i] - min) / span);
                float y = (h - padBottom) - norm * usableH;
                if (i == 0) {
                    linePath.moveTo(x, y);
                    areaPath.moveTo(x, h);
                    areaPath.lineTo(x, y);
                } else {
                    linePath.lineTo(x, y);
                    areaPath.lineTo(x, y);
                }
                lastX = x;
                lastY = y;
            }
            areaPath.lineTo(lastX, h);
            areaPath.close();

            canvas.drawPath(areaPath, areaPaint);
            canvas.drawPath(linePath, linePaint);
            canvas.drawCircle(lastX, lastY, dp(getContext(), 3.6f), dotPaint);
        }
    }

    /**
     * Norte Savings Goal Ring (72x72dp, stroke 7dp, rotated -90 deg, centered percentage).
     */
    public static class ProgressRingView extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint valPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private float progressPct = 0f;

        public ProgressRingView(Context ctx) {
            super(ctx);
            float stroke = dp(ctx, 7);

            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(stroke);
            trackPaint.setColor(Color.parseColor("#18253C"));

            valPaint.setStyle(Paint.Style.STROKE);
            valPaint.setStrokeWidth(stroke);
            valPaint.setStrokeCap(Paint.Cap.ROUND);
            valPaint.setColor(Color.parseColor("#8AA6FF"));

            textPaint.setColor(Color.parseColor("#F1F5F9"));
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(NorteTheme.sansSemiBold(ctx));
            textPaint.setTextSize(sp(ctx, 13));
            applyPaintTabular(textPaint);
        }

        public void applyTheme(NorteTheme t, int strokeColor) {
            trackPaint.setColor(t.surface2);
            valPaint.setColor(strokeColor);
            textPaint.setColor(t.ink);
            invalidate();
        }

        public void setProgressPct(float pct) {
            this.progressPct = Math.max(0f, Math.min(100f, pct));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float size = Math.min(w, h);
            float pad = trackPaint.getStrokeWidth() * 0.6f;
            float left = (w - size) / 2f + pad;
            float top = (h - size) / 2f + pad;
            oval.set(left, top, left + size - 2 * pad, top + size - 2 * pad);

            canvas.drawArc(oval, 0, 360, false, trackPaint);
            if (progressPct > 0f) {
                float sweep = (progressPct / 100f) * 360f;
                canvas.drawArc(oval, -90f, Math.max(4f, sweep), false, valPaint);
            }

            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float textY = h / 2f - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(Math.round(progressPct) + "%", w / 2f, textY, textPaint);
        }
    }

    /**
     * Norte 4-week Bar Chart (Sem 1 .. Sem 4), highlighting current week in accent amber.
     */
    public static class WeeklyBarChartView extends View {
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint valPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF barRect = new RectF();

        private double[] totals = new double[]{0, 0, 0, 0};
        private String[] labels = new String[]{"Sem 1", "Sem 2", "Sem 3", "Sem 4"};
        private int currentIdx = 3;
        private int primaryCol = Color.parseColor("#8AA6FF");
        private int currentCol = Color.parseColor("#E0B25C");

        public WeeklyBarChartView(Context ctx) {
            super(ctx);
            barPaint.setStyle(Paint.Style.FILL);

            valPaint.setColor(Color.parseColor("#94A3B8"));
            valPaint.setTextAlign(Paint.Align.CENTER);
            valPaint.setTypeface(NorteTheme.sansMedium(ctx));
            valPaint.setTextSize(sp(ctx, 11));
            applyPaintTabular(valPaint);

            labelPaint.setColor(Color.parseColor("#94A3B8"));
            labelPaint.setTextAlign(Paint.Align.CENTER);
            labelPaint.setTypeface(NorteTheme.sansMedium(ctx));
            labelPaint.setTextSize(sp(ctx, 11));
        }

        public void applyTheme(NorteTheme t, int mainCol, int highlightCol) {
            primaryCol = mainCol;
            currentCol = highlightCol;
            valPaint.setColor(t.muted);
            labelPaint.setColor(t.muted);
            invalidate();
        }

        public void setData(double[] weekTotals, int activeWeekIdx) {
            if (weekTotals != null && weekTotals.length == 4) {
                this.totals = weekTotals;
            }
            this.currentIdx = Math.max(0, Math.min(3, activeWeekIdx));
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            double maxVal = 1;
            for (double v : totals) {
                if (v > maxVal) maxVal = v;
            }

            float topPad = dp(getContext(), 20);
            float bottomPad = dp(getContext(), 24);
            float usableH = Math.max(12f, h - topPad - bottomPad);
            float baseLine = h - bottomPad;
            float slotW = w / 4f;
            float barW = Math.min(dp(getContext(), 28), slotW * 0.45f);
            float radius = dp(getContext(), 7);

            for (int i = 0; i < 4; i++) {
                float cx = slotW * i + slotW / 2f;
                double val = Math.max(0, totals[i]);
                float bh = (float) Math.max(dp(getContext(), 6), (val / maxVal) * usableH);
                barRect.set(cx - barW / 2f, baseLine - bh, cx + barW / 2f, baseLine);

                barPaint.setColor(i == currentIdx ? currentCol : primaryCol);
                canvas.drawRoundRect(barRect, radius, radius, barPaint);

                String compact = val >= 1000
                        ? String.format(java.util.Locale.US, "$%.1fk", val / 1000.0)
                        : String.format(java.util.Locale.US, "$%.0f", val);
                canvas.drawText(compact, cx, barRect.top - dp(getContext(), 6), valPaint);
                canvas.drawText(labels[i], cx, h - dp(getContext(), 5), labelPaint);
            }
        }
    }

    private static void applyPaintTabular(Paint p) {
        if (Build.VERSION.SDK_INT >= 21) {
            p.setFontFeatureSettings("tnum");
        }
    }

    private static float dp(Context ctx, float val) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, val, ctx.getResources().getDisplayMetrics());
    }

    private static float sp(Context ctx, float val) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, val, ctx.getResources().getDisplayMetrics());
    }
}
