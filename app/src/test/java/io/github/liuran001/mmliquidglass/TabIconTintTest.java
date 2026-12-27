package io.github.liuran001.mmliquidglass;

import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TabIconTintTest {
    @Test public void ordinarySourcesRemainTintable() {
        TabIconTint.Source source = () -> null;
        assertFalse(source.preservesNativeColor());
    }

    @Test public void avatarSourcesCanPreserveTheirOriginalArtwork() {
        TabIconTint.Source avatar = new TabIconTint.Source() {
            @Override public android.view.View tintSource() { return null; }
            @Override public boolean preservesNativeColor() { return true; }
        };
        assertTrue(avatar.preservesNativeColor());
    }

    @Test public void computesAnchorFromVisibleArtwork() {
        int[] pixels = {0x00FFFFFF, 0x40FFFFFF, 0xFF000000, 0xFFFFFFFF};
        assertEquals(127.5f, TabIconTint.meanLuminance(pixels), 0.001f);
    }

    @Test public void mapsAverageShadeToTheRequestedColor() {
        float[] matrix = TabIconTint.tintMatrix(0xFF4080C0, 120f);
        assertEquals(64f, shade(matrix, 0, 120f), 0.001f);
        assertEquals(128f, shade(matrix, 1, 120f), 0.001f);
        assertEquals(192f, shade(matrix, 2, 120f), 0.001f);
    }

    @Test public void keepsShadeDifferencesAndOriginalAlpha() {
        float[] matrix = TabIconTint.tintMatrix(0xFF4080C0, 120f);
        assertTrue(shade(matrix, 1, 160f) > shade(matrix, 1, 80f));
        assertArrayEquals(new float[] {0, 0, 0, 1, 0},
                java.util.Arrays.copyOfRange(matrix, 15, 20), 0f);
    }

    private static float shade(float[] matrix, int channel, float input) {
        int row = channel * 5;
        return (matrix[row] + matrix[row + 1] + matrix[row + 2]) * input + matrix[row + 4];
    }
}
