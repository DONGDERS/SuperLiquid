package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class QqTabWidthTest {
    @Test public void reboundTitleDoesNotWidenEstablishedBasis() {
        QqTabWidth width = new QqTabWidth();
        assertEquals(84, width.basisPx(2.5f, false, 84));
        assertEquals(84, width.basisPx(2.5f, false, 140));
        assertEquals(84, width.basisPx(2.5f, false, 0));
    }

    @Test public void iconOnlyAndMissingTitlesDoNotReplaceTitleBasis() {
        QqTabWidth width = new QqTabWidth();
        assertEquals(60, width.basisPx(2.5f, true, 100));
        assertEquals(60, width.basisPx(2.5f, false, 0));
        assertTrue(width.needsTitleMeasurement());
        assertEquals(84, width.basisPx(2.5f, false, 84));
        assertEquals(60, width.basisPx(2.5f, true, 0));
        assertEquals(84, width.basisPx(2.5f, false, 100));
    }
}
