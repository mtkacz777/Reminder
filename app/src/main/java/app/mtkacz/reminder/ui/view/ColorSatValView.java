package app.mtkacz.reminder.ui.view;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Custom interactive 2D HSV saturation/value gradient panel view used inside
 * {@link app.mtkacz.reminder.ui.ColorPickerBottomSheet}.
 */
public class ColorSatValView extends View {

    public interface OnSatValChangedListener {
        void onSatValChanged(float saturation, float value);
    }

    private float hue = 210f;
    private float saturation = 0.8f;
    private float value = 0.9f;

    private final Paint satPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbOuterStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbInnerStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF panelRect = new RectF();
    private final Path clipPath = new Path();
    private final float[] hsvScratch = new float[3];
    private final float cornerRadiusPx;
    private final float thumbRadiusPx;
    private final float thumbPaddingPx;

    @Nullable
    private OnSatValChangedListener listener;

    public ColorSatValView(Context context) {
        this(context, null);
    }

    public ColorSatValView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ColorSatValView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        float density = getResources().getDisplayMetrics().density;
        cornerRadiusPx = 14f * density;
        thumbRadiusPx = 11f * density;
        thumbPaddingPx = 2f * density;

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(density);
        borderPaint.setColor(0x33808080);

        thumbFillPaint.setStyle(Paint.Style.FILL);

        thumbOuterStrokePaint.setStyle(Paint.Style.STROKE);
        thumbOuterStrokePaint.setStrokeWidth(3f * density);
        thumbOuterStrokePaint.setColor(Color.WHITE);
        thumbOuterStrokePaint.setShadowLayer(3f * density, 0f, density, 0x66000000);

        thumbInnerStrokePaint.setStyle(Paint.Style.STROKE);
        thumbInnerStrokePaint.setStrokeWidth(1.25f * density);
        thumbInnerStrokePaint.setColor(0x66000000);

        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setOnSatValChangedListener(@Nullable OnSatValChangedListener listener) {
        this.listener = listener;
    }

    public void setHue(float hue) {
        this.hue = clamp(hue, 360f);
        rebuildShaders();
        invalidate();
    }

    public void setSatVal(float saturation, float value) {
        this.saturation = clamp(saturation, 1f);
        this.value = clamp(value, 1f);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        panelRect.set(thumbPaddingPx, thumbPaddingPx, w - thumbPaddingPx, h - thumbPaddingPx);
        clipPath.reset();
        clipPath.addRoundRect(panelRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
        rebuildShaders();
    }

    private void rebuildShaders() {
        if (panelRect.width() <= 0 || panelRect.height() <= 0) {
            return;
        }
        int pureHueColor = Color.HSVToColor(new float[]{hue, 1f, 1f});
        satPaint.setShader(new LinearGradient(
                panelRect.left, panelRect.top, panelRect.right, panelRect.top,
                Color.WHITE, pureHueColor, Shader.TileMode.CLAMP));
        valPaint.setShader(new LinearGradient(
                panelRect.left, panelRect.top, panelRect.left, panelRect.bottom,
                Color.TRANSPARENT, Color.BLACK, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (panelRect.width() <= 0 || panelRect.height() <= 0) {
            return;
        }

        int saveCount = canvas.save();
        canvas.clipPath(clipPath);
        canvas.drawRect(panelRect, satPaint);
        canvas.drawRect(panelRect, valPaint);
        canvas.restoreToCount(saveCount);

        canvas.drawRoundRect(panelRect, cornerRadiusPx, cornerRadiusPx, borderPaint);

        float cx = panelRect.left + saturation * panelRect.width();
        float cy = panelRect.top + (1f - value) * panelRect.height();

        hsvScratch[0] = hue;
        hsvScratch[1] = saturation;
        hsvScratch[2] = value;
        thumbFillPaint.setColor(Color.HSVToColor(hsvScratch));
        canvas.drawCircle(cx, cy, thumbRadiusPx, thumbFillPaint);
        canvas.drawCircle(cx, cy, thumbRadiusPx, thumbOuterStrokePaint);
        canvas.drawCircle(cx, cy, thumbRadiusPx - thumbOuterStrokePaint.getStrokeWidth() * 0.5f, thumbInnerStrokePaint);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                updateFromTouch(event.getX(), event.getY());
                return true;
            case MotionEvent.ACTION_MOVE:
                updateFromTouch(event.getX(), event.getY());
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

    private void updateFromTouch(float x, float y) {
        if (panelRect.width() <= 0 || panelRect.height() <= 0) {
            return;
        }
        saturation = clamp((x - panelRect.left) / panelRect.width(), 1f);
        value = clamp(1f - ((y - panelRect.top) / panelRect.height()), 1f);
        invalidate();
        if (listener != null) {
            listener.onSatValChanged(saturation, value);
        }
    }

    private static float clamp(float val, float max) {
        return Math.max(0f, Math.min(max, val));
    }
}
