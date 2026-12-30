package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ScrollCollapseConfigTest {
    @Test public void onlyDualGlassHostsSupportScrollCollapse() {
        for (String key : new String[] {"bili", "heybox", "xhs", "idlefish", "twitter", "youtube", "spotify"}) {
            assertTrue(key, ConfigDefaults.supportsScrollCollapse(key));
        }
        for (String key : new String[] {"mm", "qq", "kugou", "qqmusic", "netease", "pinduoduo",
                "taobao", "alipay", "railway", "steam", ""}) {
            assertFalse(key, ConfigDefaults.supportsScrollCollapse(key));
        }
    }
}
