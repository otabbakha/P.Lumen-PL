package app.plumen.car

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.Session
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarLocation
import androidx.car.app.model.Distance
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.ForegroundCarColorSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Metadata
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Place
import androidx.car.app.model.PlaceListMapTemplate
import androidx.car.app.model.PlaceMarker
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.validation.HostValidator
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.core.LogText
import app.plumen.data.Units
import app.plumen.domain.CarState
import app.plumen.domain.MyPlaces
import app.plumen.domain.PlaceKind
import app.plumen.domain.StopsDone
import app.plumen.domain.VehicleStatus
import app.plumen.route.Road
import app.plumen.route.RoutePoint
import app.plumen.ui.Fmt
import app.plumen.ui.screens.RecentDest
import app.plumen.ui.screens.RecentStore
import app.plumen.ui.screens.RouteStore
import app.plumen.ui.screens.placeOnRoad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Entry point for Android Auto. Only the real Android Auto host may connect. */
class PlumenCarService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        HostValidator.Builder(applicationContext)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            .build()

    override fun onCreateSession(): Session = CarSession()
}

private class CarSession : Session() {
    /** The first answer is there, also when it was none. */
    private val asked = MutableStateFlow(false)

    override fun onCreateScreen(intent: Intent): Screen {
        val repo = carContext.plumen.repository
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch(Dispatchers.IO) { runCatching { repo.putKv(CAR_KEY, describe(carContext)) } }
                while (true) {
                    // In the car it is on the road or charging: every minute, as in the background while driving.
                    val age = repo.status.value?.let { System.currentTimeMillis() / 1000 - it.fetchedAt }
                    if (age == null || age !in 0 until EVERY_SEC - 5) withContext(Dispatchers.IO) { runCatching { repo.refresh(why = LogText.CAR) } }
                    asked.value = true
                    delay(EVERY_SEC * 1000)
                }
            }
        }
        return HomeScreen(carContext, asked)
    }

    /** Day and night have their own picture. */
    override fun onCarConfigurationChanged(newConfiguration: Configuration) {
        runCatching { carContext.getCarService(ScreenManager::class.java).top.invalidate() }
    }

    companion object {
        const val EVERY_SEC = 60L
        /** For the problem report: what this car can show. Not part of backups. */
        const val CAR_KEY = "raw:car_display"

        private fun describe(c: CarContext): String {
            val limits = c.getCarService(ConstraintManager::class.java)
            fun limit(type: Int) = runCatching { limits.getContentLimit(type) }.getOrNull() ?: "–"
            val size = c.resources.configuration
            return "level ${c.level} · rows ${limit(ConstraintManager.CONTENT_LIMIT_TYPE_PANE)} · list ${limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)}" +
                " · places ${limit(ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST)} · ${size.screenWidthDp}×${size.screenHeightDp} dp, ${size.densityDpi} dpi · ${if (c.isDarkMode) "night" else "day"} · ${CarText.font}"
        }
    }
}

private val CarContext.plumen get() = applicationContext as PLumenApp

/** What the car display understands; 1 until it has said so. */
internal val CarContext.level get() = runCatching { carAppApiLevel }.getOrDefault(1)

/** How many places or lines fit differs from car to car; more than that is refused. */
private fun CarContext.most(type: Int): Int = runCatching { getCarService(ConstraintManager::class.java).getContentLimit(type) }.getOrDefault(6)

/**
 * The start page, the one for driving and the one for charging: values on the left, the drawn picture on the right, two buttons.
 * Android Auto closes an app after five new pages in a row. New values on the same page do not count as
 * long as the title, the names of the rows and their number stay, so they never change here.
 */
internal abstract class ValuesScreen(ctx: CarContext, protected val asked: StateFlow<Boolean>, protected var data: AutoHome?) : Screen(ctx) {
    protected val repo = ctx.plumen.repository
    private val picture = CarPicture(ctx)
    private var title: String? = null

    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(repo.status, asked, repo.loaded) { s, a, l -> Triple(s, a, l) }.collect { (s, a, loaded) ->
                    // The title is fixed with the first page, so the stored battery health has to be there. The demo has its own.
                    if (!loaded && !repo.settings.value.demo || s == null && !a) return@collect
                    val d = s?.let { AutoHome.load(ctx.plumen, it) } ?: AutoHome.EMPTY
                    data = d
                    invalidate()
                    onData(d)
                }
            }
        }
    }

    protected open fun onData(d: AutoHome) {}

    /** Stands above the battery in the picture. */
    protected open fun speed(d: AutoHome): String? = null

    /** The fixed names of the rows with their lines. */
    protected abstract fun rows(d: AutoHome, picture: Boolean): List<Pair<Int, List<List<Part>>>>

    override fun onGetTemplate(): Template {
        val c = carContext
        val d = data ?: return PaneTemplate.Builder(Pane.Builder().setLoading(true).build())
            .setTitle(c.getString(R.string.app_name)).setHeaderAction(Action.APP_ICON).build()
        val drawn = c.level >= 4
        val image = if (drawn) picture.get(PictureOf(c.isDarkMode, d.level, d.limit, d.charging, d.route.takeIf { !d.charging }?.copy(restKm = null), speed(d), d.curve)) else null
        // Read once: a battery health that arrives later would change the title.
        val name = title ?: (c.getString(R.string.app_name) + (soh()?.let { " · SOH " + Fmt.pct(it) } ?: "")).also { title = it }
        return valuesTemplate(c, name, valueRows(c, rows(d, drawn)), image, Fmt.time(d.updatedAt), ::refresh, { openRoute(d.route) }) { screenManager.push(ChargersScreen(c)) }
    }

    private fun soh() = if (repo.settings.value.demo) repo.status.value?.soh else repo.health.value?.pct

    private fun openRoute(route: AutoRoute?) = screenManager.push(if (route != null) RouteScreen(carContext, route) else WhereToScreen(carContext))

    private fun refresh() {
        val before = repo.status.value?.updatedAt
        lifecycleScope.launch {
            val s = withContext(Dispatchers.IO) { runCatching { repo.refresh(force = true, why = LogText.CAR) }.getOrNull() }
            val text = if (s == null) R.string.cmd_err_connection else if (s.updatedAt == before) R.string.aa_no_new_data else return@launch
            CarToast.makeText(carContext, text, CarToast.LENGTH_SHORT).show()
        }
    }
}

/** The rows of a page: each with its fixed name and up to two lines of values. */
internal fun valueRows(c: CarContext, rows: List<Pair<Int, List<List<Part>>>>): List<Row> =
    CarText.lines(c, rows.map { it.second }).mapIndexed { i, lines ->
        Row.Builder().setTitle(c.getString(rows[i].first)).apply { lines.forEach { addText(it) } }.build()
    }

internal fun valuesTemplate(
    c: CarContext, title: String, rows: List<Row>, picture: android.graphics.Bitmap?, time: String,
    onRefresh: () -> Unit, onRoute: () -> Unit, onChargers: () -> Unit,
): Template {
    val pane = Pane.Builder()
    rows.forEach { pane.addRow(it) }
    if (picture != null) pane.setImage(CarIcon.Builder(IconCompat.createWithBitmap(picture)).build())
    pane.addAction(Action.Builder().setTitle(c.getString(R.string.aa_route_planner)).setOnClickListener { onRoute() }.build())
    pane.addAction(Action.Builder().setTitle(c.getString(R.string.aa_nearest)).setBackgroundColor(ACCENT)
        .apply { if (c.level >= 4) setFlags(Action.FLAG_PRIMARY) }.setOnClickListener { onChargers() }.build())
    val strip = ActionStrip.Builder().addAction(Action.Builder().setIcon(carIcon(c, R.drawable.ic_a_refresh)).setTitle(time).setOnClickListener { onRefresh() }.build()).build()
    return PaneTemplate.Builder(pane.build()).setTitle(title).setHeaderAction(Action.APP_ICON).setActionStrip(strip).build()
}

/** Start page: range and last trip. While driving or charging, the page for it lies on top. */
internal class HomeScreen(ctx: CarContext, asked: StateFlow<Boolean>) : ValuesScreen(ctx, asked, null) {
    /** What was opened already: each only once per drive or charge, so going back from it works. */
    private var opened: CarState? = null

    override fun rows(d: AutoHome, picture: Boolean) = listOf(
        R.string.aa_range to CarText.range(d, picture),
        R.string.aa_last_trip to CarText.trip(carContext, d.trip, carContext.isDarkMode),
    )

    override fun onData(d: AutoHome) {
        val now = if (d.charging) CarState.CHARGING else if (d.onRoad) CarState.DRIVING else null
        if (now == opened || now != null && screenManager.top !== this) return
        opened = now
        when (now) {
            CarState.CHARGING -> screenManager.push(ChargingScreen(carContext, asked, d))
            CarState.DRIVING -> screenManager.push(DrivingScreen(carContext, asked, d))
            else -> {}
        }
    }
}

/**
 * On the road: the start page with the trip under way. A row that changes its name is a new page for
 * Android Auto, closing this one goes back a page: any number of drives stays within the limit.
 */
internal class DrivingScreen(ctx: CarContext, asked: StateFlow<Boolean>, first: AutoHome) : ValuesScreen(ctx, asked, first) {
    override fun rows(d: AutoHome, picture: Boolean) = listOf(
        R.string.aa_range to CarText.range(d, picture),
        R.string.aa_trip to CarText.trip(carContext, d.run, carContext.isDarkMode),
    )

    override fun speed(d: AutoHome) = CarText.speed(d.run)

    override fun onData(d: AutoHome) { if (!d.onRoad) finish() }
}

/** While charging, closed the same way. */
internal class ChargingScreen(ctx: CarContext, asked: StateFlow<Boolean>, first: AutoHome) : ValuesScreen(ctx, asked, first) {
    override fun rows(d: AutoHome, picture: Boolean) = listOf(
        R.string.state_charging to CarText.charging(carContext, d),
        R.string.aa_last_trip to CarText.chargingTrip(d.trip),
    )

    override fun onData(d: AutoHome) { if (!d.charging) finish() }
}

private fun distance(km: Double): DistanceSpan {
    val v = Units.dist(km)
    val unit = if (v < 9.95) if (Units.miles) Distance.UNIT_MILES_P1 else Distance.UNIT_KILOMETERS_P1 else if (Units.miles) Distance.UNIT_MILES else Distance.UNIT_KILOMETERS
    return DistanceSpan.create(Distance.create(v, unit))
}

/** A place in a list beside the map: its marker, the name, the way there with [after] behind it, and a last line, [short] where [detail] does not fit. */
internal fun placeRow(c: CarContext, name: String, lat: Double, lon: Double, pin: android.graphics.Bitmap, km: Double, before: String, after: String, detail: CharSequence?, short: CharSequence? = null, onClick: () -> Unit): Row {
    val way = SpannableStringBuilder(before).append(" ").append(after)
    way.setSpan(distance(km), before.length, before.length + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    val marker = PlaceMarker.Builder().setIcon(CarIcon.Builder(IconCompat.createWithBitmap(pin)).build(), PlaceMarker.TYPE_IMAGE).build()
    return Row.Builder().setTitle(name.ifEmpty { c.getString(R.string.charger_unnamed) }).addText(way)
        .apply { if (!detail.isNullOrEmpty()) addText(androidx.car.app.model.CarText.Builder(detail).apply { if (short != null) addVariant(short) }.build()) }
        .setMetadata(Metadata.Builder().setPlace(Place.Builder(CarLocation.create(lat, lon)).setMarker(marker).build()).build())
        .setOnClickListener { onClick() }.build()
}

private fun chargersStrip(s: Screen) = ActionStrip.Builder().addAction(
    Action.Builder().setTitle(s.carContext.getString(R.string.aa_chargers)).setOnClickListener { s.screenManager.push(ChargersScreen(s.carContext)) }.build(),
).build()

/** The route planned on the phone with its charging stops. */
internal class RouteScreen(ctx: CarContext, private val route: AutoRoute) : Screen(ctx) {
    override fun onGetTemplate(): Template {
        val items = ItemList.Builder()
        routeRows(carContext, route, carContext.most(ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST)) { lat, lon, name -> navigate(lat, lon, name) }.forEach { items.addItem(it) }
        return PlaceListMapTemplate.Builder().setTitle(carContext.getString(R.string.aa_route_title, Units.distance.short)).setHeaderAction(Action.BACK)
            .setActionStrip(chargersStrip(this)).setItemList(items.build()).build()
    }
}

internal fun routeRows(c: CarContext, r: AutoRoute, most: Int, open: (Double, Double, String) -> Unit): List<Row> {
    val dark = c.isDarkMode
    fun arrive(soc: Double?, about: Boolean, unknown: Boolean) = if (soc == null && !unknown) "" else " · " + c.getString(R.string.aa_arrive_with, Fmt.approx(about && soc != null, Fmt.pct(soc)))
    // Those behind the car are left out; the others keep their numbers.
    val ahead = (0..r.stops.size).filter { it !in r.done }
    val first = ahead.first()
    return shownStops(ahead.size, ahead.indexOfFirst { it >= r.target }, most).map { ahead[it] }.map { i ->
        val next = i == r.target
        val s = r.stops.getOrNull(i)
        val unknown = r.unknown && i == first
        if (s == null) placeRow(c, r.name.ifEmpty { c.getString(R.string.destination) }, r.lat, r.lon, CarPicture.pin(c, null, next, dark), r.km, "", arrive(r.arriveSoc, r.about, unknown),
            c.getString(if (r.arriveSoc == null && !unknown) R.string.route_stops_missing else R.string.destination)) { open(r.lat, r.lon, r.name) }
        else {
            val charge = SpannableStringBuilder(c.getString(R.string.aa_charge_to, Fmt.pct(s.departSoc), Fmt.duration(s.chargeMin * 60L)))
            charge.setSpan(ForegroundCarColorSpan.create(CarColor.GREEN), 0, charge.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            placeRow(c, s.name, s.lat, s.lon, CarPicture.pin(c, "${i + 1}", next, dark), s.km, "", arrive(s.arriveSoc, s.about, unknown), charge) { open(s.lat, s.lon, s.name) }
        }
    }
}

/** Without a planned route: My places and the last destinations, to open in the navigation app. */
internal class WhereToScreen(ctx: CarContext) : Screen(ctx) {
    private class Goal(val icon: Int, val name: String, val kind: Int, val lat: Double, val lon: Double)
    private var goals: List<Goal>? = null

    init {
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) {
                val places = runCatching { MyPlaces.decode(ctx.plumen.repository.kv(MyPlaces.KEY)) }.getOrDefault(emptyList())
                MyPlaces.sorted(places).map { p ->
                    when (p.kind) {
                        PlaceKind.HOME -> Goal(R.drawable.ic_a_home, ctx.getString(R.string.place_home), R.string.set_places, p.lat, p.lon)
                        PlaceKind.WORK -> Goal(R.drawable.ic_a_work, ctx.getString(R.string.place_work), R.string.set_places, p.lat, p.lon)
                        PlaceKind.CUSTOM -> Goal(R.drawable.ic_q_pin, p.name, R.string.set_places, p.lat, p.lon)
                    }
                } + RecentDest.shown(RecentStore(ctx).load(), places).map { Goal(R.drawable.ic_a_clock, it.name, R.string.recent_dest, it.lat, it.lon) }
            }
            goals = list.filter { it.name.isNotBlank() }
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val b = ListTemplate.Builder().setTitle(c.getString(R.string.aa_where_to)).setHeaderAction(Action.BACK).setActionStrip(chargersStrip(this))
        val l = goals ?: return b.setLoading(true).build()
        val items = ItemList.Builder()
        if (l.isEmpty()) items.setNoItemsMessage(c.getString(R.string.aa_where_to_empty))
        l.take(c.most(ConstraintManager.CONTENT_LIMIT_TYPE_LIST)).forEach { g ->
            items.addItem(Row.Builder().setTitle(g.name).addText(c.getString(g.kind)).setImage(carIcon(c, g.icon)).setOnClickListener { navigate(g.lat, g.lon, g.name) }.build())
        }
        return b.setSingleList(items.build()).build()
    }
}

/**
 * Charging stations around the place the car reported last, the nearest first. On a planned route, while it only reports its
 * mileage, around the place on the road it has come to; those behind it come last.
 */
internal class ChargersScreen(ctx: CarContext) : Screen(ctx) {
    private val repo = ctx.plumen.repository
    private var list: List<Charger>? = null
    private var failed = false
    private var onRoute = false

    init {
        lifecycleScope.launch {
            val s = repo.status.value
            val route = s?.let { onTheWay(it) }
            onRoute = route != null
            val lat = route?.second?.lat ?: s?.latitude; val lon = route?.second?.lon ?: s?.longitude
            val st = repo.settings.value
            val most = ctx.most(ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST)
            list = if (lat == null || lon == null) emptyList()
            else runCatching {
                val count = minOf(st.aaCount, most)
                // On the way some more, to have enough in front of the car.
                val some = if (route == null) count else count * AHEAD
                Chargers(app.plumen.api.Http.client, repo.chargerFiles).near(lat, lon, emptySet(), st.aaRadiusKm, some, st.aaMinKw, st.aaPlug)
                    .let { l -> if (route == null) l else aheadFirst(l, route.first, route.second).take(count) }
                    .map { it.copy(preferred = Chargers.matches(it.operator, st.preferredNetworks)) }
            }.getOrElse { failed = true; emptyList() }
            invalidate()
        }
    }

    /** The planned road and where on it the car is by now; null when that is not known. */
    private suspend fun onTheWay(s: VehicleStatus): Pair<Road, RoutePoint>? = withContext(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis() / 1000
            if (s.charging || repo.liveTrip()?.running(now) != true) return@withContext null
            val p = RouteStore(carContext.plumen).load(repo.vehicleId, now)?.planned ?: return@withContext null
            val done = repo.stopsDone()?.takeIf { it.at == p.at } ?: StopsDone(p.at)
            p.placeOnRoad(done, s, now)?.let { p.plan.road to it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val b = PlaceListMapTemplate.Builder().setTitle(c.getString(if (onRoute) R.string.aa_along_route else R.string.aa_from_parking)).setHeaderAction(Action.BACK)
        val l = list ?: return b.setLoading(true).build()
        val items = ItemList.Builder()
        if (l.isEmpty()) items.setNoItemsMessage(
            if (failed) c.getString(R.string.aa_chargers_failed) else c.getString(R.string.aa_chargers_none, Fmt.km(repo.settings.value.aaRadiusKm.toDouble())))
        l.forEachIndexed { i, ch -> items.addItem(chargerRow(c, i, ch) { navigate(ch.lat, ch.lon, ch.name) }) }
        return b.setItemList(items.build()).build()
    }
}

/** So many times the stations that are shown are looked at on the way. */
private const val AHEAD = 5

/** Those the car has passed go to the end, otherwise the order stays. */
internal fun aheadFirst(list: List<Charger>, road: Road, here: RoutePoint): List<Charger> =
    list.partition { !road.isBehind(it.lat, it.lon, here) }.let { (ahead, behind) -> ahead + behind }

internal fun chargerRow(c: CarContext, i: Int, ch: Charger, open: () -> Unit): Row {
    fun power(points: Int?, kw: Double?) = points?.let { p -> kw?.let { "$p × ${Fmt.n(it)} kW" } ?: "$p ×" } ?: kw?.let { "${Fmt.n(it)} kW" }
    fun detail(vararg power: String?) = listOfNotNull(
        power.filterNotNull().joinToString(", ").ifEmpty { null },
        listOfNotNull("CCS".takeIf { ch.ccs }, c.getString(R.string.plug_type2).takeIf { ch.type2 }).joinToString(" / ").ifEmpty { null },
        c.getString(R.string.pref_network_short).takeIf { ch.preferred },
    ).joinToString(" · ")
    val strongest = power(ch.points, ch.maxKw)
    return placeRow(
        c, ch.name, ch.lat, ch.lon, CarPicture.pin(c, "${i + 1}", i == 0, c.isDarkMode), ch.distanceKm, "\u2248 ", "",
        detail(strongest, ch.slower?.let { power(it.points, it.kw) }), ch.slower?.let { detail(strongest) }, open,
    )
}

/** Hands the place to the chosen navigation app (Settings › Navigation and map), else to the car's default. */
private fun Screen.navigate(lat: Double, lon: Double, name: String) {
    val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(name.ifEmpty { carContext.getString(R.string.charger_unnamed) })})")
    val pkg = carContext.plumen.repository.settings.value.navApp
    val chosen = pkg.isNotEmpty() && runCatching {
        carContext.startCarApp(Intent(CarContext.ACTION_NAVIGATE, uri).setPackage(pkg))
    }.isSuccess
    if (!chosen) runCatching { carContext.startCarApp(Intent(CarContext.ACTION_NAVIGATE, uri)) }
        .onFailure { CarToast.makeText(carContext, R.string.aa_no_nav_app, CarToast.LENGTH_LONG).show() }
}
