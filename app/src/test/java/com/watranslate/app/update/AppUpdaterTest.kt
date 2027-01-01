package com.watranslate.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun detectsNewerVersionsAccurately() {
        assertTrue(AppUpdater.isNewerVersion("v1.0.2", "1.0.1"))
        assertTrue(AppUpdater.isNewerVersion("1.1.0", "1.0.9"))
        assertTrue(AppUpdater.isNewerVersion("v2.0.0", "1.9.9"))
        assertFalse(AppUpdater.isNewerVersion("v1.0.1", "1.0.1"))
        assertFalse(AppUpdater.isNewerVersion("1.0.0", "1.0.1"))
    }
}
