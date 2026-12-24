package app.plumen.ui

import app.plumen.car.ChargerLoad
import app.plumen.car.StoredCountry
import app.plumen.ui.screens.savedRows
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class SavedDataTest {
    private val before = Locale.getDefault()
    @Before fun english() = Locale.setDefault(Locale.UK)
    @After fun back() = Locale.setDefault(before)

    private fun stored(cc: String) = StoredCountry(cc, "2026-01-02", 10, 1_000)

    @Test fun theCountryWithTheCarComesFirst() {
        val names = mapOf("DE" to "Germany", "CZ" to "Czechia", "AT" to "Austria")
        val rows = savedRows(listOf(stored("AT"), stored("DE")), mapOf("CZ" to ChargerLoad(0.5f), "LU" to ChargerLoad(failed = true)), "DE") { names.getValue(it) }
        assertEquals(listOf("DE", "AT", "CZ"), rows.map { it.code })
        assertEquals(listOf(true, false, false), rows.map { it.here })
        assertEquals(null, rows.last().saved)
        // A failed one stays as long as its old file is there.
        assertEquals(true, savedRows(listOf(stored("AT")), mapOf("AT" to ChargerLoad(failed = true)), null) { it }.single().load!!.failed)
    }

    @Test fun sizesAndDays() {
        assertEquals("489\u00a0KB", Fmt.size(489_000))
        assertEquals("1\u00a0KB", Fmt.size(20))
        assertEquals("1.0\u00a0MB", Fmt.size(999_800))
        assertEquals("31.0\u00a0MB", Fmt.size(31_000_000))
        assertEquals("24 Dec", Fmt.day(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 25)))
        assertEquals("24 Dec 2025", Fmt.day(LocalDate.of(2025, 12, 24), LocalDate.of(2026, 1, 2)))
        Locale.setDefault(Locale.FRANCE)
        assertEquals("1,2\u00a0Mo", Fmt.size(1_200_000))
    }
}
