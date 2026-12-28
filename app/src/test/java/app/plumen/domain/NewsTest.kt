package app.plumen.domain

import android.app.Application
import android.content.Context
import app.plumen.ui.screens.NewsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NewsTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val file = News.parse(File("src/main/res/raw/news.json").readText())
    private fun item(id: Int, kind: NewsItem.Kind = NewsItem.Kind.NEW, beta: Boolean = false) = NewsItem(id, kind, mapOf("en" to "T$id"), mapOf("en" to "x"), beta)

    @Test fun everyEntryIsCompleteAndShort() {
        assertTrue(file.isNotEmpty())
        assertEquals("numbers rise by one", (1..file.size).toList(), file.map { it.id })
        val languages = setOf("en", "de", "fr", "pt")
        file.forEach { n ->
            assertEquals("title ${n.id}", languages, n.title.keys); assertEquals("text ${n.id}", languages, n.text.keys)
            n.title.values.forEach { assertTrue(it, it.length in 3..40) }
            // Two lines in the sheet.
            n.text.values.forEach { assertTrue(it, it.length in 10..90 && it.endsWith(".")) }
        }
    }

    @Test fun picturesAreThereAndSmall() {
        val shown = file.filter { it.picture }
        assertTrue("nothing fixed", shown.none { it.kind == NewsItem.Kind.FIXED })
        val names = shown.flatMap { n -> listOf(true, false).flatMap { dark -> listOf("de", "en").map { NewsItem.picture(n.id, dark, it) } } }
        names.forEach { assertTrue(it, File("src/main/assets/$it").length() in 1..30 * 1024L) }
        val all = File("src/main/assets/news").listFiles().orEmpty()
        assertEquals("no file without an entry", names.toSet(), all.map { "news/" + it.name }.toSet())
        assertTrue(all.sumOf { it.length() } < 1024 * 1024)
        assertEquals("news/7_light_en.webp", NewsItem.picture(7, false, "pt"))
    }

    @Test fun onlyWhatIsNotSeenYet() {
        val all = listOf(item(1), item(2, beta = true), item(3, NewsItem.Kind.FIXED), item(4))
        assertEquals("a skipped version is in it too", listOf(2, 3, 4), News.since(all, 1, beta = true).map { it.id })
        assertEquals("fixes of a beta only in a beta", listOf(3, 4), News.since(all, 1, beta = false).map { it.id })
        assertEquals(emptyList<NewsItem>(), News.since(all, 4, beta = true))
        assertEquals("empty kinds are left out, the newest first", listOf(NewsItem.Kind.NEW to listOf(4, 2, 1), NewsItem.Kind.FIXED to listOf(3)), News.grouped(all).map { (k, l) -> k to l.map { it.id } })
        assertEquals("another language of the phone", "T1", all[0].title("es"))
    }

    @Test fun shownOnceAfterAnUpdateAndNeverToSomebodyNew() {
        val updated = NewsStore(ctx)
        assertEquals(updated.all, updated.unseen())
        assertTrue("until it was closed", NewsStore(ctx).unseen().isNotEmpty())
        updated.seen()
        assertTrue(NewsStore(ctx).unseen().isEmpty())
        assertEquals("the page in Settings still has them", updated.all, NewsStore(ctx).all)
        ctx.getSharedPreferences("news", Context.MODE_PRIVATE).edit().clear().commit()
        NewsStore(ctx).firstStart()
        assertTrue(NewsStore(ctx).unseen().isEmpty())
        // Setup run again after an update: what is new is still told.
        ctx.getSharedPreferences("news", Context.MODE_PRIVATE).edit().putInt("seen", 1).commit()
        NewsStore(ctx).firstStart()
        assertEquals(updated.all.size - 1, NewsStore(ctx).unseen().size)
    }
}
