package app.plumen.domain

import app.plumen.core.AppJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/**
 * One thing that is new for the user, from res/raw/news.json. Whoever changes something people notice adds an
 * entry at the end with the next [id], in all four languages. [beta]: only a fix of a beta, not shown in a stable version.
 * [picture]: it is shown too, from assets/news, see [picture]; at most three of a version, small ones, and never for something fixed.
 */
@Serializable
data class NewsItem(val id: Int, val kind: Kind, val title: Map<String, String>, val text: Map<String, String>, val beta: Boolean = false, val picture: Boolean = false) {
    /** In the order they are shown. */
    @Serializable
    enum class Kind { @kotlinx.serialization.SerialName("new") NEW, @kotlinx.serialization.SerialName("better") BETTER, @kotlinx.serialization.SerialName("fixed") FIXED }

    fun title(language: String) = title[language] ?: title.getValue("en")
    fun text(language: String) = text[language] ?: text.getValue("en")

    companion object {
        /** Four files for each: light and dark, in German and in English for everybody else. */
        fun picture(id: Int, dark: Boolean, language: String) = "news/${id}_${if (dark) "dark" else "light"}_${if (language == "de") "de" else "en"}.webp"
    }
}

/** What changed with an update. The phone remembers the highest number seen, so skipped versions are in it too. */
object News {
    fun parse(json: String): List<NewsItem> = AppJson.decodeFromString(ListSerializer(NewsItem.serializer()), json)

    /** The entries after [seen], or all with 0; [beta]: a beta version is running. */
    fun since(all: List<NewsItem>, seen: Int, beta: Boolean): List<NewsItem> = all.filter { it.id > seen && (beta || !it.beta) }

    /** By kind, the newest first; kinds without an entry are left out. */
    fun grouped(items: List<NewsItem>): List<Pair<NewsItem.Kind, List<NewsItem>>> =
        NewsItem.Kind.entries.mapNotNull { k -> items.filter { it.kind == k }.sortedByDescending { it.id }.takeIf { it.isNotEmpty() }?.let { k to it } }
}
