package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class BottomClearanceTest {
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
