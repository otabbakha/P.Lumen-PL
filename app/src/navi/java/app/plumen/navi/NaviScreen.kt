package app.plumen.navi

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.lifecycleScope
import app.plumen.PLumenApp
import app.plumen.R
import app.plumen.car.level
import app.plumen.domain.MyPlaces
import app.plumen.domain.PlaceKind
import app.plumen.ui.screens.RecentDest
import app.plumen.ui.screens.RecentStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun icon(c: CarContext, id: Int) = CarIcon.Builder(IconCompat.createWithResource(c, id)).build()

/** The map with the next turn and the arrival; without a destination only the map. */
internal class NaviScreen(ctx: CarContext, private val map: CarSurface, private val auto: () -> Boolean) : Screen(ctx) {
    private val navi = Navigator.of(ctx)

    init {
        lifecycleScope.launch {
            var last: Any? = null
            navi.state.collect { val what = Signs.what(it); if (what != last) { last = what; invalidate() } }
        }
        if (!PhonePosition.allowed(ctx)) askPlace()
    }

    private fun askPlace() {
        CarToast.makeText(carContext, R.string.navi_need_place, CarToast.LENGTH_LONG).show()
        runCatching { carContext.requestPermissions(PhonePosition.PERMISSIONS, ContextCompat.getMainExecutor(carContext)) { _, _ -> navi.locate(); invalidate() } }
    }

    override fun onGetTemplate(): Template = naviTemplate(carContext, navi.state.value, PhonePosition.allowed(carContext), object : Taps {
        override fun allow() = askPlace()
        override fun where() = screenManager.push(GoalsScreen(carContext, auto))
        override fun overview() = map.overview()
        override fun end() { navi.end(); map.center() }
        override fun nearer(by: Double) = map.nearer(by)
        override fun center() = map.center()
    })
}

/** What can be tapped beside the map. */
internal interface Taps {
    fun allow(); fun where(); fun overview(); fun end(); fun nearer(by: Double); fun center()
}

internal fun naviTemplate(c: CarContext, s: NaviState, allowed: Boolean, on: Taps): Template {
    fun button(text: Int, go: () -> Unit) = Action.Builder().setTitle(c.getString(text)).setOnClickListener(go).build()
    fun action(id: Int, go: () -> Unit) = Action.Builder().setIcon(icon(c, id)).setOnClickListener(go).build()
    val strip = ActionStrip.Builder()
    when {
        !allowed -> strip.addAction(button(R.string.navi_allow, on::allow))
        s.goal == null -> strip.addAction(button(R.string.navi_where, on::where))
        else -> {
            if (s.driving) strip.addAction(action(R.drawable.ic_n_overview, on::overview))
            strip.addAction(button(R.string.navi_stop, on::end))
        }
    }
    val b = NavigationTemplate.Builder().setActionStrip(strip.build())
    if (c.level >= 2) b.setMapActionStrip(
        ActionStrip.Builder().addAction(Action.PAN).addAction(action(R.drawable.ic_n_plus) { on.nearer(0.7) }).addAction(action(R.drawable.ic_n_minus) { on.nearer(-0.7) })
            .addAction(action(R.drawable.ic_n_center, on::center)).build(),
    )
    val p = s.progress; val r = s.route; val next = p?.next
    when {
        s.goal == null -> Unit
        s.arrived -> b.setNavigationInfo(MessageInfo.Builder(c.getString(R.string.navi_arrived)).setText(s.goal.name.ifEmpty { c.getString(R.string.navi_goal) }).build())
        r == null && !s.asking && s.failed -> b.setNavigationInfo(MessageInfo.Builder(c.getString(R.string.navi_failed)).build())
        r == null || p == null || next == null -> b.setNavigationInfo(RoutingInfo.Builder().setLoading(true).build())
        // Beside the road: what was ahead there is no longer true.
        s.spot?.lost == true -> b.setNavigationInfo(MessageInfo.Builder(c.getString(R.string.navi_again)).build())
        else -> {
            val info = RoutingInfo.Builder().setCurrentStep(Signs.step(c, next, r, p.goal, lanes = true), Signs.distance(p.toNext))
            p.then?.let { info.setNextStep(Signs.step(c, it, r, p.goal, lanes = false)) }
            b.setNavigationInfo(info.build())
            Signs.estimate(c, s)?.let(b::setDestinationTravelEstimate)
        }
    }
    return b.build()
}

/** Where to: the route planned on the phone with its charging stops, My places and the last destinations. */
internal class GoalsScreen(ctx: CarContext, private val auto: () -> Boolean) : Screen(ctx) {
    private class Item(val icon: Int, val name: String, val kind: String, val goal: Goal)
    private val navi = Navigator.of(ctx)
    private var items: List<Item>? = null

    init {
        lifecycleScope.launch {
            val planned = navi.planned()
            val repo = (ctx.applicationContext as PLumenApp).repository
            items = withContext(Dispatchers.IO) {
                val places = runCatching { MyPlaces.decode(repo.kv(MyPlaces.KEY)) }.getOrDefault(emptyList())
                listOfNotNull(planned?.let { Item(R.drawable.ic_n_way, it.name, ctx.getString(R.string.navi_planned), it) }) +
                    MyPlaces.sorted(places).map { p ->
                        val (pic, name) = when (p.kind) {
                            PlaceKind.HOME -> R.drawable.ic_a_home to ctx.getString(R.string.place_home)
                            PlaceKind.WORK -> R.drawable.ic_a_work to ctx.getString(R.string.place_work)
                            PlaceKind.CUSTOM -> R.drawable.ic_q_pin to p.name
                        }
                        Item(pic, name, ctx.getString(R.string.set_places), Goal(name, p.lat, p.lon))
                    } + RecentDest.shown(RecentStore(ctx).load(), places).map { Item(R.drawable.ic_a_clock, it.name, ctx.getString(R.string.recent_dest), Goal(it.name, it.lat, it.lon)) }
            }.filter { it.name.isNotBlank() }
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val c = carContext
        val b = ListTemplate.Builder().setTitle(c.getString(R.string.navi_where)).setHeaderAction(Action.BACK)
        val l = items ?: return b.setLoading(true).build()
        val list = ItemList.Builder()
        if (l.isEmpty()) list.setNoItemsMessage(c.getString(R.string.navi_none))
        val most = runCatching { c.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST) }.getOrDefault(6)
        l.take(most).forEach { i ->
            list.addItem(Row.Builder().setTitle(i.name).addText(i.kind).setImage(icon(c, i.icon)).setOnClickListener {
                val fix = navi.state.value.fix
                navi.start(i.goal, if (auto() && fix != null) fix.lat to fix.lon else null)
                screenManager.popToRoot()
            }.build())
        }
        return b.setSingleList(list.build()).build()
    }
}
