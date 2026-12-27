package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class VideoCaptureRegionTest {
    @Test public void cachedVideoRegionFollowsSurfaceMotionWithoutStretching() {
        assertEquals(bounds(0, 2426, 1260, 2636), VideoCaptureRegion.reposition(
                bounds(0, 2422, 1260, 2632), bounds(-72, 133, 1333, 2632),
                bounds(-72, 137, 1333, 2636)));
        assertEquals(bounds(10, 2322, 1270, 2532), VideoCaptureRegion.reposition(
                bounds(0, 2422, 1260, 2632), bounds(-72, 133, 1333, 2632),
                bounds(-62, 33, 1343, 2532)));
    }

    @Test public void changedSurfaceSizeRejectsCachedVideoRegion() {
        assertNull(VideoCaptureRegion.reposition(bounds(0, 2422, 1260, 2632),
                bounds(-72, 133, 1333, 2632), bounds(-72, 133, 1333, 2800)));
        assertNull(VideoCaptureRegion.reposition(bounds(0, 0, 1260, 2800),
                bounds(0, 0, 0, 0), bounds(0, 0, 0, 0)));
    }

    private static VideoCaptureRegion.Bounds bounds(int left, int top, int right, int bottom) {
        return new VideoCaptureRegion.Bounds(left, top, right, bottom);
    }

    @Test public void croppedPortraitVideoMapsScreenPixelsToDecoderBuffer() {
        VideoCaptureRegion region = VideoCaptureRegion.map(
                bounds(-72, 133, 1333, 2632), bounds(0, 133, 1260, 2632),
                bounds(0, 0, 1080, 1920), bounds(-73, 2422, 921, 2878));
        assertEquals(bounds(0, 2422, 921, 2632), region.screen());
        assertEquals(bounds(55, 1758, 764, 1920), region.buffer());
    }

    @Test public void rightButtonCaptureClipsAtVisibleVideoAndScreenEdges() {
        VideoCaptureRegion region = VideoCaptureRegion.map(
                bounds(-72, 133, 1333, 2632), bounds(0, 133, 1260, 2632),
                bounds(0, 0, 1080, 1920), bounds(659, 2213, 1539, 3093));
        assertEquals(bounds(659, 2213, 1260, 2632), region.screen());
        assertEquals(bounds(561, 1598, 1024, 1920), region.buffer());
    }

    @Test public void viewportOutsideVideoDoesNotStretchLastRowOverNativeSpace() {
        assertNull(VideoCaptureRegion.map(bounds(0, 133, 1260, 2632),
                bounds(0, 133, 1260, 2632), bounds(0, 0, 720, 1280),
                bounds(0, 2632, 1260, 2800)));
    }

    @Test public void scrollingVideoUsesItsCurrentScreenOffset() {
        VideoCaptureRegion region = VideoCaptureRegion.map(
                bounds(0, -500, 1260, 1999), bounds(0, 133, 1260, 1999),
                bounds(0, 0, 720, 1280), bounds(0, 1800, 1260, 2100));
        assertEquals(bounds(0, 1800, 1260, 1999), region.screen());
        assertEquals(bounds(0, 1178, 720, 1280), region.buffer());
    }

    @Test public void nonZeroWindowAndBufferOriginsRemainAligned() {
        VideoCaptureRegion region = VideoCaptureRegion.map(
                bounds(100, 200, 1100, 2200), bounds(100, 200, 1100, 2200),
                bounds(10, 20, 510, 1020), bounds(300, 1800, 900, 2400));
        assertEquals(bounds(300, 1800, 900, 2200), region.screen());
        assertEquals(bounds(110, 820, 410, 1020), region.buffer());
    }

    @Test public void uninitializedOrHiddenSurfacesHaveNoRegion() {
        assertNull(VideoCaptureRegion.map(bounds(0, 0, 0, 2800), bounds(0, 0, 1260, 2800),
                bounds(0, 0, 1080, 1920), bounds(0, 2400, 1260, 2800)));
        assertNull(VideoCaptureRegion.map(bounds(0, 0, 1260, 2800), bounds(0, 0, 1260, 2800),
                bounds(0, 0, 0, 0), bounds(0, 2400, 1260, 2800)));
        assertNull(VideoCaptureRegion.map(bounds(0, 0, 1260, 2800), bounds(0, 0, 0, 0),
                bounds(0, 0, 1080, 1920), bounds(0, 2400, 1260, 2800)));
    }

    @Test public void allSampledBufferEdgesStayWithinDecoderBounds() {
        VideoCaptureRegion.Bounds buffer = bounds(0, 0, 1080, 1920);
        for (int top = -3000; top <= 3000; top += 79) {
            VideoCaptureRegion region = VideoCaptureRegion.map(
                    bounds(-72, top, 1333, top + 2499), bounds(0, 133, 1260, 2632),
                    buffer, bounds(-100, 2200, 1600, 3100));
            if (region == null) continue;
            assertTrue(region.buffer().left() >= buffer.left());
            assertTrue(region.buffer().top() >= buffer.top());
            assertTrue(region.buffer().right() <= buffer.right());
            assertTrue(region.buffer().bottom() <= buffer.bottom());
            assertTrue(region.buffer().width() > 0);
            assertTrue(region.buffer().height() > 0);
        }
    }
}
