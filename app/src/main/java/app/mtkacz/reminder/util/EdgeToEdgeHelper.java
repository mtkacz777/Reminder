package app.mtkacz.reminder.util;

import android.app.Activity;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.ComponentActivity;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * Utility configuring edge-to-edge system bar transparency ({@link #enable(ComponentActivity)}),
 * status bar icon luminance, status bar scrim sizing, and {@link WindowInsetsCompat} padding
 * adjustments across activities and scrollable views.
 */
public final class EdgeToEdgeHelper {

    private EdgeToEdgeHelper() {
    }

    public static void enable(@NonNull ComponentActivity activity) {
        EdgeToEdge.enable(
                activity,
                SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
                SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT));
    }

    public static void setLightStatusBars(@NonNull Activity activity, boolean isLight) {
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(
                activity.getWindow(), activity.getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(isLight);
    }

    public static void applyStatusBarScrimHeight(@NonNull View scrimView) {
        ViewCompat.setOnApplyWindowInsetsListener(scrimView, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.statusBars() | WindowInsetsCompat.Type.displayCutout());
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null && lp.height != bars.top) {
                lp.height = bars.top;
                v.setLayoutParams(lp);
            }
            return windowInsets;
        });
        requestApplyInsetsWhenAttached(scrimView);
    }

    public static void applySystemBarPadding(
            @NonNull View view,
            boolean applyLeft,
            boolean applyTop,
            boolean applyRight,
            boolean applyBottom) {
        final int initialLeft = view.getPaddingLeft();
        final int initialTop = view.getPaddingTop();
        final int initialRight = view.getPaddingRight();
        final int initialBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(
                    initialLeft + (applyLeft ? bars.left : 0),
                    initialTop + (applyTop ? bars.top : 0),
                    initialRight + (applyRight ? bars.right : 0),
                    initialBottom + (applyBottom ? bars.bottom : 0));
            return windowInsets;
        });
        requestApplyInsetsWhenAttached(view);
    }

    public static void applyBottomPadding(@NonNull View view) {
        applySystemBarPadding(view, false, false, false, true);
    }

    public static void applyBottomAndImePadding(@NonNull View view) {
        final int initialLeft = view.getPaddingLeft();
        final int initialTop = view.getPaddingTop();
        final int initialRight = view.getPaddingRight();
        final int initialBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            int bottomInset = Math.max(bars.bottom, ime.bottom);
            v.setPadding(
                    initialLeft + bars.left,
                    initialTop,
                    initialRight + bars.right,
                    initialBottom + bottomInset);
            return windowInsets;
        });
        requestApplyInsetsWhenAttached(view);
    }

    public static void applyBottomMargin(@NonNull View view) {
        ViewGroup.LayoutParams rawParams = view.getLayoutParams();
        if (!(rawParams instanceof ViewGroup.MarginLayoutParams)) {
            return;
        }
        final int initialBottomMargin = ((ViewGroup.MarginLayoutParams) rawParams).bottomMargin;

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            int targetMargin = initialBottomMargin + bars.bottom;
            if (lp.bottomMargin != targetMargin) {
                lp.bottomMargin = targetMargin;
                v.setLayoutParams(lp);
            }
            return windowInsets;
        });
        requestApplyInsetsWhenAttached(view);
    }

    private static void requestApplyInsetsWhenAttached(@NonNull View view) {
        if (view.isAttachedToWindow()) {
            ViewCompat.requestApplyInsets(view);
        } else {
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(@NonNull View v) {
                    v.removeOnAttachStateChangeListener(this);
                    ViewCompat.requestApplyInsets(v);
                }

                @Override
                public void onViewDetachedFromWindow(@NonNull View v) {
                }
            });
        }
    }
}
