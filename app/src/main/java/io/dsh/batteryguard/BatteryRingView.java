package io.dsh.batteryguard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/** Compact circular battery gauge used by the settings-style home screen. */
public class BatteryRingView extends View {
    private static final int COLOR_TRACK = 0xFF285647;
    private static final int COLOR_TEXT = 0xFFF7FFFA;
    private static final int COLOR_LABEL = 0xFFB7D9C9;
    private static final int COLOR_WARN = 0xFFFFD166;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint percentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arcBounds = new RectF();

    private SweepGradient gradient;
    private float cx;
    private float cy;
    private float radius;
    private int percent = -1;
    private boolean charging;
    private int threshold = GuardPrefs.DEFAULT_THRESHOLD;

    public BatteryRingView(Context context) {
        super(context);
        init();
    }

    public BatteryRingView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public BatteryRingView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        float density = getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(dp(15));
        trackPaint.setColor(COLOR_TRACK);

        progressPaint.setStyle(Paint.Style.STROKE);
        progressPaint.setStrokeWidth(dp(15));
        progressPaint.setStrokeCap(Paint.Cap.ROUND);

        Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        numberPaint.setColor(COLOR_TEXT);
        numberPaint.setTextSize(sp(54));
        numberPaint.setTypeface(medium);
        numberPaint.setTextAlign(Paint.Align.LEFT);

        percentPaint.setColor(COLOR_TEXT);
        percentPaint.setTextSize(sp(22));
        percentPaint.setTypeface(medium);
        percentPaint.setTextAlign(Paint.Align.LEFT);

        labelPaint.setColor(COLOR_LABEL);
        labelPaint.setTextSize(sp(12.5f));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setLetterSpacing(0.08f);

        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        updateAccessibilityLabel();
    }

    public void setBatteryState(int newPercent, boolean isCharging) {
        if (percent == newPercent && charging == isCharging) {
            return;
        }
        percent = newPercent;
        charging = isCharging;
        updateAccessibilityLabel();
        invalidate();
    }

    public void setThreshold(int newThreshold) {
        if (threshold != newThreshold) {
            threshold = newThreshold;
            invalidate();
        }
    }

    private void updateAccessibilityLabel() {
        String value = percent < 0 ? "正在读取电量" : "当前电量 " + percent + "%";
        setContentDescription(value + (charging ? "，正在充电" : ""));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desired = Math.round(dp(204));
        int width = resolveSize(desired, widthMeasureSpec);
        int height = resolveSize(desired, heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cx = w / 2f;
        cy = h / 2f;
        radius = Math.min(w, h) / 2f - dp(15) / 2f - dp(3);
        arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius);
        gradient = new SweepGradient(cx, cy,
                new int[]{0xFF63DEA1, 0xFFB4F5D2, 0xFF63DEA1},
                new float[]{0f, 0.55f, 1f});
        Matrix matrix = new Matrix();
        matrix.setRotate(-90f, cx, cy);
        gradient.setLocalMatrix(matrix);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawCircle(cx, cy, radius, trackPaint);

        boolean warning = percent >= 0 && percent <= threshold && !charging;
        int arcColor = warning ? COLOR_WARN : COLOR_TEXT;

        if (percent > 0) {
            float sweep = Math.max(4f, 360f * Math.min(percent, 100) / 100f);
            if (warning) {
                progressPaint.setShader(null);
                progressPaint.setColor(COLOR_WARN);
            } else if (gradient != null) {
                progressPaint.setShader(gradient);
            }
            canvas.drawArc(arcBounds, -90f, sweep, false, progressPaint);
        }

        String number = percent < 0 ? "--" : String.valueOf(percent);
        numberPaint.setColor(arcColor);
        percentPaint.setColor(arcColor);
        float numberWidth = numberPaint.measureText(number);
        float percentWidth = percent < 0 ? 0f : percentPaint.measureText("%");
        float gap = percent < 0 ? 0f : dp(1);
        float totalWidth = numberWidth + gap + percentWidth;
        float startX = cx - totalWidth / 2f;
        float centerY = cy - dp(8);
        Paint.FontMetrics numberMetrics = numberPaint.getFontMetrics();
        float numberBaseline = centerY - (numberMetrics.ascent + numberMetrics.descent) / 2f;
        canvas.drawText(number, startX, numberBaseline, numberPaint);
        if (percent >= 0) {
            canvas.drawText("%", startX + numberWidth + gap, numberBaseline - dp(1), percentPaint);
        }
        canvas.drawText(charging ? "正在充电" : "当前电量", cx, cy + dp(32), labelPaint);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }
}
