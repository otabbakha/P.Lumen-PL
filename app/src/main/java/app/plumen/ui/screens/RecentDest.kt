package app.plumen.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.core.AppJson
import app.plumen.domain.MyPlace
import app.plumen.domain.MyPlaces
import app.plumen.ui.Found
import app.plumen.ui.Ic
import app.plumen.ui.P
import app.plumen.ui.SectionLabel
import app.plumen.ui.SheetCard
import app.plumen.ui.Txt
import kotlinx.serialization.builtins.ListSerializer

/** The last destinations a route was planned to, newest first. */
internal object RecentDest {
    const val MAX = 5
    /** The same destination, or one of My places. Closer than [MyPlaces.HOME_RADIUS_M], so a restaurant beside the office stays. */
    private const val SAME_M = 50.0

    private fun same(a: Found, lat: Double, lon: Double) = MyPlaces.distanceM(a.lat, a.lon, lat, lon) <= SAME_M

    /** Without those that are in My places: they have their own button. */
    fun shown(list: List<Found>, places: List<MyPlace>): List<Found> = list.filter { f -> places.none { same(f, it.lat, it.lon) } }

    /** [list] after a route to [dest] was planned. */
    fun add(list: List<Found>, dest: Found, places: List<MyPlace>): List<Found> =
        shown(listOf(dest) + list.filterNot { same(it, dest.lat, dest.lon) }, places).take(MAX)
}

/** One file on this phone, outside of backups and problem reports. */
internal class RecentStore(private val file: java.io.File) {
    constructor(ctx: android.content.Context) : this(java.io.File(ctx.noBackupFilesDir, "recent.json"))

    private val format = ListSerializer(Found.serializer())

    /** Empty without a file; an unreadable one is deleted. */
    fun load(): List<Found> {
        if (!file.exists()) return emptyList()
        return runCatching { AppJson.decodeFromString(format, file.readText()) }.getOrElse { file.delete(); emptyList() }.take(RecentDest.MAX)
    }

    @Synchronized fun save(list: List<Found>) {
        if (list.isEmpty()) { file.delete(); return }
        val part = java.io.File(file.path + ".part")
        part.writeText(AppJson.encodeToString(format, list))
        if (!part.renameTo(file)) part.delete()
    }
}

/** The last destinations below the empty search field. A tap fills in the destination, nothing starts by itself. */
@Composable
internal fun RecentList(list: List<Found>, onPick: (Found) -> Unit, onRemove: (Found) -> Unit, onClear: () -> Unit) {
    val p = P.c
    Column {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(stringResource(R.string.recent_dest), Modifier.weight(1f))
            Box(
                Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClear).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Txt(stringResource(R.string.clear), size = 13, weight = FontWeight.Medium, color = p.muted) }
        }
        SheetCard {
            list.forEach { f ->
                row {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onPick(f) }.padding(vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Ic.clock, null, tint = p.muted, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Txt(f.name, size = 15)
                                if (f.detail.isNotBlank()) Txt(f.detail, size = 12, color = p.dim)
                            }
                        }
                        // The cross stands at the edge like the other marks of the list; its touch area reaches further in.
                        Box(
                            Modifier.offset(x = 7.dp).size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onRemove(f) },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Ic.close, stringResource(R.string.remove) + ", " + f.name, tint = p.dim, modifier = Modifier.size(16.dp)) }
                    }
                }
            }
        }
    }
}
