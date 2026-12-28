package app.plumen.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
import app.plumen.ui.Ic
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
    if (app.plumen.ui.tmpGlass) {
        Column(Modifier.fillMaxWidth()) {
            app.plumen.ui.GlassBox(rememberScrollState(), app.plumen.ui.LocalHandle.current!!, {
                Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Txt(stringResource(R.string.news_title), size = 19, weight = FontWeight.SemiBold)
                        Txt(stringResource(R.string.version_n, "0.3.10"), size = 13, color = p.muted)
                    }
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) {
                        Icon(Ic.close, stringResource(R.string.close), tint = p.muted, modifier = Modifier.size(20.dp))
                    }
                }
            }, Modifier.weight(1f, fill = false)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp)) {
                    News.grouped(items).forEachIndexed { i, (kind, list) ->
                        Txt(stringResource(name(kind)), size = 16, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = if (i == 0) 0.dp else 16.dp, bottom = 4.dp))
                        list.forEach { NewsPoint(it.title(language), it.text(language)); TmpNewsPicture(it.id, language) }
                    }
                }
            }
            Divider()
            Column(Modifier.padding(horizontal = 18.dp).padding(top = 10.dp, bottom = 14.dp).navigationBarsPadding()) {
                PButton(stringResource(R.string.ok), Modifier.fillMaxWidth(), main = true, onClick = onClose)
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Txt(stringResource(R.string.news_title), size = 19, weight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                Txt(stringResource(R.string.version_n, BuildConfig.VERSION_NAME), size = 13, color = p.muted)
            }
            Box(Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Ic.close, stringResource(R.string.close), tint = p.muted, modifier = Modifier.size(20.dp))
            }
        }
        Divider()
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(top = 2.dp, bottom = 16.dp)) {
            News.grouped(items).forEach { (kind, list) ->
                Txt(stringResource(name(kind)), size = 16, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() })
                list.forEach { NewsPoint(it.title(language), it.text(language)) }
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
