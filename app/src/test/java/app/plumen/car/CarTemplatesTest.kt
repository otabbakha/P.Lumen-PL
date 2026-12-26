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
    private val home = AutoHome(62.0, 210.0, 90, false, false, null, null, 1893492000, AutoTrip(18.4, 1.02, 14.2, false, true, Stats.VsUsual(8.0)), null)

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
        val rows = valueRows(ctx, listOf(R.string.state_charging to CarText.charging(ctx, home.copy(kw = 50.0, fullAt = 1893492000)), R.string.aa_last_trip to CarText.chargingTrip(home.trip)))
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
        val ch = Charger("", 1.0, 1.0, 0.4, 2, 22.0, false, true)
        val row = list(listOf(chargerRow(ctx, 0, ch) {})).itemList!!.items.single() as androidx.car.app.model.Row
        assertEquals("2 × 22 kW · Type 2", row.texts[1].toString())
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

    @Test fun theBarsStandBelowEachOther() {
        val was = java.util.Locale.getDefault()
        try {
            for (lang in listOf("en", "de", "fr", "pt")) {
                java.util.Locale.setDefault(java.util.Locale(lang))
                val c = ctx.createConfigurationContext(android.content.res.Configuration(ctx.resources.configuration).apply { setLocale(java.util.Locale(lang)) })
                for (km in listOf(0.4, 3.4, 18.4, 34.0, 218.7)) for (vs in listOf(null, 8.0, -12.0)) for (live in listOf(false, true)) {
                    val t = home.trip!!.copy(km = km, vs = vs?.let(Stats::VsUsual), live = live, about = live)
                    val lines = CarText.lines(c, listOf(CarText.range(home.copy(route = route), true), CarText.trip(c, t, true))).flatten().map { it.toString() }
                    // Up to the bar; the picture symbols in front are equally wide.
                    val at = lines.filter { "|" in it }.map { CarText.PAINT.measureText(it.substringBefore("|")) }
                    assertTrue("$lang $km $vs: $at", at.size >= 2 && at.max() - at.min() < CarText.PAINT.textSize / 100)
                }
            }
        } finally { java.util.Locale.setDefault(was) }
    }

    @Test fun theGapIsFilledWithTheBlanksThatFitBest() {
        val blanks = listOf("a" to 56f, "b" to 25f, "c" to 20f, "d" to 10f)
        assertEquals(listOf("", "a"), CarText.fills(listOf(156f, 100f), blanks, 100f))
        // Too little space for any blank: both get one, and end at the same place.
        val w = listOf(105f, 100f); val f = CarText.fills(w, blanks, 100f)
        val ends = w.zip(f) { x, s -> x + s.sumOf { ch -> blanks.first { it.first == "$ch" }.second.toDouble() } }
        assertEquals(ends[0], ends[1], 1.0)
        assertEquals(listOf(""), CarText.fills(listOf(50f), blanks, 100f))
        assertEquals(emptyList<String>(), CarText.fills(emptyList(), blanks, 100f))
        assertEquals(listOf("", ""), CarText.fills(listOf(50f, 60f), emptyList(), 100f))
    }

    @Test fun theDriveUnderWayIsShownAsAbout() {
        val t = app.plumen.db.Trip(vehicleId = "V", startTs = 0, endTs = 600, distanceKm = 1.5, kwh = 0.6)
        val short = AutoTrip.live(t, emptyList(), 0.2)
        // Too short for a consumption.
        assertEquals(null, short.use)
        val text = CarText.trip(ctx, AutoTrip.live(t.copy(distanceKm = 34.2, kwh = 5.0), emptyList(), 1.67), true).flatten().map { it.text }
        assertEquals(listOf("≈ 34 km", "≈ 1.67 €"), text.take(2))
        assertTrue(text[2].startsWith("≈ 14.6"))
        // Its start is not known: dashes, nothing of the trip before.
        assertEquals(listOf("–", "–", "–"), CarText.trip(ctx, null, true).flatten().map { it.text })
    }
}
