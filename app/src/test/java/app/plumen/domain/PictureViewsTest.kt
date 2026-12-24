package app.plumen.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PictureViewsTest {
    private val w = 120
    private val h = 60
    private fun argb(a: Int, v: Int) = (a shl 24) or (v shl 16) or (v shl 8) or v

    /** A drawn car: a body at [from], tyres on the lower edge, nothing around it. */
    private fun car(from: Int, shade: Int = 30, noise: Int = 0) = PictureLook.of(IntArray(w * h) { i ->
        val x = i % w; val y = i / w
        val body = y in 15..44 && x in from..from + 60
        val tyre = y >= 40 && (x in from + 5..from + 15 || x in from + 45..from + 55)
        if (body || tyre) argb(255, shade + if (i % 7 == 0) noise else 0) else argb(if (y > 50) 60 else 0, 0)
    }, w, h)

    /** From inside: a see-through window, the rest filled down to the lower edge. */
    private fun inside(window: Int) = PictureLook.of(IntArray(w * h) { i -> if (i / w in 5..20 && i % w in window..window + 30) 0 else argb(255, 40) }, w, h)

    private fun solid(v: Int) = PictureLook.of(IntArray(w * h) { argb(255, v) }, w, h)

    @Test fun equalViewsAreShownOnceAndTheInsideApart() {
        val v = PictureViews.of(listOf(car(0), car(30), car(55), car(55, noise = 4), car(55), inside(10), inside(70)))
        assertEquals(PictureViews(listOf(0, 1, 2), listOf(5, 6), 2), v)
    }

    @Test fun theChosenOneOfEqualViewsStays() {
        val looks = listOf(car(0), car(55), car(55), car(55))
        assertEquals(listOf(0, 1), PictureViews.of(looks).exterior)
        assertEquals(PictureViews(listOf(0, 3), emptyList(), 2), PictureViews.of(looks, 3))
    }

    @Test fun aPictureThatIsNotLoadedStaysInItsPlace() {
        assertEquals(PictureViews(listOf(0, 1, 2), listOf(3), 0), PictureViews.of(listOf(car(0), null, null, inside(10))))
        assertEquals(PictureViews(listOf(0, 1), emptyList(), 0), PictureViews.of(listOf(null, null)))
    }

    @Test fun picturesWithABackgroundAreAllToChooseFrom() {
        // None is cut out, so a full lower edge says nothing.
        assertEquals(PictureViews(listOf(0, 1), emptyList(), 0), PictureViews.of(listOf(solid(40), solid(200))))
    }

    @Test fun anotherColourIsAnotherView() {
        assertEquals(0, PictureViews.of(listOf(car(20, shade = 30), car(20, shade = 220))).hidden)
    }

    @Test fun choosesAViewFromTheSide() {
        fun look(ratio: Float, frontLeft: Boolean? = null) = PictureLook(IntArray(3), ratio, 0.1f, frontLeft)
        val looks = listOf(look(1.4f), look(2.3f, false), look(2.5f, false), look(2.4f, true), null)
        assertEquals(2, PictureViews.side(looks, looks.indices.toList()))
        assertEquals(3, PictureViews.side(looks, looks.indices.toList(), frontLeft = true))
        // No such side, none from the side at all, none loaded.
        assertEquals(2, PictureViews.side(looks, listOf(0, 1, 2), frontLeft = true))
        assertEquals(0, PictureViews.side(looks, listOf(0, 4), frontLeft = true))
        assertEquals(null, PictureViews.side(looks, listOf(4)))
    }
}
