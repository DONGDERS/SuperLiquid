package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class YoutubeBottomSpaceTest {
    @Test public void nativeDockPaddingIsReclaimedWithoutChangingChildSize() {
        assertEquals(new YoutubeBottomSpace(-1, 0, 0),
                YoutubeBottomSpace.reclaim(-1, 0, 168, 2800, 168));
    }

    @Test public void paddingAndChildReserveAreNotReclaimedTogether() {
        assertNull(YoutubeBottomSpace.reclaim(2632, 0, 168, 2800, 168));
        assertNull(YoutubeBottomSpace.reclaim(-1, 168, 168, 2800, 168));
    }

    @Test public void unrelatedParentPaddingIsNeverRemoved() {
        assertNull(YoutubeBottomSpace.reclaim(-1, 0, 210, 2800, 168));
        assertNull(YoutubeBottomSpace.reclaim(2632, 0, 42, 2800, 168));
        assertNull(YoutubeBottomSpace.reclaim(-1, 0, -1, 2800, 168));
    }

    @Test public void fixedShortsHeightReclaimsExactlyTheNativeDock() {
        assertEquals(new YoutubeBottomSpace(2800, 0, 0), YoutubeBottomSpace.reclaim(2632, 0, 0, 2800, 168));
    }

    @Test public void marginBasedLayoutReclaimsWithoutChangingMatchParent() {
        assertEquals(new YoutubeBottomSpace(-1, 0, 0), YoutubeBottomSpace.reclaim(-1, 168, 0, 2800, 168));
    }

    @Test public void unrelatedMarginIsPreservedWhenFixedHeightReservesTheDock() {
        assertEquals(new YoutubeBottomSpace(2758, 42, 0), YoutubeBottomSpace.reclaim(2590, 42, 0, 2800, 168));
    }

    @Test public void alreadyExpandedLayoutIsNotExpandedAgain() {
        assertNull(YoutubeBottomSpace.reclaim(2800, 0, 0, 2800, 168));
        assertNull(YoutubeBottomSpace.reclaim(-1, 0, 0, 2800, 168));
    }

    @Test public void unrelatedGapsAndWrapContentAreNotRewritten() {
        assertNull(YoutubeBottomSpace.reclaim(2500, 0, 0, 2800, 168));
        assertNull(YoutubeBottomSpace.reclaim(-2, 168, 0, 2800, 168));
        assertNull(YoutubeBottomSpace.reclaim(-1, 210, 0, 2800, 168));
        assertNull(YoutubeBottomSpace.reclaim(2632, 0, 0, 2800, 0));
    }
}
