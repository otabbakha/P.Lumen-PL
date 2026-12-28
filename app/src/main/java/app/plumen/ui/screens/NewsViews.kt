package app.plumen.ui.screens

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.plumen.BuildConfig
import app.plumen.R
import app.plumen.domain.News
import app.plumen.domain.NewsItem
import app.plumen.ui.Divider
import app.plumen.ui.GlassColumn
import app.plumen.ui.P
import app.plumen.ui.PButton
import app.plumen.ui.TallSheet
import app.plumen.ui.Txt

/** Which news this phone has shown; not in a backup. */
class NewsStore(private val ctx: Context, beta: Boolean = BuildConfig.VERSION_NAME.contains("beta")) {
    private val prefs = ctx.getSharedPreferences("news", Context.MODE_PRIVATE)
    /** Every entry for the running version. */
    val all: List<NewsItem> by lazy {
        runCatching { News.since(News.parse(ctx.resources.openRawResource(R.raw.news).bufferedReader().use { it.readText() }), 0, beta) }.getOrDefault(emptyList())
    }

    fun unseen(): List<NewsItem> = News.since(all, prefs.getInt(SEEN, 0), beta = true)
    fun seen() { all.maxOfOrNull { it.id }?.let { prefs.edit().putInt(SEEN, it).apply() } }
    /** For somebody new everything is new: nothing to tell. */
    fun firstStart() { if (!prefs.contains(SEEN)) seen() }

    private companion object { const val SEEN = "seen" }
}

/** What changed, as high as it needs to be. OK, the cross and a swipe all close it. */
@Composable
internal fun NewsSheet(items: List<NewsItem>, onDismiss: () -> Unit) = TallSheet(onDismiss, fit = true) { close -> NewsList(items, close) }

@Composable
internal fun NewsList(items: List<NewsItem>, onClose: () -> Unit) {
    val p = P.c
    val language = LocalConfiguration.current.locales[0].language
    Column(Modifier.fillMaxWidth()) {
        GlassColumn(rememberScrollState(), title = { SheetTitle(stringResource(R.string.news_title), stringResource(R.string.version_n, BuildConfig.VERSION_NAME), onClose) }, Modifier.weight(1f, fill = false)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp)) {
                News.grouped(items).forEachIndexed { i, (kind, list) ->
                    Txt(stringResource(name(kind)), size = 16, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = if (i == 0) 0.dp else 16.dp, bottom = 4.dp).semantics { heading() })
                    list.forEach { NewsPoint(it.title(language), it.text(language)); if (it.picture) NewsPicture(it.id, language) }
                }
            }
        }
        Divider()
        Column(Modifier.padding(horizontal = 18.dp).padding(top = 10.dp, bottom = 14.dp).navigationBarsPadding()) {
            PButton(stringResource(R.string.ok), Modifier.fillMaxWidth(), main = true, onClick = onClose)
        }
    }
}

private fun name(kind: NewsItem.Kind) = when (kind) {
    NewsItem.Kind.NEW -> R.string.news_new
    NewsItem.Kind.BETTER -> R.string.news_better
    NewsItem.Kind.FIXED -> R.string.news_fixed
}

/** What the point above looks like in the app, in the colours in use; in German or else in English. It comes with the app: nothing is loaded for it. */
@Composable
private fun NewsPicture(id: Int, language: String) {
    val p = P.c
    val ctx = LocalContext.current
    val name = NewsItem.picture(id, p.dark, language)
    val picture = remember(name) { runCatching { java.io.File(ctx.filesDir, name.replace("/", "_")).inputStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()?.asImageBitmap() } ?: return
    val shape = RoundedCornerShape(18.dp)
    Image(picture, null, Modifier.padding(top = 6.dp, bottom = 10.dp).fillMaxWidth().clip(shape).border(1.dp, p.border, shape), contentScale = ContentScale.FillWidth)
}

@Composable
private fun NewsPoint(title: String, text: String) {
    val p = P.c
    // As high as the first line, so the dot stays beside it with a large system font too.
    val line = with(LocalDensity.current) { 20.sp.toDp() }
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Box(Modifier.width(16.dp).height(line), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.padding(start = 2.dp).size(5.dp).background(p.active, CircleShape))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = p.text, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp)
        }
    }
}
