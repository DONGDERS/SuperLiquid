package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class BottomClearanceTest {
    @Test public void shortsAdOverlayPreservesNativePaddingWithoutDoubleClearance() {
        float bottom = 2800f;
        float safeTop = 2534f;
        int nativePadding = 42;
        float extra = BottomClearance.lift(bottom - nativePadding, safeTop, 1f, 0f);
        assertEquals(224f, extra, 0f);
        assertEquals(266f, nativePadding + extra, 0f);
        assertEquals(0f, BottomClearance.lift(2500f - nativePadding, safeTop, 1f, 0f), 0f);
    }

    @Test public void shortsAdOverlayClearanceUsesItsCurrentScale() {
        assertEquals(91f, BottomClearance.lift(2800f - 42f * 2f, 2534f, 2f, 0f), 0f);
    }

    @Test public void shortsProgressAndFooterUseSeparateLanesAboveGlass() {
        float safeTop = 2541f - 14f;
        float progressLift = BottomClearance.lift(2714f, safeTop, 1f, 0f);
        float progressTop = 2546f - progressLift;
        float footerTop = progressTop - 14f;
        assertEquals(187f, progressLift, 0f);
        assertEquals(2359f, progressTop, 0f);
        assertEquals(455f, BottomClearance.lift(2800f, footerTop, 1f, 0f), 0f);
    }

    @Test public void shortsFooterClearsCurrentGlassAfterReclaimingNativeSpace() {
        assertEquals(266f, BottomClearance.lift(2800f, 2534f, 1f, 0f), 0f);
        assertEquals(306f, BottomClearance.lift(2800f, 2494f, 1f, 0f), 0f);
        assertEquals(98f, BottomClearance.lift(2632f, 2534f, 1f, 0f), 0f);
    }

    @Test public void addsExtraAfterClearingGlass() {
        assertEquals(52f, BottomClearance.lift(800f, 760f, 1f, 12f), 0f);
        assertEquals(32f, BottomClearance.lift(800f, 760f, 2f, 12f), 0f);
    }

    @Test public void extraLiftDoesNotReduceClearance() {
        assertEquals(40f, BottomClearance.lift(800f, 760f, 1f, -12f), 0f);
        assertEquals(12f, BottomClearance.lift(740f, 760f, 1f, 12f), 0f);
        assertEquals(0f, BottomClearance.lift(740f, 760f, 1f, 0f), 0f);
    }

    @Test public void missingGlassDoesNotLiftControls() {
        assertEquals(0f, BottomClearance.lift(800f, null, 1f, 12f), 0f);
    }
}
