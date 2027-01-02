package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** All values here are made up. */
class LevelDoubtTest {
    private val t0 = 1_700_000_000L
    private fun p(min: Int, soc: Double, wh: Double?, at: Long? = t0 + min * 60L) = SocPoint(t0 + min * 60L, soc, load = BatteryLoad(wh, 40_000.0, null, at))

    @Test fun `a level that falls without the energy waits for the next report`() {
        val last = p(0, 31.0, 11_200.0)
        val wrong = p(5, 22.0, 11_150.0)
        val doubt = LevelDoubt.of(last, wrong, null)!!
        assertEquals(22.0, doubt.said, 0.0); assertEquals(31.0, doubt.kept, 0.0)
        assertEquals("the same report read again", doubt, LevelDoubt.of(last, wrong, doubt))
        assertNull("right again", LevelDoubt.of(last, p(10, 31.0, 11_100.0), doubt))
        assertNull("confirmed by a newer report", LevelDoubt.of(last, p(10, 22.0, 11_100.0), doubt))
        // The next time it waits again.
        assertNotNull(LevelDoubt.of(p(10, 31.0, 11_100.0), p(15, 40.0, 11_120.0), doubt))
        assertEquals(doubt, LevelDoubt.decode(doubt.encode())); assertNull(LevelDoubt.decode("")); assertNull(LevelDoubt.decode("a;b;c"))
    }

    @Test fun `a real change counts at once`() {
        val last = p(0, 31.0, 11_200.0)
        assertNull("driven", LevelDoubt.of(last, p(20, 22.0, 7_900.0), null))
        assertNull("charged", LevelDoubt.of(last, p(20, 40.0, 14_800.0), null))
        assertNull("small", LevelDoubt.of(last, p(20, 29.0, 11_200.0), null))
        assertNull("no energy reported", LevelDoubt.of(last, p(20, 22.0, null), null))
        assertNull("the energy is an old one", LevelDoubt.of(last, p(20, 22.0, 11_200.0, at = t0), null))
        assertNull(LevelDoubt.of(null, last, null))
    }
}
