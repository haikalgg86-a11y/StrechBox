package com.stretchbox.app.data

import com.stretchbox.app.core.RatioPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileRepositoryTest {

    @Test
    fun `serializeProfiles and parseProfiles preserve full profile fields on round-trip`() {
        val input = linkedMapOf(
            "com.tencent.ig" to GameProfile(
                packageName = "com.tencent.ig",
                appName = "PUBG Mobile",
                enabled = true,
                resolutionW = 1080,
                resolutionH = 1440,
                dpi = 440,
                ratioPreset = RatioPreset.RATIO_4_3,
                scalePercent = 85,
                orientationLock = OrientationLock.LANDSCAPE,
                stretchMode = StretchMode.FREEFORM_IPAD,
                triggerResizeHack = true,
                revertDelayMs = 2000L,
            ),
            "com.mobile.legends" to GameProfile(
                packageName = "com.mobile.legends",
                appName = "Mobile Legends",
                enabled = false,
                resolutionW = 1200,
                resolutionH = 1504,
                dpi = 360,
                ratioPreset = RatioPreset.RATIO_5_4,
                scalePercent = 100,
                orientationLock = OrientationLock.DEFAULT,
                triggerResizeHack = false,
                revertDelayMs = 1500L,
            ),
        )

        val json = ProfileRepository.serializeProfiles(input)
        val parsed = ProfileRepository.parseProfiles(json)

        assertEquals(input, parsed)
    }

    @Test
    fun `parseProfiles handles empty, malformed, and partially invalid JSON cleanly`() {
        assertTrue(ProfileRepository.parseProfiles("").isEmpty())
        assertTrue(ProfileRepository.parseProfiles("   ").isEmpty())
        assertTrue(ProfileRepository.parseProfiles("{not valid json").isEmpty())
        assertTrue(ProfileRepository.parseProfiles("""{"unexpected":"object"}""").isEmpty())
        assertTrue(ProfileRepository.parseProfiles("[1, true, null]").isEmpty())

        val mixed = """
            [
              {"packageName": null, "resolutionW": 1080, "resolutionH": 1440, "dpi": 400},
              {"packageName": "", "resolutionW": 1080, "resolutionH": 1440, "dpi": 400},
              {"packageName": "com.bad.size", "resolutionW": 0, "resolutionH": 1440, "dpi": 400},
              {"packageName": "com.bad.types", "resolutionW": "oops", "resolutionH": 1440, "dpi": 400},
              {
                "packageName": "com.valid.game",
                "appName": null,
                "enabled": true,
                "resolutionW": 1080,
                "resolutionH": 1440,
                "dpi": 900,
                "ratioPreset": "UNKNOWN_PRESET",
                "scalePercent": 25,
                "orientationLock": "UPSIDE_DOWN",
                "triggerResizeHack": true,
                "revertDelayMs": -500
              }
            ]
        """.trimIndent()

        val parsed = ProfileRepository.parseProfiles(mixed)
        assertEquals(1, parsed.size)
        val valid = parsed.getValue("com.valid.game")
        assertEquals("com.valid.game", valid.appName)
        assertTrue(valid.enabled)
        assertEquals(640, valid.dpi)
        assertEquals(RatioPreset.RATIO_4_3, valid.ratioPreset)
        assertEquals(50, valid.scalePercent)
        assertEquals(OrientationLock.DEFAULT, valid.orientationLock)
        assertTrue(valid.triggerResizeHack)
        assertEquals(0L, valid.revertDelayMs)
    }

    @Test
    fun `EngineSettings clamped enforces polling and revert delay bounds`() {
        val tooLow = EngineSettings(
            autoStretchEnabled = true,
            pollingIntervalMs = 250L,
            defaultRevertDelayMs = -100L,
            bootAutoResetEnabled = false,
            floatingHudEnabled = true,
            dryRunMode = true,
        ).clamped()
        assertEquals(1000L, tooLow.pollingIntervalMs)
        assertEquals(0L, tooLow.defaultRevertDelayMs)
        assertTrue(tooLow.autoStretchEnabled)
        assertTrue(tooLow.dryRunMode)

        val tooHigh = EngineSettings(
            pollingIntervalMs = 9999L,
            defaultRevertDelayMs = 120_000L,
        ).clamped()
        assertEquals(2000L, tooHigh.pollingIntervalMs)
        assertEquals(30_000L, tooHigh.defaultRevertDelayMs)

        val inRange = EngineSettings(
            pollingIntervalMs = 1500L,
            defaultRevertDelayMs = 2500L,
        ).clamped()
        assertEquals(1500L, inRange.pollingIntervalMs)
        assertEquals(2500L, inRange.defaultRevertDelayMs)
    }
}
