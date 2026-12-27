package io.github.liuran001.mmliquidglass.ui.component.material

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class MaterialTopBarSurfaceTest {
    private val surface = Color(0xFFF0F0F0)

    @Test fun leavesTheTopEdgeWithoutAToolbarSurface() {
        assertEquals(Color.Transparent, materialTopBarSurfaceColor(surface, false, false, 1f))
        assertEquals(Color.Transparent, materialTopBarSurfaceColor(surface, false, true, 0.4f))
    }

    @Test fun keepsTheScrolledBarOpaqueWithoutWallpaper() {
        assertEquals(surface, materialTopBarSurfaceColor(surface, true, false, 0f))
        assertEquals(surface, materialTopBarSurfaceColor(surface, true, false, 0.4f))
    }

    @Test fun appliesTransparencyOnlyToTheWallpaperBar() {
        val translucent = materialTopBarSurfaceColor(surface, true, true, 0.4f)
        assertEquals(0.4f, translucent.alpha, 0.005f)
        assertEquals(surface, materialTopBarSurfaceColor(surface, true, false, 0.4f))
    }

    @Test fun clampsWallpaperOpacity() {
        assertEquals(0f, materialTopBarSurfaceColor(surface, true, true, -1f).alpha, 0f)
        assertEquals(surface, materialTopBarSurfaceColor(surface, true, true, 2f))
    }
}
