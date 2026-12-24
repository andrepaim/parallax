package dev.parallax.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceTest {
    @Test fun onlyDeviceAppearanceFollowsChangesToNightMode() {
        val defaults = ReaderSettings()
        for (deviceDark in listOf(false, true)) {
            assertEquals(deviceDark, defaults.appearance.isDark(deviceDark))
            assertFalse(Appearance.LIGHT.isDark(deviceDark))
            assertTrue(Appearance.DARK.isDark(deviceDark))
        }
    }
}
