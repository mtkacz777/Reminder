package app.mtkacz.reminder.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HorizontalSwipeHelperTest {

    @Nested
    class ThresholdAndEdgeZoneTests {

        @ParameterizedTest
        @CsvSource({
                "56.0, 1.0, 56.0",
                "56.0, 3.0, 168.0",
                "32.0, 2.5, 80.0",
                "0.0, 3.0, 0.0",
                "56.0, -1.0, 0.0"
        })
        void dpToPx_scalesByNonNegativeDensity(float dp, float density, float expectedPx) {
            assertEquals(expectedPx, HorizontalSwipeHelper.dpToPx(dp, density), 0.001f);
        }

        @ParameterizedTest
        @CsvSource({
                "0.0, 1080, 96.0, false, true",
                "96.0, 1080, 96.0, false, true",
                "96.1, 1080, 96.0, false, false",
                "540.0, 1080, 96.0, false, false",
                "10.0, 1080, 0.0, false, false",
                "1080.0, 1080, 96.0, true, true",
                "984.0, 1080, 96.0, true, true",
                "983.9, 1080, 96.0, true, false",
                "20.0, 1080, 96.0, true, false",
                "1000.0, 0, 96.0, true, false"
        })
        void isInDrawerEdgeZone_respectsLtrRtlAndBoundary(
                float rawStartX,
                int containerWidthPx,
                float edgeZonePx,
                boolean isRtl,
                boolean expectedInEdge
        ) {
            assertEquals(
                    expectedInEdge,
                    HorizontalSwipeHelper.isInDrawerEdgeZone(rawStartX, containerWidthPx, edgeZonePx, isRtl)
            );
        }

        @ParameterizedTest
        @CsvSource({
                "40.0, 5.0, 24.0, false, true",
                "-40.0, 5.0, 24.0, false, true",
                "24.0, 0.0, 24.0, false, false",
                "30.0, 30.0, 24.0, false, false",
                "25.0, 40.0, 24.0, false, false",
                "100.0, 0.0, 24.0, true, false"
        })
        void shouldInterceptHorizontalDrag_requiresHorizontalDominanceOutsideDrawerEdge(
                float diffX,
                float diffY,
                float touchSlopPx,
                boolean startedInDrawerEdge,
                boolean expectedIntercept
        ) {
            assertEquals(
                    expectedIntercept,
                    HorizontalSwipeHelper.shouldInterceptHorizontalDrag(
                            diffX, diffY, touchSlopPx, startedInDrawerEdge)
            );
        }

        @ParameterizedTest
        @CsvSource({
                "168.0, 168.0, false, SWIPE_RIGHT",
                "240.0, 168.0, false, SWIPE_RIGHT",
                "-168.0, 168.0, false, SWIPE_LEFT",
                "-240.0, 168.0, false, SWIPE_LEFT",
                "167.9, 168.0, false, NONE",
                "-167.9, 168.0, false, NONE",
                "300.0, 168.0, true, NONE"
        })
        void resolveSwipeDirection_honorsThresholdAndEdgeExclusion(
                float diffX,
                float thresholdPx,
                boolean startedInDrawerEdge,
                HorizontalSwipeHelper.SwipeDirection expectedDirection
        ) {
            assertEquals(
                    expectedDirection,
                    HorizontalSwipeHelper.resolveSwipeDirection(diffX, thresholdPx, startedInDrawerEdge)
            );
        }
    }

    @Nested
    class GestureTrackerStateMachineTests {

        @ParameterizedTest
        @CsvSource({
                "400.0, 300.0, false, 440.0, 305.0, 600.0, false, true, SWIPE_RIGHT",
                "600.0, 300.0, false, 560.0, 305.0, 400.0, false, true, SWIPE_LEFT",
                "400.0, 300.0, false, 440.0, 305.0, 500.0, false, true, NONE",
                "24.0, 300.0, false, 150.0, 305.0, 400.0, true, false, NONE",
                "1050.0, 300.0, true, 900.0, 305.0, 600.0, true, false, NONE"
        })
        void trackerSequences_handleInterceptThresholdAndDrawerEdge(
                float startX,
                float startY,
                boolean isRtl,
                float moveX,
                float moveY,
                float upX,
                boolean expectedStartedInEdge,
                boolean expectedIntercepting,
                HorizontalSwipeHelper.SwipeDirection expectedDirection
        ) {
            HorizontalSwipeHelper.GestureTracker tracker =
                    new HorizontalSwipeHelper.GestureTracker(24f, 168f, 96f);

            tracker.onDown(startX, startY, 1080, isRtl);
            boolean startedInEdge = tracker.isStartedInDrawerEdge();
            boolean intercepting = tracker.onMove(moveX, moveY);
            HorizontalSwipeHelper.SwipeDirection direction = tracker.onUp(upX);

            assertAll(
                    () -> assertEquals(expectedStartedInEdge, startedInEdge),
                    () -> assertEquals(expectedIntercepting, intercepting),
                    () -> assertEquals(expectedDirection, direction),
                    () -> assertFalse(tracker.isIntercepting()),
                    () -> assertFalse(tracker.isStartedInDrawerEdge())
            );
        }

        @Test
        void verticalScrollLocksOutSubsequentDiagonalHorizontalSwipe() {
            HorizontalSwipeHelper.GestureTracker tracker =
                    new HorizontalSwipeHelper.GestureTracker(24f, 168f, 96f);

            tracker.onDown(400f, 300f, 1080, false);
            boolean firstVerticalMove = tracker.onMove(405f, 350f);
            boolean diagonalFollowUp = tracker.onMove(600f, 360f);
            HorizontalSwipeHelper.SwipeDirection direction = tracker.onUp(700f);

            assertAll(
                    () -> assertFalse(firstVerticalMove),
                    () -> assertFalse(diagonalFollowUp),
                    () -> assertEquals(HorizontalSwipeHelper.SwipeDirection.NONE, direction)
            );
        }

        @Test
        void reset_clearsEdgeAndInterceptFlagsAndPreventsLateSwipeDispatch() {
            HorizontalSwipeHelper.GestureTracker tracker =
                    new HorizontalSwipeHelper.GestureTracker(24f, 168f, 96f);

            tracker.onDown(400f, 300f, 1080, false);
            assertTrue(tracker.onMove(440f, 302f));
            tracker.reset();

            assertAll(
                    () -> assertFalse(tracker.isIntercepting()),
                    () -> assertFalse(tracker.isStartedInDrawerEdge()),
                    () -> assertEquals(HorizontalSwipeHelper.SwipeDirection.NONE, tracker.onUp(700f))
            );
        }
    }
}
