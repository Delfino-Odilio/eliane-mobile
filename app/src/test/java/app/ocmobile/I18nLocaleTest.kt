package app.ocmobile

import app.ocmobile.data.I18n
import org.junit.Assert.assertTrue
import org.junit.Test

class I18nLocaleTest {
    @Test fun indonesianSupported() {
        assertTrue("id" in I18n.supported)
    }

    @Test fun russianSupported() {
        assertTrue("ru" in I18n.supported)
    }

    @Test fun portugueseSupported() {
        assertTrue("pt" in I18n.supported)
    }
}
