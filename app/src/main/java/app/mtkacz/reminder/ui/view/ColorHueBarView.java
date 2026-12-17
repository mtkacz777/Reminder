package app.mtkacz.reminder.ui.view;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Custom interactive horizontal 0°–360° HSV hue slider view used inside {@link app.mtkacz.reminder.ui.ColorPickerBottomSheet}.
 */
public class ColorHueBarView extends View {

    public interface OnHueChangedListener {
        void onHueChanged(float hue);
    }

    private static final int[] HUE_COLORS = {
            0xFFFF0000, // 0°   Red
            0xFFFFFF00, // 60°  Yellow
            0xFF00FF00, // 120° Green
            0xFF00FFFF, // 180° Cyan
            0xFF0000FF, // 240° Blue
            0xFFFF00FF, // 300° Magenta
            0xFFFF0000  // 360° Red
    };

    private float hue = 210f;

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbOuterStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF trackRect = new RectF();
    private final float[] hsvScratch = new float[3];
    private final float trackHeightPx;
    private final float thumbRadiusPx;
    private final float horizontalInsetPx;

    @Nullable
    private OnHueChangedListener listener;

    public ColorHueBarView(Context context) {
        this(context, null);
    }

    public ColorHueBarView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ColorHueBarView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float density = getResources().getDisplayMetrics().density;
        trackHeightPx = 16f * density;
        thumbRadiusPx = 12f * density;
        horizontalInsetPx = thumbRadiusPx + 3f * density;

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(density);
        borderPaint.setColor(0x33808080);

        thumbFillPaint.setStyle(Paint.Style.FILL);

        thumbOuterStrokePaint.setStyle(Paint.Style.STROKE);
        thumbOuterStrokePaint.setStrokeWidth(3f * density);
        thumbOuterStrokePaint.setColor(Color.WHITE);
        thumbOuterStrokePaint.setShadowLayer(3f * density, 0f, density, 0x66000000);

        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setOnHueChangedListener(@Nullable OnHueChangedListener listener) {
        this.listener = listener;
    }

    public void setHue(float hue) {
        this.hue = clamp(hue, 360f);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float cy = h * 0.5f;
        float halfTrack = trackHeightPx * 0.5f;
        trackRect.set(horizontalInsetPx, cy - halfTrack, w - horizontalInsetPx, cy + halfTrack);
        if (trackRect.width() > 0) {
            trackPaint.setShader(new LinearGradient(
                    trackRect.left, cy, trackRect.right, cy,
                    HUE_COLORS, null, Shader.TileMode.CLAMP));
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (trackRect.width() <= 0) {
            return;
        }

        float radius = trackRect.height() * 0.5f;
        canvas.drawRoundRect(trackRect, radius, radius, trackPaint);
        canvas.drawRoundRect(trackRect, radius, radius, borderPaint);

        float cx = trackRect.left + (hue / 360f) * trackRect.width();
        float cy = trackRect.centerY();

        hsvScratch[0] = hue;
        hsvScratch[1] = 1f;
        hsvScratch[2] = 1f;
        thumbFillPaint.setColor(Color.HSVToColor(hsvScratch));
        canvas.drawCircle(cx, cy, thumbRadiusPx, thumbFillPaint);
        canvas.drawCircle(cx, cy, thumbRadiusPx, thumbOuterStrokePaint);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                updateFromTouch(event.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                updateFromTouch(event.getX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private void updateFromTouch(float x) {
        if (trackRect.width() <= 0) {
            return;
        }
        float fraction = clamp((x - trackRect.left) / trackRect.width(), 1f);
        hue = fraction * 360f;
        invalidate();
        if (listener != null) {
            listener.onHueChanged(hue);
        }
    }

    private static float clamp(float val, float max) {
        return Math.max(0f, Math.min(max, val));
    }
}
