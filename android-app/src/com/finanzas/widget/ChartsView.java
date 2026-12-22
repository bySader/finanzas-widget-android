package com.finanzas.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure native anti-aliased Canvas charts for Mis Finanzas v1.0.2.
 * Lightweight, zero external dependencies, 100% API 23+ compatible.
 */
public class ChartsView {

    public static final int[] PALETTE = new int[]{
            Color.parseColor("#10B981"), // Emerald
            Color.parseColor("#38BDF8"), // Sky
            Color.parseColor("#F59E0B"), // Amber
            Color.parseColor("#FB7185"), // Coral Rose
            Color.parseColor("#818CF8"), // Soft Indigo
            Color.parseColor("#64748B")  // Slate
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
            float stroke = dp(ctx, 18);

            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeWidth(stroke);
            arcPaint.setStrokeCap(Paint.Cap.BUTT);

            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(stroke);
            trackPaint.setColor(Color.parseColor("#1A2330"));

            titlePaint.setColor(Color.parseColor("#F8FAFC"));
            titlePaint.setTextAlign(Paint.Align.CENTER);
            titlePaint.setTypeface(Typeface.DEFAULT_BOLD);
            titlePaint.setTextSize(sp(ctx, 17));

            subPaint.setColor(Color.parseColor("#8B98A9"));
            subPaint.setTextAlign(Paint.Align.CENTER);
            subPaint.setTypeface(Typeface.DEFAULT_BOLD);
            subPaint.setTextSize(sp(ctx, 9.5f));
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
            float pad = arcPaint.getStrokeWidth() * 0.7f;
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
            canvas.drawText(centerValue, cx, cy + dp(getContext(), 13), titlePaint);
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

        private List<BarPoint> points = new ArrayList<>();

        public DailyBarChartView(Context ctx) {
            super(ctx);
            barPaint.setStyle(Paint.Style.FILL);

            avgPaint.setStyle(Paint.Style.STROKE);
            avgPaint.setStrokeWidth(dp(ctx, 1));
            avgPaint.setColor(Color.parseColor("#334155"));
            avgPaint.setPathEffect(new DashPathEffect(new float[]{dp(ctx, 4), dp(ctx, 4)}, 0));

            labelPaint.setColor(Color.parseColor("#64748B"));
            labelPaint.setTextAlign(Paint.Align.CENTER);
            labelPaint.setTextSize(sp(ctx, 10));

            valPaint.setColor(Color.parseColor("#CBD5E1"));
            valPaint.setTextAlign(Paint.Align.CENTER);
            valPaint.setTypeface(Typeface.DEFAULT_BOLD);
            valPaint.setTextSize(sp(ctx, 9.5f));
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
                canvas.drawText("Sin datos de gastos diarios aún", w / 2f, h / 2f, labelPaint);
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

            // Average hairline
            float avgY = baseLine - (float) ((avg / maxVal) * usableH);
            canvas.drawLine(sidePad, avgY, w - sidePad, avgY, avgPaint);

            float slotW = (w - 2 * sidePad) / points.size();
            float barW = Math.min(dp(getContext(), 22), slotW * 0.58f);
            float radius = dp(getContext(), 6);

            for (int i = 0; i < points.size(); i++) {
                BarPoint p = points.get(i);
                float cx = sidePad + slotW * i + slotW / 2f;
                float bh = (float) Math.max(dp(getContext(), 4), (p.value / maxVal) * usableH);
                barRect.set(cx - barW / 2f, baseLine - bh, cx + barW / 2f, baseLine);

                if (i == maxIdx) {
                    barPaint.setColor(Color.parseColor("#FB7185")); // highlight peak day
                } else {
                    barPaint.setColor(Color.parseColor("#10B981"));
                }
                canvas.drawRoundRect(barRect, radius, radius, barPaint);

                canvas.drawText(p.label, cx, h - dp(getContext(), 6), labelPaint);
                if (i == maxIdx || points.size() <= 6) {
                    String compact = p.value >= 1000
                            ? String.format("$%.1fk", p.value / 1000.0)
                            : String.format("$%.0f", p.value);
                    canvas.drawText(compact, cx, barRect.top - dp(getContext(), 5), valPaint);
                }
            }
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
