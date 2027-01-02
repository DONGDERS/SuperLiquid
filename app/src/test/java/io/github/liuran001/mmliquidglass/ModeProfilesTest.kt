package io.github.liuran001.mmliquidglass

import io.github.liuran001.mmliquidglass.ui.ModeProfiles
import io.github.liuran001.mmliquidglass.ui.ModeProfiles.EXTREME
import io.github.liuran001.mmliquidglass.ui.ModeProfiles.STANDARD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeProfilesTest {
    private val defaults = mapOf(
        "performance_mode" to EXTREME, "selected_icon_color" to 0,
        "douyin_performance" to STANDARD, "douyin_enabled" to true,
        "douyin_width_scale" to .85f, "douyin_pub_scale" to 1.27f,
        "douyin_video_lift_dp" to 32, "douyin_selected_icon_color" to 0,
        "douyin_tab_order" to "[]",
        "xhs_performance" to "follow", "xhs_width_scale" to .7f,
        "xhs_selected_icon_color" to 0, "global_optics_blur" to 1,
    )

    @Test fun legacyValuesSeedBothProfilesWithoutWritingEither() {
        val old = mapOf("douyin_width_scale" to .92f, "douyin_video_lift_dp" to 25)
        for (mode in ModeProfiles.modes) {
            val profile = ModeProfiles.export(old, defaults, mode)
            assertEquals(.92f, profile["douyin_width_scale"])
            assertEquals(25, profile["douyin_video_lift_dp"])
            assertEquals(1.27f, profile["douyin_pub_scale"])
            assertFalse(profile.containsKey("douyin_enabled"))
            assertFalse(profile.containsKey("douyin_tab_order"))
            assertFalse(profile.containsKey("douyin_performance"))
        }
    }

    @Test fun appOverrideSwitchesItsProfileWithoutChangingSharedSettings() {
        val raw = mapOf(
            "douyin_width_scale" to .92f, "douyin_enabled" to false, "douyin_tab_order" to "[1,2]",
            ModeProfiles.key(STANDARD, "douyin_width_scale") to .8f,
            ModeProfiles.key(STANDARD, "douyin_pub_scale") to 1.1f,
            ModeProfiles.key(EXTREME, "douyin_video_lift_dp") to 17,
        )
        val standard = ModeProfiles.project(raw, defaults)
        val extreme = ModeProfiles.project(raw + ("douyin_performance" to "follow"), defaults)
        assertEquals(.8f, standard["douyin_width_scale"])
        assertEquals(32, standard["douyin_video_lift_dp"])
        assertEquals(1.1f, standard["douyin_pub_scale"])
        assertEquals(.92f, extreme["douyin_width_scale"])
        assertEquals(17, extreme["douyin_video_lift_dp"])
        assertEquals(1.27f, extreme["douyin_pub_scale"])
        for (p in listOf(standard, extreme)) {
            assertEquals(false, p["douyin_enabled"])
            assertEquals("[1,2]", p["douyin_tab_order"])
            assertFalse(p.keys.any(ModeProfiles::isProfileKey))
        }
        assertEquals(standard, ModeProfiles.project(raw + ("douyin_performance" to STANDARD), defaults))
    }

    @Test fun globalSwitchChangesFollowersAndNotPinnedApps() {
        val raw = mapOf(
            ModeProfiles.key(STANDARD, "xhs_width_scale") to .65f,
            ModeProfiles.key(EXTREME, "xhs_width_scale") to .75f,
            ModeProfiles.key(STANDARD, "douyin_width_scale") to .83f,
            ModeProfiles.key(EXTREME, "douyin_width_scale") to .96f,
        )
        val standard = ModeProfiles.project(raw + ("performance_mode" to STANDARD), defaults)
        val extreme = ModeProfiles.project(raw + ("performance_mode" to EXTREME), defaults)
        assertEquals(.65f, standard["xhs_width_scale"])
        assertEquals(.75f, extreme["xhs_width_scale"])
        assertEquals(.83f, standard["douyin_width_scale"])
        assertEquals(.83f, extreme["douyin_width_scale"])
    }

    @Test fun capsuleSizeFollowsEachAppsModeAndDefaultsToZeroForMissingValues() {
        val xhs = "xhs_capsule_size_percent"
        val douyin = "douyin_capsule_size_percent"
        val configuredDefaults = defaults + mapOf(xhs to 0, douyin to 0)
        val raw = mapOf(
            ModeProfiles.key(STANDARD, xhs) to -15,
            ModeProfiles.key(EXTREME, xhs) to 20,
            ModeProfiles.key(STANDARD, douyin) to 10,
        )
        for ((mode, size) in listOf(STANDARD to -15, EXTREME to 20)) {
            val manager = ModeProfiles.project(raw + ("performance_mode" to mode), configuredDefaults)
            val hook = ModeProfiles.project(raw + ("performance_mode" to mode), configuredDefaults, forHook = true)
            assertEquals(size, manager[xhs])
            assertEquals(size, hook[xhs])
            assertEquals(10, hook[douyin])
            assertEquals(size, ModeProfiles.export(raw, configuredDefaults, mode)[xhs])
            assertEquals(0, ModeProfiles.export(emptyMap<String, Any>(), configuredDefaults, mode)[xhs])
        }
        assertEquals(0, ModeProfiles.export(raw, configuredDefaults, EXTREME)[douyin])
    }

    @Test fun globalDisplaySettingsExportSeparatelyFromPerAppValues() {
        val suffixes = listOf("capsule_size_percent", "item_size_percent", "item_icon_size_percent", "item_text_size_percent")
        val sizeDefaults = defaults + (listOf("global", "xhs", "douyin").flatMap { key ->
            suffixes.map { "${key}_$it" to 0 }
        }).toMap()
        val raw = suffixes.flatMap { suffix ->
            listOf(
                ModeProfiles.key(STANDARD, "global_$suffix") to 20,
                ModeProfiles.key(STANDARD, "xhs_$suffix") to -10,
                ModeProfiles.key(EXTREME, "xhs_$suffix") to 5,
            )
        }.toMap()
        val manager = ModeProfiles.project(raw + ("performance_mode" to STANDARD), sizeDefaults)
        val hook = ModeProfiles.project(raw, sizeDefaults, forHook = true)
        val backup = ModeProfiles.export(raw, sizeDefaults, STANDARD)
        for (suffix in suffixes) {
            assertEquals(20, manager["global_$suffix"])
            assertEquals(-10, manager["xhs_$suffix"])
            assertFalse(hook.containsKey("global_$suffix"))
            assertEquals(5, hook["xhs_$suffix"])
            assertEquals(0, hook["douyin_$suffix"])
            assertEquals(20, backup["global_$suffix"])
            assertEquals(-10, backup["xhs_$suffix"])
        }
    }

    @Test fun onlyFixedTabLayoutsHideTheirUnusedSizeSetting() {
        for (key in listOf("twitter", "youtube", "spotify", "steam")) {
            assertTrue(key, ConfigDefaults.hasIconOnlyTabs(key))
            assertFalse(key, ConfigDefaults.hasTextOnlyTabs(key))
        }
        for (key in listOf("xhs", "douyin")) {
            assertFalse(key, ConfigDefaults.hasIconOnlyTabs(key))
            assertTrue(key, ConfigDefaults.hasTextOnlyTabs(key))
        }
        for (key in listOf("qq", "mm")) {
            assertFalse(key, ConfigDefaults.hasIconOnlyTabs(key))
            assertFalse(key, ConfigDefaults.hasTextOnlyTabs(key))
        }
    }

    @Test fun textOnlyScaleUsesItemAndTextWithoutAnIconContribution() {
        assertEquals(1f, TabItemSizes.DEFAULT.textOnlyScale(), .0001f)
        assertEquals(1f, TabItemSizes.of(0, 50, 0).textOnlyScale(), .0001f)
        assertEquals(1.1f, TabItemSizes.of(25, 50, -12).textOnlyScale(), .0001f)
        assertEquals(.75f, TabItemSizes.of(100, 0, -100).textOnlyScale(), .0001f)
    }

    @Test fun activeProfileCanOverrideLegacyTrueAndBothModesResetToDefaults() {
        val collapse = "xhs_collapse_on_scroll"
        val globalCollapse = "global_scroll_collapse"
        val configuredDefaults = defaults + mapOf(collapse to false, globalCollapse to false)
        val legacy = mapOf(collapse to true, globalCollapse to true)
        val raw = legacy + mapOf(
            ModeProfiles.key(EXTREME, collapse) to false,
            ModeProfiles.key(EXTREME, globalCollapse) to false,
        )
        val standard = ModeProfiles.project(raw + ("performance_mode" to STANDARD), configuredDefaults)
        val extreme = ModeProfiles.project(raw, configuredDefaults)
        assertEquals(true, standard[collapse])
        assertEquals(true, standard[globalCollapse])
        assertEquals(false, extreme[collapse])
        assertEquals(false, extreme[globalCollapse])
        for (mode in ModeProfiles.modes) {
            val reset = ModeProfiles.project(mapOf("performance_mode" to mode), configuredDefaults)
            assertEquals(false, reset[collapse])
            assertEquals(false, reset[globalCollapse])
        }
    }

    @Test fun standardPresetIsOnlyTheFallbackForStandardMode() {
        val width = "douyin_width_scale"
        val preset = mapOf(width to .98f, "douyin_enabled" to false, "selected_icon_color" to 123)
        val legacy = mapOf(width to .92f)
        val saved = legacy + (ModeProfiles.key(STANDARD, width) to .9f)
        val standard = ModeProfiles.project(emptyMap<String, Any>(), defaults, forHook = true, standard = preset)
        assertEquals(.98f, standard[width])
        assertEquals(true, standard["douyin_enabled"])
        assertEquals(123, standard["douyin_selected_icon_color"])
        assertEquals(0, standard["xhs_selected_icon_color"])
        assertEquals(.85f, ModeProfiles.export(emptyMap<String, Any>(), defaults, EXTREME, preset)[width])
        assertEquals(.92f, ModeProfiles.export(legacy, defaults, STANDARD, preset)[width])
        assertEquals(.9f, ModeProfiles.export(saved, defaults, STANDARD, preset)[width])
        assertEquals(.92f, ModeProfiles.export(saved, defaults, EXTREME, preset)[width])
    }

    @Test fun hookInheritsGlobalColorFromEachAppsModeAndKeepsProtocolFlat() {
        val raw = mapOf(
            ModeProfiles.key(STANDARD, "selected_icon_color") to 123,
            ModeProfiles.key(EXTREME, "selected_icon_color") to 456,
            ModeProfiles.key(EXTREME, "global_optics_blur") to 8,
        )
        val manager = ModeProfiles.project(raw, defaults)
        val hook = ModeProfiles.project(raw, defaults, forHook = true)
        assertEquals(0, manager["douyin_selected_icon_color"])
        assertEquals(8, manager["global_optics_blur"])
        assertEquals(123, hook["douyin_selected_icon_color"])
        assertEquals(456, hook["xhs_selected_icon_color"])
        assertEquals(0, hook["selected_icon_color"])
        assertFalse(hook.containsKey("global_optics_blur"))
        val custom = raw + (ModeProfiles.key(STANDARD, "douyin_selected_icon_color") to 789)
        assertEquals(789, ModeProfiles.project(custom, defaults, forHook = true)["douyin_selected_icon_color"])
    }
}
