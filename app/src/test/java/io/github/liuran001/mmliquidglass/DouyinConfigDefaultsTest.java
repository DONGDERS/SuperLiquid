package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DouyinConfigDefaultsTest {
    @Test public void douyinPresetMatchesDeviceTuning() {
        assertEquals(0.85f, ConfigDefaults.width("douyin"), 0f);
        assertEquals(1.03f, ConfigDefaults.scale("douyin"), 0f);
        assertEquals(10, ConfigDefaults.offsetX("douyin"));
        assertEquals(1.27f, ConfigDefaults.publishScale("douyin"), 0f);
        assertEquals(32, ConfigDefaults.DOUYIN_VIDEO_LIFT_DP);
    }

    @Test public void standardIsDouyinDefaultButNotTheGlobalDefault() {
        assertEquals("standard", ConfigDefaults.appPerformance("douyin"));
        assertFalse(ConfigDefaults.isExtremePerformance(
                ConfigDefaults.appPerformance("douyin"), ConfigDefaults.PERFORMANCE));
        assertEquals("follow", ConfigDefaults.appPerformance("xhs"));
        assertTrue(ConfigDefaults.isExtremePerformance(
                ConfigDefaults.appPerformance("xhs"), ConfigDefaults.PERFORMANCE));
        assertTrue(ConfigDefaults.isExtremePerformance("extreme", "standard"));
        assertFalse(ConfigDefaults.isExtremePerformance("follow", "standard"));
    }
}
