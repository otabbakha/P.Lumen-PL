package app.plumen.update

import app.plumen.BuildConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** One part of the release notes, as the app shows it. */
sealed interface NoteBlock {
    data class Heading(val text: String) : NoteBlock
    data class Point(val text: String) : NoteBlock
    data class Paragraph(val text: String) : NoteBlock
    data class Picture(val url: String, val alt: String?) : NoteBlock
}

/** The notes of a release on GitHub (Markdown with a little HTML), taken apart for the app. */
object ReleaseNotes {
    private val HTML_PICTURE = Regex("<img\\s[^>]*>", RegexOption.IGNORE_CASE)
    private val MD_PICTURE = Regex("!\\[([^]]*)]\\(\\s*<?([^)\\s>]+)>?[^)]*\\)")
    private val COMMENT = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    /** Tags only: links in angle brackets and "3 < 5" stay. */
    private val TAG = Regex("</?[a-zA-Z][a-zA-Z0-9]*(\\s[^>]*)?/?>")
    private val LINK = Regex("\\[([^]]+)]\\([^)]*\\)")
    private val HEADING = Regex("#{1,6}\\s+(.+?)\\s*#*")
    private val POINT = Regex("[•*+-]\\s+(.+)")
    private val RULE = Regex("([-*_])(\\s*\\1){2,}")
    /** Stands in front of the number of a picture, on a line of its own. */
    private const val MARK = '\u0001'

    fun parse(body: String): List<NoteBlock> {
        val pictures = mutableListOf<NoteBlock.Picture?>()
        fun mark(url: String?, alt: String?): String {
            pictures += url?.let(::ownPicture)?.let { NoteBlock.Picture(it, alt?.let(::plain)?.ifBlank { null }) }
            return "\n$MARK${pictures.lastIndex}\n"
        }
        val text = body.replace("\r\n", "\n").replace(MARK.toString(), "").replace(COMMENT, "")
            .replace(HTML_PICTURE) { mark(attribute(it.value, "src"), attribute(it.value, "alt")) }
            .replace(MD_PICTURE) { mark(it.groupValues[2], it.groupValues[1]) }
            .replace(BREAK, "\n")
            .replace(TAG, "")

        val out = mutableListOf<NoteBlock>()
        var open = false // whether the next line still belongs to the last block
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || RULE.matches(line) || line.startsWith("```")) { open = false; continue }
            if (line[0] == MARK) {
                line.drop(1).toIntOrNull()?.let(pictures::getOrNull)?.let(out::add)
                open = false
                continue
            }
            val heading = HEADING.matchEntire(line)
            val point = POINT.matchEntire(line)
            val last = out.lastOrNull()
            when {
                heading != null -> { out += NoteBlock.Heading(plain(heading.groupValues[1])); open = false }
                point != null -> { out += NoteBlock.Point(plain(point.groupValues[1])); open = true }
                open && last is NoteBlock.Point -> out[out.lastIndex] = NoteBlock.Point(last.text + " " + plain(line))
                open && last is NoteBlock.Paragraph -> out[out.lastIndex] = NoteBlock.Paragraph(last.text + "\n" + plain(line))
                else -> { out += NoteBlock.Paragraph(plain(line)); open = true }
            }
        }
        return out
    }

    /** What the card shows: the points under "Highlights", or the first ones of the notes without that part. */
    fun highlights(blocks: List<NoteBlock>, max: Int = 3): List<String> {
        val at = blocks.indexOfFirst { it is NoteBlock.Heading && it.text.trim(':', ' ').equals("Highlights", ignoreCase = true) }
        val own = if (at < 0) emptyList() else blocks.drop(at + 1).takeWhile { it !is NoteBlock.Heading }.filterIsInstance<NoteBlock.Point>()
        return own.ifEmpty { blocks.filterIsInstance<NoteBlock.Point>() }.take(max).map { it.text }
    }

    /** The address if the picture lies in the app's own repository; no other server is asked. */
    internal fun ownPicture(address: String): String? {
        val u = address.replace("&amp;", "&").toHttpUrlOrNull() ?: return null
        val own = u.isHttps && u.host == "raw.githubusercontent.com" && u.port == 443 && u.username.isEmpty() &&
            u.encodedPath.startsWith("/${BuildConfig.UPDATE_REPO}/", ignoreCase = true)
        return if (own) u.toString() else null
    }

    private fun attribute(tag: String, name: String): String? =
        Regex("\\s$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE).find(tag)?.let { it.groupValues[2] + it.groupValues[3] }

    /** Without the signs for bold, code and links. */
    private fun plain(s: String): String = s
        .replace(LINK, "$1").replace("**", "").replace("__", "").replace("`", "")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ").replace("&amp;", "&")
        .trim()
}
