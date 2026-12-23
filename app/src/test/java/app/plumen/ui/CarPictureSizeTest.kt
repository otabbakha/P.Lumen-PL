package app.plumen.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CarPictureSizeTest {
    private val base = "https://pictures.test/V3DImage.ashx?client=app&view=001"

    @Test fun asksForALargePictureAndFallsBackToTheOldAddress() {
        val url = carPictureUrl("$base&format=jpg")
        assertEquals("$base&format=png&width=1920&ratio=1", url)
        assertEquals(listOf(url, "$base&format=png&width=1280&ratio=1", "$base&format=png"), CarPictureSize.tries(url))
    }

    @Test fun aSizeInTheAddressStays() {
        val url = carPictureUrl("$base&Width=800")
        assertEquals("$base&Width=800&format=png", url)
        assertEquals(listOf(url), CarPictureSize.tries(url))
    }
}
