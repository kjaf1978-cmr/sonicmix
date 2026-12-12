package de.jules.sonicmix;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

import java.util.Locale;

/** 16 vertical faders (25 Hz … 20 kHz, ±15 dB) drawn in one view; drag a column to change its band. */
public class EqView extends View {
    public interface Listener {
        void onBandChanged(int band, float db);
    }

    static final String[] LABELS = {"25", "40", "63", "100", "160", "250", "400", "630",
            "1k", "1.6k", "2.5k", "4k", "6.3k", "10k", "16k", "20k"};
    static final float MAX = 15f;

    private final float[] gains = new float[FxSettings.BANDS];
    private final float[] effective = new float[FxSettings.BANDS];
    private Listener listener;
    private int active = -1;
    private final float d;
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint value = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint curve = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eff = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();

    public EqView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        float sp = c.getResources().getDisplayMetrics().scaledDensity;
        grid.setColor(0xFF2A313C);
        grid.setStrokeWidth(1f * d);
        bar.setColor(0x6622D3EE);
        knob.setColor(Ui.ACCENT);
        label.setColor(Ui.MUTED);
        label.setTextSize(9.5f * sp);
        label.setTextAlign(Paint.Align.CENTER);
        value.setColor(Ui.TEXT);
        value.setTextSize(9f * sp);
        value.setTextAlign(Paint.Align.CENTER);
        curve.setColor(Ui.ACCENT);
        curve.setStyle(Paint.Style.STROKE);
        curve.setStrokeWidth(2f * d);
        eff.setColor(Ui.ACCENT2);
        eff.setStyle(Paint.Style.STROKE);
        eff.setStrokeWidth(1.5f * d);
        eff.setPathEffect(new DashPathEffect(new float[]{6 * d, 4 * d}, 0));
        setBackground(Ui.round(Ui.CARD, 14 * d));
    }

    public void setListener(Listener l) {
        listener = l;
    }

    /** @param eq band gains, @param bassDb extra low-shelf (bass booster) to show as dashed "effective" curve */
    public void setGains(float[] eq, float[] bassDb) {
        for (int i = 0; i < gains.length; i++) {
            gains[i] = eq[i];
            effective[i] = eq[i] + (bassDb != null ? bassDb[i] : 0f);
        }
        invalidate();
    }

    private float top() {
        return 22 * d;
    }

    private float bottom() {
        return getHeight() - 22 * d;
    }

    private float y(float db) {
        db = Math.max(-MAX, Math.min(MAX, db));
        return top() + (MAX - db) / (2 * MAX) * (bottom() - top());
    }

    private float db(float y) {
        float v = MAX - (y - top()) / (bottom() - top()) * 2 * MAX;
        v = Math.max(-MAX, Math.min(MAX, v));
        return Math.round(v * 2f) / 2f;
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth();
        float colW = w / (float) FxSettings.BANDS;
        for (int db = -15; db <= 15; db += 5) {
            float yy = y(db);
            grid.setAlpha(db == 0 ? 255 : 110);
            c.drawLine(4 * d, yy, w - 4 * d, yy, grid);
        }
        grid.setAlpha(255);
        float zero = y(0);
        for (int i = 0; i < FxSettings.BANDS; i++) {
            float cx = colW * (i + 0.5f);
            c.drawLine(cx, top(), cx, bottom(), grid);
            float gy = y(gains[i]);
            rect.set(cx - colW * 0.18f, Math.min(zero, gy), cx + colW * 0.18f, Math.max(zero, gy));
            c.drawRoundRect(rect, 3 * d, 3 * d, bar);
            knob.setColor(i == active ? Ui.ACCENT2 : Ui.ACCENT);
            c.drawCircle(cx, gy, (i == active ? 9 : 7) * d, knob);
            c.drawText(LABELS[i], cx, getHeight() - 7 * d, label);
            c.drawText(String.format(Locale.US, gains[i] == 0 ? "0" : "%+.1f", gains[i]), cx, 14 * d, value);
        }
        drawCurve(c, gains, curve, colW);
        boolean differs = false;
        for (int i = 0; i < gains.length; i++) if (effective[i] != gains[i]) differs = true;
        if (differs) drawCurve(c, effective, eff, colW);
    }

    private void drawCurve(Canvas c, float[] g, Paint p, float colW) {
        path.reset();
        float px = colW * 0.5f, py = y(g[0]);
        path.moveTo(px, py);
        for (int i = 1; i < g.length; i++) {
            float x = colW * (i + 0.5f), yy = y(g[i]);
            float mx = (px + x) / 2f;
            path.cubicTo(mx, py, mx, yy, x, yy);
            px = x;
            py = yy;
        }
        c.drawPath(path, p);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float colW = getWidth() / (float) FxSettings.BANDS;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                active = Math.max(0, Math.min(FxSettings.BANDS - 1, (int) (e.getX() / colW)));
                ViewParent parent = getParent();
                if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
                update(e.getY());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (active >= 0) update(e.getY());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                active = -1;
                invalidate();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    private void update(float y) {
        float v = db(y);
        if (v != gains[active]) {
            gains[active] = v;
            if (listener != null) listener.onBandChanged(active, v);
        }
        invalidate();
    }
}
