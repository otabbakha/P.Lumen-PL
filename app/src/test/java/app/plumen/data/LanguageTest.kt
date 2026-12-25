package app.plumen.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageTest {
    @Test fun withoutAChoiceTheAppFollowsThePhone() {
        assertEquals(Language.SYSTEM, Language.chosen(emptyList()))
        assertEquals(Language.PORTUGUESE, Language.chosen(listOf("pt")))
        // Chosen in Android's own settings, with a country.
        assertEquals(Language.FRENCH, Language.chosen(listOf("fr-BE")))
    }

    @Test fun thePhoneGivesTheFirstLanguageTheAppHas() {
        assertEquals(Language.PORTUGUESE, Language.of(listOf("pt-PT", "en-GB")))
        assertEquals(Language.GERMAN, Language.of(listOf("es-ES", "de-AT")))
        assertEquals(Language.ENGLISH, Language.of(listOf("es-ES"))); assertEquals(Language.ENGLISH, Language.of(emptyList()))
    }
}
