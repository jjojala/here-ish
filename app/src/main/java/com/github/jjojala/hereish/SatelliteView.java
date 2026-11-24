package com.github.jjojala.hereish;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.github.jjojala.hereish.nmea.Satellite;

import java.util.Collections;
import java.util.List;

/** Bar chart of signal strength per satellite; filled bars are used in the solution. */
public class SatelliteView extends View {
    private static final int MAX_SNR = 55;
    private static final float MIN_SLOT_DP = 24f;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<Satellite> satellites = Collections.emptyList();

    public SatelliteView(Context context, AttributeSet attrs) {
        super(context, attrs);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeWidth(3f * getResources().getDisplayMetrics().density);
    }

    public void setSatellites(List<Satellite> satellites) {
        boolean resized = satellites.size() != this.satellites.size();
        this.satellites = satellites;
        if (resized) {
            requestLayout();
        }
        invalidate();
    }

    // Wide enough for every satellite; inside a HorizontalScrollView the excess scrolls.
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int needed = (int) (satellites.size() * MIN_SLOT_DP
                * getResources().getDisplayMetrics().density);
        setMeasuredDimension(Math.max(needed, getDefaultSize(0, widthSpec)),
                getDefaultSize(0, heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (satellites.isEmpty()) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        float label = 11f * density;
        paint.setTextSize(label);
        float slot = (float) getWidth() / satellites.size();
        float barWidth = Math.min(slot * 0.7f, 28f * density);
        float chartBottom = getHeight() - label * 1.5f;
        float chartHeight = chartBottom - label;
        for (int i = 0; i < satellites.size(); i++) {
            Satellite s = satellites.get(i);
            float center = slot * (i + 0.5f);
            float height = s.snr <= 0 ? 2f * density
                    : chartHeight * Math.min(s.snr, MAX_SNR) / MAX_SNR;
            paint.setColor(color(s.constellation));
            paint.setStyle(s.used ? Paint.Style.FILL : Paint.Style.STROKE);
            canvas.drawRect(center - barWidth / 2, chartBottom - height,
                    center + barWidth / 2, chartBottom, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawText(String.valueOf(s.id), center, getHeight() - label * 0.4f, paint);
            if (s.snr > 0) {
                canvas.drawText(String.valueOf(s.snr), center, chartBottom - height - 3f * density,
                        paint);
            }
        }
    }

    private static int color(String constellation) {
        switch (constellation) {
            case "GPS": return 0xFF1E88E5;
            case "GLONASS": return 0xFFE53935;
            case "Galileo": return 0xFF43A047;
            case "BeiDou": return 0xFFFB8C00;
            default: return 0xFF757575;
        }
    }
}
