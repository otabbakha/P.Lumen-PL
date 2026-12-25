package app.plumen.domain

import app.plumen.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class HiddenFunctionsTest {
    private val missing = setOf("HORN")
    private val before = AppSettings(unsupported = setOf("DOORS"))

    @Test fun hidingAgainIsTheSameAsBefore() {
        assertEquals(setOf("DOORS", "HORN"), HiddenFunctions.hidden(before, missing))
        assertEquals(emptySet<String>(), HiddenFunctions.shownAgain(before, missing))
        val shown = HiddenFunctions.show(before, missing)
        assertEquals(emptySet<String>(), HiddenFunctions.hidden(shown, missing))
        assertEquals(setOf("DOORS", "HORN"), HiddenFunctions.shownAgain(shown, missing))
        assertEquals(before, HiddenFunctions.hide(shown))
    }

    @Test fun whatTheCarRefusesInBetweenStaysHidden() {
        // The same change that a refused command makes.
        val refused = HiddenFunctions.show(before, missing).let { it.copy(unsupported = it.unsupported + "LIGHTS", keepShown = it.keepShown - "LIGHTS") }
        assertEquals(setOf("LIGHTS"), HiddenFunctions.hidden(refused, missing))
        assertEquals(setOf("DOORS", "HORN"), HiddenFunctions.shownAgain(refused, missing))
        assertEquals(setOf("DOORS", "HORN", "LIGHTS"), HiddenFunctions.hidden(HiddenFunctions.hide(refused), missing))
    }

    @Test fun nothingIsLeftToHideWhenTheCarRefusesAllAgain() {
        val refused = HiddenFunctions.show(before, emptySet()).copy(unsupported = setOf("DOORS"))
        assertEquals(emptySet<String>(), HiddenFunctions.shownAgain(refused, emptySet()))
    }
}
