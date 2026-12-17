package app.mtkacz.reminder.util;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.recyclerview.widget.RecyclerView;

import java.util.function.BooleanSupplier;

/**
 * Shared horizontal swipe helper with dp-based thresholds, vertical-scroll locking,
 * and DrawerLayout edge-zone respect so navigation drawer edge gestures remain unobstructed.
 */
public final class HorizontalSwipeHelper {

    public static final float DEFAULT_SWIPE_THRESHOLD_DP = 56f;
    public static final float DEFAULT_DRAWER_EDGE_ZONE_DP = 32f;

    public enum SwipeDirection {
        NONE,
        SWIPE_LEFT,
        SWIPE_RIGHT
    }

    public interface OnHorizontalSwipeListener {
        void onSwipeRight();

        void onSwipeLeft();
    }

    private HorizontalSwipeHelper() {
    }

    public static float dpToPx(float dp, float density) {
        return dp * Math.max(0f, density);
    }

    public static boolean isInDrawerEdgeZone(
            float rawStartX,
            int containerWidthPx,
            float edgeZonePx,
            boolean isRtl
    ) {
        if (edgeZonePx <= 0f) {
            return false;
        }
        if (isRtl) {
            return containerWidthPx > 0 && rawStartX >= (containerWidthPx - edgeZonePx);
        }
        return rawStartX <= edgeZonePx;
    }

    public static boolean shouldInterceptHorizontalDrag(
            float diffX,
            float diffY,
            float touchSlopPx,
            boolean startedInDrawerEdge
    ) {
        if (startedInDrawerEdge) {
            return false;
        }
        return Math.abs(diffX) > touchSlopPx && Math.abs(diffX) > Math.abs(diffY);
    }

    @NonNull
    public static SwipeDirection resolveSwipeDirection(
            float diffX,
            float thresholdPx,
            boolean startedInDrawerEdge
    ) {
        if (startedInDrawerEdge || Math.abs(diffX) < thresholdPx) {
            return SwipeDirection.NONE;
        }
        return diffX > 0f ? SwipeDirection.SWIPE_RIGHT : SwipeDirection.SWIPE_LEFT;
    }

    public static void attachToRecyclerView(
            @NonNull RecyclerView recyclerView,
            @NonNull OnHorizontalSwipeListener listener
    ) {
        attachToRecyclerView(recyclerView, null, listener);
    }

    public static void attachToRecyclerView(
            @NonNull RecyclerView recyclerView,
            @Nullable BooleanSupplier isEnabled,
            @NonNull OnHorizontalSwipeListener listener
    ) {
        final GestureTracker tracker = createTracker(recyclerView.getContext());
        recyclerView.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            @Override
            public boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent e) {
                if (isEnabled != null && !isEnabled.getAsBoolean()) {
                    tracker.reset();
                    return false;
                }
                if (e.getPointerCount() > 1) {
                    tracker.reset();
                    return false;
                }
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        tracker.onDown(e.getRawX(), e.getRawY(), resolveContainerWidth(rv), isRtl(rv));
                        return false;
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        boolean wasIntercepting = tracker.isIntercepting();
                        boolean intercepting = tracker.onMove(e.getRawX(), e.getRawY());
                        if (!wasIntercepting && intercepting && rv.getParent() != null) {
                            rv.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        return intercepting;
                    }
                    case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        tracker.reset();
                        return false;
                    }
                    default -> {
                        return tracker.isIntercepting();
                    }
                }
            }

            @Override
            public void onTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent e) {
                if (isEnabled != null && !isEnabled.getAsBoolean()) {
                    tracker.reset();
                    return;
                }
                if (e.getPointerCount() > 1) {
                    tracker.reset();
                    return;
                }
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_UP -> dispatchSwipe(tracker.onUp(e.getRawX()), listener);
                    case MotionEvent.ACTION_CANCEL -> tracker.reset();
                    default -> {
                        // Keep tracking until pointer is lifted or cancelled.
                    }
                }
            }

            @Override
            public void onRequestDisallowInterceptTouchEvent(boolean disallowIntercept) {
                if (disallowIntercept) {
                    tracker.reset();
                }
            }
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    public static void attachToView(
            @Nullable View view,
            boolean consumeDownOutsideEdgeZone,
            @Nullable BooleanSupplier isEnabled,
            @NonNull OnHorizontalSwipeListener listener
    ) {
        if (view == null) {
            return;
        }
        final GestureTracker tracker = createTracker(view.getContext());
        view.setOnTouchListener((v, e) -> {
            if (isEnabled != null && !isEnabled.getAsBoolean()) {
                tracker.reset();
                return false;
            }
            if (e.getPointerCount() > 1) {
                tracker.reset();
                return false;
            }
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    tracker.onDown(e.getRawX(), e.getRawY(), resolveContainerWidth(v), isRtl(v));
                    return consumeDownOutsideEdgeZone && !tracker.isStartedInDrawerEdge();
                }
                case MotionEvent.ACTION_MOVE -> {
                    boolean wasIntercepting = tracker.isIntercepting();
                    boolean intercepting = tracker.onMove(e.getRawX(), e.getRawY());
                    if (!wasIntercepting && intercepting && v.getParent() != null) {
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    return intercepting;
                }
                case MotionEvent.ACTION_UP -> {
                    if (tracker.isIntercepting()) {
                        dispatchSwipe(tracker.onUp(e.getRawX()), listener);
                        return true;
                    }
                    tracker.reset();
                    return false;
                }
                case MotionEvent.ACTION_CANCEL -> {
                    tracker.reset();
                    return false;
                }
                default -> {
                    return tracker.isIntercepting();
                }
            }
        });
    }

    @NonNull
    private static GestureTracker createTracker(@NonNull Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        float touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        float swipeThreshold = dpToPx(DEFAULT_SWIPE_THRESHOLD_DP, density);
        float edgeZone = dpToPx(DEFAULT_DRAWER_EDGE_ZONE_DP, density);
        return new GestureTracker(touchSlop, swipeThreshold, edgeZone);
    }

    private static int resolveContainerWidth(@NonNull View view) {
        View rootView = view.getRootView();
        if (rootView != null && rootView.getWidth() > 0) {
            return rootView.getWidth();
        }
        return view.getResources().getDisplayMetrics().widthPixels;
    }

    private static boolean isRtl(@NonNull View view) {
        return view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    private static void dispatchSwipe(
            @NonNull SwipeDirection direction,
            @NonNull OnHorizontalSwipeListener listener
    ) {
        if (direction == SwipeDirection.SWIPE_RIGHT) {
            listener.onSwipeRight();
        } else if (direction == SwipeDirection.SWIPE_LEFT) {
            listener.onSwipeLeft();
        }
    }

    @VisibleForTesting
    static final class GestureTracker {
        private final float touchSlopPx;
        private final float swipeThresholdPx;
        private final float edgeZonePx;
        private float startRawX;
        private float startRawY;
        private boolean startedInDrawerEdge;
        private boolean intercepting;
        private boolean verticalScrollLocked;

        GestureTracker(float touchSlopPx, float swipeThresholdPx, float edgeZonePx) {
            this.touchSlopPx = touchSlopPx;
            this.swipeThresholdPx = swipeThresholdPx;
            this.edgeZonePx = edgeZonePx;
        }

        void onDown(float rawX, float rawY, int rootWidthPx, boolean isRtl) {
            reset();
            startRawX = rawX;
            startRawY = rawY;
            startedInDrawerEdge = isInDrawerEdgeZone(rawX, rootWidthPx, edgeZonePx, isRtl);
        }

        boolean onMove(float rawX, float rawY) {
            if (startedInDrawerEdge || verticalScrollLocked) {
                return false;
            }
            if (intercepting) {
                return true;
            }
            float diffX = rawX - startRawX;
            float diffY = rawY - startRawY;
            if (shouldInterceptHorizontalDrag(diffX, diffY, touchSlopPx, false)) {
                intercepting = true;
                return true;
            }
            // Once vertical scrolling wins, prevent diagonal drift from flipping into a day/week/month swipe.
            if (Math.abs(diffY) > touchSlopPx && Math.abs(diffY) >= Math.abs(diffX)) {
                verticalScrollLocked = true;
            }
            return false;
        }

        @NonNull
        SwipeDirection onUp(float rawX) {
            if (!intercepting) {
                reset();
                return SwipeDirection.NONE;
            }
            SwipeDirection direction = resolveSwipeDirection(
                    rawX - startRawX,
                    swipeThresholdPx,
                    startedInDrawerEdge
            );
            reset();
            return direction;
        }

        void reset() {
            intercepting = false;
            verticalScrollLocked = false;
            startedInDrawerEdge = false;
        }

        boolean isIntercepting() {
            return intercepting;
        }

        boolean isStartedInDrawerEdge() {
            return startedInDrawerEdge;
        }
    }
}
