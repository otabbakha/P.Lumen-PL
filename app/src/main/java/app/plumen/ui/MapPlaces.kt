package app.plumen.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.plumen.R
import app.plumen.domain.OpeningHours
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.geojson.Point
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.hypot

/** A shop, museum and so on, as the map data has it. [id]: its number there. */
data class MapPlace(val name: String?, val cls: String, val sub: String, val lat: Double, val lon: Double, val id: Long?) {
    val sort: PlaceSort? get() = PlaceSort.of(cls, sub)

    /** The name to show. Doctors often work under their own name, and some clinics say more than they should: null. */
    val shown: String? get() = name?.trim()?.ifEmpty { null }?.takeIf { sort?.nameless != true && !(cls == "hospital" && DISCREET.containsMatchIn(it)) }

    private companion object {
        val DISCREET = Regex("psych|sucht|addict|drog|drug|désint|entzug|détox|detox|rehab|toxico|forens|hospi[zc]|palliativ", RegexOption.IGNORE_CASE)
    }
}

/** What a place is: its picture on the map and its name for the user. The classes are those of the map data (OpenMapTiles). */
enum class PlaceSort(val icon: PlaceIcon, @StringRes val label: Int, private vararg val of: String, val nameless: Boolean = false) {
    SUPERMARKET(PlaceIcon.SHOP, R.string.poi_supermarket, "supermarket"), STORE(PlaceIcon.SHOP, R.string.poi_store, "department_store"), MARKET(PlaceIcon.SHOP, R.string.poi_market, "marketplace"),
    RESTAURANT(PlaceIcon.FOOD, R.string.poi_restaurant, "restaurant"), FAST_FOOD(PlaceIcon.FOOD, R.string.poi_fast_food, "fast_food", "food_court"),
    CAFE(PlaceIcon.CAFE, R.string.poi_cafe, "cafe"), ICE(PlaceIcon.CAFE, R.string.poi_ice, "ice_cream"),
    PHARMACY(PlaceIcon.PHARMACY, R.string.poi_pharmacy, "pharmacy"), HOSPITAL(PlaceIcon.HEALTH, R.string.poi_hospital, "hospital"), CLINIC(PlaceIcon.HEALTH, R.string.poi_clinic, "clinic", "nursing_home"),
    DOCTOR(PlaceIcon.HEALTH, R.string.poi_doctor, "doctors", nameless = true), DENTIST(PlaceIcon.HEALTH, R.string.poi_dentist, "dentist", nameless = true),
    MUSEUM(PlaceIcon.MUSEUM, R.string.poi_museum, "museum"), VIEW(PlaceIcon.SIGHT, R.string.poi_view, "viewpoint"), ZOO(PlaceIcon.SIGHT, R.string.poi_zoo, "zoo"),
    SIGHT(PlaceIcon.SIGHT, R.string.poi_sight, "attraction", "monument", "castle", "ruins"), WORSHIP(PlaceIcon.WORSHIP, R.string.poi_worship, "place_of_worship"),
    PLAYGROUND(PlaceIcon.PLAYGROUND, R.string.poi_playground, "playground"), STOP(PlaceIcon.BUS, R.string.poi_stop, "tram_stop", "bus_stop", "bus_station", "bus"),
    STATION(PlaceIcon.TRAIN, R.string.poi_station, "station", "halt", "railway"), PARKING(PlaceIcon.PARKING, R.string.poi_parking, "parking"),
    ;

    companion object {
        /** The [sub]class says more; where the data has something else there (the faith, for example), the class counts. */
        fun of(cls: String, sub: String): PlaceSort? = entries.firstOrNull { sub in it.of } ?: entries.firstOrNull { cls in it.of }
    }
}

/** The pictures, in the map's style as [key]. [big]: what one may look for; the others are smaller and grey. */
enum class PlaceIcon(val dark: Int, val light: Int, val big: Boolean, val path: String) {
    SHOP(0xFF8A6AD6.toInt(), 0xFF7B58C6.toInt(), true, "M3 4h2.6l2.3 11h9.8l2.2-8H6.3M10.2 19.3a1.1 1.1 0 1 1-2.2 0a1.1 1.1 0 1 1 2.2 0M17.8 19.3a1.1 1.1 0 1 1-2.2 0a1.1 1.1 0 1 1 2.2 0"),
    FOOD(0xFFCE6A4E.toInt(), 0xFFC2614A.toInt(), true, "M5 3v5a2.8 2.8 0 0 0 5.6 0V3M7.8 3v18M17.5 21v-7.5h-3V8.5c0-3 1.200-5.200 3-5.500z"),
    CAFE(0xFFCE6A4E.toInt(), 0xFFC2614A.toInt(), true, "M4 9h12v6a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4zM16 10.500h1.500a2.500 2.500 0 0 1 0 5H16M8 3.500v2M12 3.500v2"),
    PHARMACY(0xFFB9529F.toInt(), 0xFFA03F8A.toInt(), true, "M9.5 4h5v5.5H20v5h-5.5V20h-5v-5.5H4v-5h5.5z"),
    HEALTH(0xFFB9529F.toInt(), 0xFFA03F8A.toInt(), true, "M4 4h16v16H4zM12 8v8M8 12h8"),
    MUSEUM(0xFF2E9791.toInt(), 0xFF2A8A84.toInt(), true, "M3 9l9-5.5L21 9zM6 9v8M10 9v8M14 9v8M18 9v8M3.5 20.500h17"),
    SIGHT(0xFF2E9791.toInt(), 0xFF2A8A84.toInt(), true, "M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.100L12 17l-5.4 2.900 1-6.100-4.400-4.300 6.100-.900z"),
    WORSHIP(GREY_DARK, GREY_LIGHT, false, "M4 20.500v-8.500l8-8 8 8v8.500zM9.500 20.500v-4a2.500 2.500 0 0 1 5 0v4"),
    PLAYGROUND(GREY_DARK, GREY_LIGHT, false, "M3.500 20.500L8 4h8l4.500 16.500M10 4v9.500M14 4v9.500M9 13.500h6"),
    BUS(GREY_DARK, GREY_LIGHT, false, "M5 4.500h14v12H5zM5 11h14M8 16.500v3M16 16.500v3"),
    TRAIN(GREY_DARK, GREY_LIGHT, false, "M7 3h10v13H7zM7 10h10M9.500 16L7 21M14.500 16l2.500 5"),
    PARKING(GREY_DARK, GREY_LIGHT, false, "M8.500 20.500v-17h5a4.800 4.800 0 0 1 0 9.600h-5"),
    ;

    val key get() = "place_" + name.lowercase()
    fun color(onDark: Boolean) = if (onDark) dark else light
}

private const val GREY_DARK = 0xFF666E7B.toInt()
private const val GREY_LIGHT = 0xFF6A7080.toInt()

/** The round picture of a place, [radius] in dp without its edge. */
internal fun placePicture(ctx: Context, icon: PlaceIcon, dark: Boolean, radius: Float): Bitmap = mapBitmap(ctx, 2 * radius + 2.5f, 2 * radius + 2.5f) { c ->
    val d = ctx.resources.displayMetrics.density
    val r = c.width / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = mapGround(dark); c.drawCircle(r, r, r, paint)
    paint.color = icon.color(dark); c.drawCircle(r, r, radius * d, paint)
    val scale = radius * 1.12f * d / 24f
    c.translate(r - 12 * scale, r - 12 * scale); c.scale(scale, scale)
    paint.color = 0xFFFFFFFF.toInt(); paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.4f; paint.strokeJoin = Paint.Join.ROUND; paint.strokeCap = Paint.Cap.ROUND
    c.drawPath(androidx.core.graphics.PathParser.createPathFromPathData(icon.path), paint)
}

/** All pictures for the style of the map. */
internal fun placePictures(ctx: Context, dark: Boolean): Map<String, Bitmap> = PlaceIcon.entries.associate { it.key to placePicture(ctx, it, dark, if (it.big) 8f else 6f) }

/** The layers of `map_places.json`. */
private val LAYERS = arrayOf("places_parking", "places_stop", "places_food_few", "places_food", "places_health", "places_main")

/** The place nearest to [tap], at most [reach] pixels away. */
internal fun MapLibreMap.placeAt(tap: PointF, reach: Float): MapPlace? = queryRenderedFeatures(RectF(tap.x - reach, tap.y - reach, tap.x + reach, tap.y + reach), *LAYERS).mapNotNull { f ->
    val at = f.geometry() as? Point ?: return@mapNotNull null
    fun text(k: String) = if (f.hasNonNullValueForProperty(k)) f.getStringProperty(k) else null
    val place = MapPlace(text("name:latin") ?: text("name"), text("class").orEmpty(), text("subclass").orEmpty(), at.latitude(), at.longitude(), f.id()?.toDoubleOrNull()?.toLong())
    val on = projection.toScreenLocation(org.maplibre.android.geometry.LatLng(place.lat, place.lon))
    place.takeIf { it.sort != null }?.let { it to hypot(on.x - tap.x, on.y - tap.y) }
}.filter { it.second <= reach }.minByOrNull { it.second }?.first

/** What OpenStreetMap says about a place; each part only when it is there. */
@kotlinx.serialization.Serializable
data class PlaceDetails(val address: String? = null, val hours: String? = null, val phone: String? = null, val web: String? = null)

/** The sheet of a tapped place: name and kind, and below what is known about it. */
@Composable
internal fun MapPlaceSheet(place: MapPlace, busy: Boolean, onDismiss: () -> Unit, onRoute: (Found) -> Unit, onSave: (Found) -> Unit) {
    val p = P.c
    val ctx = LocalContext.current
    val sort = place.sort ?: return
    val kind = stringResource(sort.label)
    val title = place.shown ?: kind
    // Null while it loads, and after that a pair with null when nobody answered.
    val found by produceState<Pair<PlaceDetails?, Unit>?>(null, place) { value = Places.details(ctx, place) to Unit }
    val picture = remember(sort, p.dark) { placePicture(ctx, sort.icon, p.dark, 20f).asImageBitmap() }
    Sheet(title, onDismiss, head = {
        Image(picture, null, Modifier.size(43.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Txt(title, size = 20, weight = FontWeight.SemiBold)
            if (title != kind) Txt(kind, size = 13, color = p.muted)
        }
    }) {
        MapPlaceFacts(found, if (place.shown == null) null else ({ what -> ctx.open(what) }))
        Spacer(Modifier.height(14.dp))
        val f = Found(title, found?.first?.address.orEmpty(), place.lat, place.lon)
        val route: @Composable (Modifier) -> Unit = { PButton(stringResource(R.string.map_route_here), it, icon = Ic.flag, selected = true, busy = busy) { onRoute(f) } }
        val save: @Composable (Modifier) -> Unit = { PButton(stringResource(R.string.map_save_place), it, icon = Ic.bookmark) { onSave(f) } }
        if (largeFont) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { route(Modifier.fillMaxWidth()); save(Modifier.fillMaxWidth()) }
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { route(Modifier.weight(1f)); save(Modifier.weight(1f)) }
    }
}

private fun Context.open(what: Uri) { runCatching { startActivity(Intent(if (what.scheme == "tel") Intent.ACTION_DIAL else Intent.ACTION_VIEW, what)) } }

/** [onOpen] null: telephone and website are left out, they would give the name away. */
@Composable
internal fun MapPlaceFacts(found: Pair<PlaceDetails?, Unit>?, onOpen: ((Uri) -> Unit)?, now: LocalDateTime = LocalDateTime.now()) {
    val p = P.c
    if (found == null) { Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) { DotSpinner(20.dp, p.gold) }; return }
    val d = found.first
    val hours = remember(d) { d?.hours?.let(OpeningHours::parse) }
    val phone = d?.phone.takeIf { onOpen != null }; val web = d?.web.takeIf { onOpen != null }
    if (d?.address == null && hours == null && phone == null && web == null) {
        Txt(stringResource(if (d == null) R.string.poi_failed else R.string.poi_nothing), size = 13, color = p.muted, modifier = Modifier.padding(horizontal = 4.dp))
        return
    }
    SheetCard {
        d?.address?.let { row { ListRow(Ic.pin, it, chevron = false) } }
        hours?.let { row { Hours(it, now) } }
        phone?.let { n -> row { ListRow(Ic.phone, n) { onOpen?.invoke(Uri.fromParts("tel", n, null)) } } }
        web?.let { w -> row { ListRow(Ic.globe, Uri.parse(w).host.orEmpty().removePrefix("www.")) { onOpen?.invoke(Uri.parse(w)) } } }
    }
    Txt(stringResource(R.string.poi_note), size = 12, color = p.dim, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
}

@Composable
private fun Hours(h: OpeningHours, now: LocalDateTime) {
    val p = P.c
    if (h.always) { ListRow(Ic.clock, stringResource(R.string.poi_always), chevron = false); return }
    val closed = stringResource(R.string.poi_closed)
    fun text(l: List<OpeningHours.Span>) = if (l.isEmpty()) closed else l.joinToString(", ")
    val today = h.on(now.dayOfWeek)
    // Shortly after midnight the hours of yesterday may still run.
    val rest = h.until(now)?.let { stringResource(R.string.poi_until, it.toString()) }
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        Box(contentAlignment = Alignment.CenterEnd) {
            ListRow(Ic.clock, stringResource(R.string.poi_today, listOfNotNull(rest, text(today).takeIf { rest == null || today.isNotEmpty() }).joinToString(", ")), chevron = false) { open = !open }
            Icon(Ic.down, null, tint = p.dim, modifier = Modifier.size(18.dp).rotate(if (open) 180f else 0f))
        }
        Unfold(open) {
            h.week().forEach { (days, l) ->
                Row(Modifier.fillMaxWidth().padding(start = 34.dp, bottom = 8.dp)) {
                    Txt(listOf(days.first(), days.last()).distinct().joinToString("–") { it.short() }, size = 14, color = p.muted, modifier = Modifier.weight(0.4f))
                    Txt(text(l), size = 14, modifier = Modifier.weight(0.6f))
                }
            }
        }
    }
}

private fun DayOfWeek.short() = getDisplayName(TextStyle.SHORT, Locale.getDefault()).removeSuffix(".")

object TmpAt { fun MapLibreMap.at(p: PointF) = placeAt(p, 60f) }
