package app.plumen.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBackupsTest {
    private val eight = (1..8).fold(AutoBackups()) { b, i -> b.worked("file$i") }

    @Test fun `all stay unless a number is chosen`() {
        assertEquals(emptyList<String>(), eight.surplus())
        assertEquals(listOf("file1", "file2", "file3"), eight.copy(keep = 5).surplus())
        assertEquals(emptyList<String>(), eight.copy(keep = 10).surplus())
        assertEquals(emptyList<String>(), AutoBackups(keep = 5).surplus())
    }

    @Test fun `one that could not be deleted is tried again`() {
        val b = eight.copy(keep = 5).without(listOf("file1", "file3"))
        assertEquals(listOf("file2"), b.surplus())
        assertEquals(listOf("file2", "file4"), b.worked("file9").surplus())
    }

    @Test fun `the same file counts once`() = assertEquals(listOf("a", "b"), AutoBackups().worked("b").worked("a").worked("b").written)

    @Test fun `told once until a backup has worked`() {
        assertTrue(eight.tell)
        val failed = eight.failed(100)
        assertFalse(failed.tell)
        assertEquals("nothing is lost by a failure", eight.written, failed.written)
        assertFalse(failed.failed(200).tell)
        assertEquals(200, failed.failed(200).failedAt)
        val works = failed.worked("file9")
        assertEquals(0, works.failedAt)
        assertTrue(works.tell)
    }
}
