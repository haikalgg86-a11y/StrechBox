package com.stretchbox.app.service

import com.stretchbox.app.data.GameProfile
import com.stretchbox.app.data.StretchMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundTrackerTest {

    private fun gameProfile(
        pkg: String,
        enabled: Boolean = true,
        resizeHack: Boolean = false,
        revertDelayMs: Long = 1500L,
    ) = GameProfile(
        packageName = pkg,
        appName = pkg,
        enabled = enabled,
        resolutionW = 1080,
        resolutionH = 1440,
        dpi = 440,
        triggerResizeHack = resizeHack,
        revertDelayMs = revertDelayMs,
    )

    @Test
    fun `entering enabled profile applies it once and ignores repeated ticks`() {
        val decider = ForegroundTransitionDecider()
        val profiles = mapOf(
            "com.game.one" to gameProfile("com.game.one", enabled = true, resizeHack = true),
            "com.game.disabled" to gameProfile("com.game.disabled", enabled = false),
        )

        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("com.android.launcher", profiles, 1500L, 1_000L),
        )
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("com.game.disabled", profiles, 1500L, 2_000L),
        )

        val apply = decider.onForegroundObserved("com.game.one", profiles, 1500L, 3_000L)
        assertTrue(apply is TransitionAction.ApplyProfile)
        assertEquals("com.game.one", (apply as TransitionAction.ApplyProfile).profile.packageName)
        assertEquals("com.game.one", decider.activeProfilePackage)

        // Subsequent polls in the same game should not re-apply.
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("com.game.one", profiles, 1500L, 4_500L),
        )
    }

    @Test
    fun `leaving profiled app debounces revert by revertDelayMs and cancels if returned`() {
        val decider = ForegroundTransitionDecider()
        val profiles = mapOf(
            "com.game.one" to gameProfile("com.game.one", enabled = true, resizeHack = true, revertDelayMs = 2_000L),
        )

        assertTrue(
            decider.onForegroundObserved("com.game.one", profiles, 1500L, 10_000L)
                is TransitionAction.ApplyProfile,
        )

        // Brief switch to another app under 2000ms must not revert yet.
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("com.android.systemui", profiles, 1500L, 11_000L),
        )
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("com.android.launcher", profiles, 1500L, 12_500L),
        )

        // Returning to the profiled game before delay expires cancels pending revert.
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("com.game.one", profiles, 1500L, 12_800L),
        )
        assertEquals("com.game.one", decider.activeProfilePackage)

        // Leaving again starts a fresh debounce window.
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("com.android.launcher", profiles, 1500L, 13_000L),
        )
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("com.android.launcher", profiles, 1500L, 14_999L),
        )

        val revert = decider.onForegroundObserved("com.android.launcher", profiles, 1500L, 15_000L)
        assertEquals(TransitionAction.RevertToNative("com.game.one", hadResizeHack = true), revert)
        assertNull(decider.activeProfilePackage)
    }

    @Test
    fun `switching directly between two enabled profiles applies the new profile immediately`() {
        val decider = ForegroundTransitionDecider()
        val profiles = mapOf(
            "com.game.one" to gameProfile("com.game.one", enabled = true),
            "com.game.two" to gameProfile("com.game.two", enabled = true, resizeHack = true),
        )

        assertTrue(
            decider.onForegroundObserved("com.game.one", profiles, 1500L, 1_000L)
                is TransitionAction.ApplyProfile,
        )
        val switchAction = decider.onForegroundObserved("com.game.two", profiles, 1500L, 2_000L)
        assertTrue(switchAction is TransitionAction.ApplyProfile)
        assertEquals("com.game.two", (switchAction as TransitionAction.ApplyProfile).profile.packageName)
        assertEquals("com.game.two", decider.activeProfilePackage)
    }

    @Test
    fun `null or blank foreground observations are ignored without starting leave timer`() {
        val decider = ForegroundTransitionDecider()
        val profiles = mapOf("com.game.one" to gameProfile("com.game.one", enabled = true, revertDelayMs = 1_000L))

        assertTrue(
            decider.onForegroundObserved("com.game.one", profiles, 1500L, 1_000L)
                is TransitionAction.ApplyProfile,
        )
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved(null, profiles, 1500L, 2_000L),
        )
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("   ", profiles, 1500L, 5_000L),
        )
        assertEquals("com.game.one", decider.activeProfilePackage)
    }

    @Test
    fun `suppressActive prevents immediate re-apply until foreground leaves the game`() {
        val decider = ForegroundTransitionDecider()
        val profiles = mapOf("com.game.one" to gameProfile("com.game.one", enabled = true))

        assertTrue(
            decider.onForegroundObserved("com.game.one", profiles, 1500L, 1_000L)
                is TransitionAction.ApplyProfile,
        )
        decider.suppressActive()
        assertNull(decider.activeProfilePackage)

        // Staying inside the same game must not re-apply right after manual Reset Screen Now.
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("com.game.one", profiles, 1500L, 2_500L),
        )

        // Leaving to launcher clears suppression so re-entering the game later applies again.
        assertEquals(
            TransitionAction.None,
            decider.onForegroundObserved("com.android.launcher", profiles, 1500L, 4_000L),
        )
        assertTrue(
            decider.onForegroundObserved("com.game.one", profiles, 1500L, 5_000L)
                is TransitionAction.ApplyProfile,
        )
    }

    @Test
    fun `freeform iPad profile reverts without wm size reset`() {
        val decider = ForegroundTransitionDecider()
        val profiles = mapOf(
            "com.tencent.ig" to gameProfile("com.tencent.ig", enabled = true, revertDelayMs = 0L)
                .copy(stretchMode = StretchMode.FREEFORM_IPAD),
        )

        assertTrue(
            decider.onForegroundObserved("com.tencent.ig", profiles, 1500L, 1_000L)
                is TransitionAction.ApplyProfile,
        )
        val revert = decider.onForegroundObserved("com.android.launcher", profiles, 1500L, 2_000L)
        assertEquals(
            TransitionAction.RevertToNative("com.tencent.ig", hadResizeHack = true, hadWmSize = false),
            revert,
        )
    }
}
