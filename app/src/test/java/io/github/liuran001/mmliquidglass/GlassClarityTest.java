package io.github.liuran001.mmliquidglass;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class GlassClarityTest {
    @Test public void defaultPreservesTintAndHigherClarityReducesIt() {
        assertEquals(2f, ConfigDefaults.standardTintMultiplier(0f), 0f);
        assertEquals(1f, ConfigDefaults.standardTintMultiplier(ConfigDefaults.GLASS_CLARITY), 0f);
        assertEquals(0.5f, ConfigDefaults.standardTintMultiplier(75f), 0f);
        assertEquals(0f, ConfigDefaults.standardTintMultiplier(100f), 0f);
    }

    @Test public void clampsOutOfRangeAndIgnoresNonFiniteValues() {
        assertEquals(0f, ConfigDefaults.normalizeClarity(-1f), 0f);
        assertEquals(100f, ConfigDefaults.normalizeClarity(101f), 0f);
        assertEquals(ConfigDefaults.GLASS_CLARITY, ConfigDefaults.normalizeClarity(Float.NaN), 0f);
    }
}
