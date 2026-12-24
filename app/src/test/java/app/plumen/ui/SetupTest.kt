package app.plumen.ui

import app.plumen.api.ApiException
import app.plumen.api.WrongBrandException
import app.plumen.ui.screens.SetupStep
import app.plumen.ui.screens.agreement
import app.plumen.ui.screens.boldIn
import app.plumen.ui.screens.setupSteps
import app.plumen.ui.screens.stepped
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupTest {
    @Test fun onlyPagesThatFitTheCar() {
        assertEquals(SetupStep.entries, setupSteps(cable = true, combustion = false, pictures = true))
        val fuel = setupSteps(cable = false, combustion = true, pictures = true)
        assertTrue(SetupStep.WHEELS in fuel)
        assertFalse(SetupStep.CABLE in fuel || SetupStep.PRICE in fuel || SetupStep.REMOTE in fuel)
        val plain = setupSteps(cable = true, combustion = false, pictures = false)
        assertFalse(SetupStep.CABLE in plain || SetupStep.WHEELS in plain)
        assertTrue(SetupStep.PICTURE in plain && SetupStep.PRICE in plain)
    }

    @Test fun eachSignInErrorHasItsOwnWords() {
        assertEquals(SignInError.OFFLINE, signInError(java.net.UnknownHostException()).error)
        assertEquals(SignInError.OFFLINE, signInError(java.net.SocketTimeoutException()).error)
        assertEquals(SignInError.EXPIRED, signInError(ApiException("login", 400)).error)
        assertEquals(SignInError.ADDRESS, signInError(ApiException("code")).error)
        assertEquals(SignInUi(error = SignInError.BRAND, brand = "MyDS"), signInError(WrongBrandException("MyDS")))
    }

    @Test fun priceGoesUpAndDownByACent() {
        assertEquals(0.31, stepped(0.30, 1), 0.0); assertEquals(0.29, stepped(0.30, -1), 0.0)
        assertEquals(0.0, stepped(0.0, -1), 0.0); assertEquals(0.33, stepped(0.3249, 1), 0.0)
    }

    @Test fun textsWithPlaces() {
        assertEquals("I agree to the terms and the privacy policy.", agreement("I agree to the %1\$s and the %2\$s.", "terms" to {}, "privacy policy" to {}).text)
        val b = boldIn("It costs %1\$s now", "12.00 €")
        assertEquals("It costs 12.00 € now", b.text); assertEquals(9, b.spanStyles.single().start)
    }
}
