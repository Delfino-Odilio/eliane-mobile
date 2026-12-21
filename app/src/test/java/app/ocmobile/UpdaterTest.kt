package app.ocmobile

import app.ocmobile.data.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test fun sameBaseIgnoresStage() {
        assertTrue(Updater.sameBase("v0.0.4-beta-2", "0.0.4 beta-3"))
        assertTrue(Updater.sameBase("v1.2.3", "1.2.3"))
        assertFalse(Updater.sameBase("v0.0.3-beta-6", "0.0.4 beta-3"))
        assertFalse(Updater.sameBase("lixo", "0.0.4"))
    }

    @Test fun compareOrdersStages() {
        assertTrue(Updater.compare("v0.0.4-beta-3", "0.0.4 beta-2") > 0)
        assertTrue(Updater.compare("v0.0.4", "0.0.4 beta-9") > 0)
        assertEquals(0, Updater.compare("v0.0.4-beta-2", "0.0.4 beta-2"))
    }

    @Test fun trustedUrlOnlyOwnRepo() {
        assertTrue(Updater.trustedUrl("https://github.com/Delfino-Odilio/eliane-mobile/releases/download/v0.0.4-beta-2/eliane-mobile-v0.0.4-beta-2.apk"))
        assertFalse(Updater.trustedUrl("http://github.com/Delfino-Odilio/eliane-mobile/releases/download/v1/x.apk"))
        assertFalse(Updater.trustedUrl("https://github.com/outro/eliane-mobile/releases/download/v1/x.apk"))
        assertFalse(Updater.trustedUrl("https://evil.example/x.apk"))
    }
}
