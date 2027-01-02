package app.plumen.car

import android.app.Application
import android.graphics.Bitmap
import androidx.car.app.CarAppPermission
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.PlaceListMapTemplate
import androidx.car.app.testing.TestCarContext
import app.plumen.R
import app.plumen.domain.Stats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What Android Auto refuses only shows in the car, as a crash. The library checks the same rules here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarTemplatesTest {
    private val ctx = TestCarContext.createCarContext(RuntimeEnvironment.getApplication())
    init {
        // What the car says when it connects; the library has no public way to set it in a test.
        val info = androidx.car.app.HandshakeInfo("host", 7)
        androidx.car.app.CarContext::class.java.declaredMethods.first { it.name == "updateHandshakeInfo" }.apply { isAccessible = true }.invoke(ctx, info)
    }
    private val stops = List(7) { AutoStop("Stop $it", 1.0, 1.0 + it, 80.0 * (it + 1), 18.0, 70.0, 25) }
    private val route = AutoRoute(stops, "Destination", 1.0, 9.0, 640.0, 34.0, 0, 20.0)
    private val home = AutoHome(62.0, 210.0, 90, false, null, null, 1893492000, AutoTrip(18.4, 1.02, 14.2, false, true, Stats.VsUsual(8.0)), null)

    private fun page(d: AutoHome, picture: Bitmap?) = valuesTemplate(
        ctx, "P.Lumen · SOH 94 %", valueRows(ctx, listOf(R.string.aa_range to CarText.range(d, picture != null), R.string.aa_last_trip to CarText.trip(ctx, d.trip, true))),
        picture, "10:00", {}, {}, {},
    ) as PaneTemplate

    @Test fun theStartPageIsAllowed() {
        val t = page(home.copy(route = route), CarPicture(ctx).get(PictureOf(true, 62.0, 90, false, route)))
        assertEquals(listOf("Range", "Last trip"), t.pane.rows.map { it.title.toString() })
        assertEquals(listOf("Route planner", "Nearest chargers"), t.pane.actions.map { it.title.toString() })
        assertEquals(Action.FLAG_PRIMARY, t.pane.actions[1].flags)
        assertNotNull(t.pane.image)
        assertEquals("10:00", t.actionStrip!!.actions.single().title.toString())
        // Older cars show no picture: the battery level stands in the row instead.
        assertTrue(page(home, null).pane.rows[0].texts.joinToString().contains("62 %"))
    }

    @Test fun theChargingPageIsAllowed() {
        val rows = valueRows(ctx, listOf(R.string.state_charging to CarText.charging(ctx, home.copy(kw = 50.0, fullAt = app.plumen.domain.ChargeAt(90, 1893492000, about = false))), R.string.aa_last_trip to CarText.chargingTrip(home.trip)))
        val t = valuesTemplate(ctx, "P.Lumen", rows, null, "10:00", {}, {}, {}) as PaneTemplate
        assertTrue(t.pane.rows[0].texts[0].toString().contains("50"))
        assertTrue(t.pane.rows[0].texts[1].toString().contains("90 % at"))
        // Nothing known yet: the same rows with dashes.
        valueRows(ctx, listOf(R.string.state_charging to CarText.charging(ctx, AutoHome.EMPTY), R.string.aa_trip to CarText.trip(ctx, null, true))).forEach { assertEquals(2, it.texts.size) }
    }

    @Test fun routeAndChargersAreAllowed() {
        fun list(rows: List<androidx.car.app.model.Row>) = PlaceListMapTemplate.Builder().setTitle("T").setHeaderAction(Action.BACK)
            .setItemList(ItemList.Builder().apply { rows.forEach { addItem(it) } }.build()).build()
        val rows = routeRows(ctx, route, 6) { _, _, _ -> }
        assertEquals(6, list(rows).itemList!!.items.size)
        assertEquals("Stop 0", rows.first().title.toString())
        assertEquals("Destination", rows.last().title.toString())
        // Out of reach: no level, but why.
        assertEquals("Charging stops are missing", routeRows(ctx, route.copy(arriveSoc = null), 6) { _, _, _ -> }.last().texts[1].toString())
        // Driven past a stop without charging there: a dash, and nothing is missing.
        val past = routeRows(ctx, route.copy(arriveSoc = null, done = stops.indices.toSet(), target = stops.size, unknown = true), 6) { _, _, _ -> }.single()
        assertEquals("Destination", past.texts[1].toString()); assertEquals(true, past.texts[0].toString().endsWith("with –"))
        val ch = Charger("", 1.0, 1.0, 0.4, 2, 22.0, false, true)
        val row = list(listOf(chargerRow(ctx, 0, ch) {})).itemList!!.items.single() as androidx.car.app.model.Row
        assertEquals("2 × 22 kW · Type 2", row.texts[1].toString())
        // Fast and slow ones in one spot: the slow ones only where there is room.
        val both = chargerRow(ctx, 0, ch.copy(points = 4, maxKw = 300.0, ccs = true, slower = Slower(2, 22.0))) {}.texts[1]
        assertEquals("4 × 300 kW, 2 × 22 kW · CCS / Type 2", both.toString())
        assertEquals(listOf("4 × 300 kW · CCS / Type 2"), both.variants.map { it.toString() })
        // Nothing known about it: only the distance.
        assertEquals(1, chargerRow(ctx, 0, ch.copy(points = null, maxKw = null, type2 = false)) {}.texts.size)
    }

    @Test fun theArrivalIsLeftOutWhenTheBatteryIsBelowThePlan() {
        assertEquals(18.0, home.copy(route = route).arrival!!, 0.01)
        assertEquals(null, home.copy(level = 5.0, route = route).arrival)
        assertEquals(2, CarText.range(home.copy(route = route), true)[0].size)
        assertEquals(1, CarText.range(home.copy(level = 5.0, route = route), true)[0].size)
    }

    /** Throws a SecurityException without the permission in the manifest. */
    @Test fun theMapListIsAllowed() {
        CarAppPermission.checkHasLibraryPermission(ctx, CarAppPermission.MAP_TEMPLATES)
    }

    @Test fun theSamePictureIsNotDrawnTwice() {
        val p = CarPicture(ctx); val of = PictureOf(true, 62.0, 90, false, null)
        val first = p.get(of)
        assertSame(first, p.get(of.copy()))
        assertTrue(first !== p.get(of.copy(level = 61.0)))
        // Transparent around the capsule, and small enough to be handed over.
        assertEquals(0, first.getPixel(CarPicture.WIDTH / 2, 4) ushr 24)
        assertTrue(first.byteCount < 2_500_000)
    }

    @Test fun theSpeedStandsAboveTheBattery() {
        val p = CarPicture(ctx); val none = PictureOf(true, 62.0, 90, false, null)
        val text = CarText.speed(home.trip!!.copy(live = true, kmh = 96.4))
        assertEquals("\u00d8 \u2248 96 km/h", text)
        // Drawn again only for a new whole number.
        assertEquals(text, CarText.speed(home.trip.copy(live = true, kmh = 95.6)))
        assertEquals(null, CarText.speed(home.trip)); assertEquals(null, CarText.speed(null))
        fun Bitmap.top() = IntArray(width * 150).also { getPixels(it, 0, width, 0, 0, width, 150) }.withIndex().filter { it.value ushr 24 > 128 }.map { it.index % width }
        assertTrue(p.get(none).top().isEmpty())
        // In the middle above the large capsule, on the left above the small one, and the rest stays as it is.
        val with = p.get(none.copy(speed = text)); val x = with.top()
        assertEquals(CarPicture.WIDTH / 2f, (x.min() + x.max()) / 2f, 8f)
        assertEquals(p.get(none).getPixel(100, 300), with.getPixel(100, 300))
        assertTrue(p.get(none.copy(route = route, speed = text)).top().min() < 15)
        // The longest one fits; anything wider is left out.
        assertTrue(p.get(none.copy(speed = "\u00d8 \u2248 104 km/h")).top().isNotEmpty())
        assertTrue(p.get(none.copy(speed = "\u00d8 \u2248 " + "1".repeat(30))).top().isEmpty())
    }

    @Test fun theBarsStandBelowEachOther() {
        val was = java.util.Locale.getDefault(); val off = mutableListOf<String>()
        try {
            for (lang in listOf("en", "de", "fr", "pt")) {
                java.util.Locale.setDefault(java.util.Locale(lang))
                val c = ctx.createConfigurationContext(android.content.res.Configuration(ctx.resources.configuration).apply { setLocale(java.util.Locale(lang)) })
                for (km in listOf(0.4, 3.4, 18.4, 34.0, 218.7)) for (vs in listOf(null, 8.0, -12.0)) for (live in listOf(false, true)) {
                    val t = home.trip!!.copy(km = km, vs = vs?.let(Stats::VsUsual), live = live, about = live)
                    for (px in listOf(24f, 32f, 36f, 48f)) {
                        val lines = CarText.lines(c, listOf(CarText.range(home.copy(route = route), true), CarText.trip(c, t, true)), px).flatten().map { it.toString() }
                        // Up to the bar; the symbols in front are equally wide. Whether the car rounds every letter to whole pixels or not.
                        val at = lines.filter { "|" in it }.map { CarText.width(it.substringBefore("|"), px) }
                        assertTrue(at.size >= 2)
                        for (w in listOf(at.map { it.exact }, at.map { it.whole })) if (w.max() - w.min() > 1f) off += "$lang $km $vs $live $px: $at"
                    }
                }
            }
        } finally { java.util.Locale.setDefault(was) }
        assertEquals("${off.size} off", "", off.take(8).joinToString("\n"))
    }

    @Test fun theGapIsFilledWithTheBlanksThatFitBest() {
        fun w(exact: Float, whole: Float = exact) = CarText.Width(exact, whole)
        val blanks = listOf("a" to w(20.2f, 20f), "b" to w(8.9f, 9f), "c" to w(7.3f, 7f), "d" to w(3.7f, 4f))
        assertEquals(listOf("", "a"), CarText.fills(listOf(w(120.2f, 120f), w(100f)), blanks))
        // Too little space for any blank: all get some, and end at the same place in both ways to draw.
        val texts = listOf(w(102f), w(100f)); val f = CarText.fills(texts, blanks)
        val ends = texts.zip(f) { x, s -> s.fold(x) { sum, ch -> sum + blanks.first { it.first == "$ch" }.second } }
        assertTrue("$ends", ends[0].off(ends[1]) <= 0.5f)
        assertEquals(listOf(""), CarText.fills(listOf(w(50f)), blanks))
        assertEquals(emptyList<String>(), CarText.fills(emptyList(), blanks))
        assertEquals(listOf("", ""), CarText.fills(listOf(w(50f), w(60f)), emptyList()))
    }

    @Test fun aPartWithoutEnergyLeavesTheCostOpen() {
        val known = app.plumen.db.Trip(vehicleId = "V", startTs = 0, endTs = 600, distanceKm = 20.0, kwh = 3.0)
        val far = AutoTrip.live(listOf(known, known.copy(startTs = 1200, endTs = 1800, distanceKm = 5.5, kwh = null)), emptyList(), 0.9)
        assertEquals(25.5, far.km, 0.001); assertEquals(null, far.cost); assertEquals(null, far.use)
        // Two short ones count together.
        val short = known.copy(distanceKm = 3.0, kwh = null)
        assertEquals(null, AutoTrip.live(listOf(short, known, short), emptyList(), 0.9).cost)
        val near = AutoTrip.live(listOf(known, short), emptyList(), 0.9)
        assertEquals(0.9, near.cost!!, 0.001); assertEquals(15.0, near.use!!, 0.001)
    }

    /** Also with a part that was worked out from the battery level, like in the trip list. */
    @Test fun theDriveIsComparedLikeInTheTripList() {
        fun trip(id: Long, day: Long, km: Double, kwh: Double, about: Boolean = false) = app.plumen.db.Trip(id = id, vehicleId = "V", startTs = day * 86_400, endTs = day * 86_400 + 3600, distanceKm = km, kwh = kwh, kwhEstimated = about)
        val before = (1L..6L).map { trip(it, it, 50.0, 10.0) }
        val drive = listOf(trip(7, 20, 60.0, 10.5), trip(8, 21, 40.0, 6.0, about = true), trip(0, 22, 20.0, 3.3))
        val vs = AutoTrip.live(drive, before + drive.take(2), 5.0).vs!!
        assertEquals(-17.5, vs.pct, 0.01)
        assertEquals(app.plumen.domain.Stats.vsUsual(app.plumen.domain.TripGroup(drive), before + drive.take(2)), vs)
    }

    @Test fun theDriveUnderWayIsShownAsAbout() {
        val t = app.plumen.db.Trip(vehicleId = "V", startTs = 0, endTs = 600, distanceKm = 1.5, kwh = 0.6)
        val short = AutoTrip.live(listOf(t), emptyList(), 0.2)
        // Too short for a consumption.
        assertEquals(null, short.use)
        val text = CarText.trip(ctx, AutoTrip.live(listOf(t.copy(distanceKm = 34.2, kwh = 5.0)), emptyList(), 1.67), true).flatten().map { it.text }
        assertEquals(listOf("≈ 34 km", "≈ 1.67 €"), text.take(2))
        assertTrue(text[2].startsWith("≈ 14.6"))
        // Its start is not known: dashes, nothing of the trip before.
        assertEquals(listOf("–", "–", "–"), CarText.trip(ctx, null, true).flatten().map { it.text })
    }

    @Test fun theWayToTheNextStopStandsBesideTheRange() {
        fun next(d: AutoHome) = CarText.range(d, true)[0].getOrNull(1)
        val far = route.copy(restKm = 74.6)
        assertEquals("\u2248 75 km · 18 %", next(home.copy(route = far))!!.text)
        assertEquals(R.drawable.ic_q_bolt, next(home.copy(route = far))!!.icon)
        // Each as far as it is known.
        assertEquals("\u2248 18 %", next(home.copy(route = route))!!.text)
        assertEquals("\u2248 75 km", next(home.copy(level = 5.0, route = far))!!.text)
        assertEquals("\u2248 75 km · 34 %", next(home.copy(route = far.copy(target = stops.size)))!!.text)
        assertEquals(R.drawable.ic_a_flag, next(home.copy(route = far.copy(target = stops.size)))!!.icon)
        assertEquals(null, next(home))
    }

    @Test fun aFastChargeShowsItsCurveInsteadOfTheCapsule() {
        val p = CarPicture(ctx); val none = PictureOf(true, 54.0, 80, true, null)
        val steps = listOf(12.0 to 90.0, 22.0 to 95.0, 32.0 to 88.0, 43.0 to 74.0).map { (from, kw) -> app.plumen.domain.ChargeSections.Step(from, from + 11, kw, 0, 60) }
        val with = p.get(none.copy(curve = steps)).copy(Bitmap.Config.ARGB_8888, false); val without = p.get(none)
        fun Bitmap.filled(level: Int, y: Int) = getPixel(10 + 7 * level, y) ushr 24 > 0
        // Coloured below the line, empty above it and beyond the level.
        assertTrue(with.filled(30, 600)); assertTrue(!with.filled(5, 600)); assertTrue(!with.filled(70, 600))
        // The capsule is as wide as the picture.
        assertTrue(without.filled(70, 300)); assertTrue(!with.filled(70, 300))
        assertTrue("the limit", with.filled(80, 600))
        // Not charging any more: the capsule again.
        assertTrue(p.get(none.copy(charging = false, curve = steps)).filled(70, 300))
    }
}
