package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class QqTabWidthTest {
    @Test public void reboundTitleDoesNotWidenEstablishedBasis() {
        QqTabWidth width = new QqTabWidth(2.5f);
        assertEquals(84, width.basisPx(false, 84));
        assertEquals(84, width.basisPx(false, 140));
        assertEquals(84, width.basisPx(false, 0));
    }

    @Test public void iconOnlyAndMissingTitlesDoNotReplaceTitleBasis() {
        QqTabWidth width = new QqTabWidth(2.5f);
        assertEquals(60, width.basisPx(true, 100));
        assertEquals(60, width.basisPx(false, 0));
        assertTrue(width.needsTitleMeasurement());
        assertEquals(84, width.basisPx(false, 84));
        assertEquals(60, width.basisPx(true, 0));
        assertEquals(84, width.basisPx(false, 100));
    }

    @Test public void newHostUsesItsOwnSizingDensity() {
        QqTabWidth original = new QqTabWidth(2.7405002f);
        QqTabWidth replacement = new QqTabWidth(3.5f);
        assertEquals(66, original.basisPx(true, 0));
        assertEquals(84, replacement.basisPx(true, 0));
        assertEquals(99, original.basisPx(false, 99));
        assertEquals(126, replacement.basisPx(false, 126));
        assertEquals(99, original.basisPx(false, 126));
    }
}
