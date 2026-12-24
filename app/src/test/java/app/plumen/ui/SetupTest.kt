package app.plumen.ui

import app.plumen.api.ApiException
import app.plumen.api.WrongBrandException
import app.plumen.data.AppSettings
import app.plumen.ui.screens.Remote
import app.plumen.ui.screens.SetupStep
import app.plumen.ui.screens.maySend
import app.plumen.ui.screens.remoteStart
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

    @Test fun aRefusedSmsSaysWhichRequestFailed() {
        val e = ApiException("sms 403", 403, "40300")
        assertEquals("HTTP 403 · 40300 · SMS", e.short + smsStep(e))
        assertEquals(" · customer number", smsStep(ApiException("customer 404", 404))); assertEquals("", smsStep(java.io.IOException("sms x")))
    }

    @Test fun priceGoesUpAndDownByACent() {
        assertEquals(0.31, stepped(0.30, 1), 0.0); assertEquals(0.29, stepped(0.30, -1), 0.0)
        assertEquals(0.0, stepped(0.0, -1), 0.0); assertEquals(0.33, stepped(0.3249, 1), 0.0)
    }

    /** Turning the phone while the SMS is on its way must not lead to a second one. */
    @Test fun oneSmsAtATime() {
        assertEquals(Remote.START, remoteStart(SmsUi()))
        assertEquals(Remote.START, remoteStart(SmsUi(error = 1)))
        assertEquals(Remote.CODE, remoteStart(SmsUi(busy = true)))
        assertEquals(Remote.CODE, remoteStart(SmsUi(okAt = 1)))
        assertTrue(maySend(SmsUi(), 0) && maySend(SmsUi(error = 1), 0) && maySend(SmsUi(okAt = 1), 0))
        assertFalse(maySend(SmsUi(busy = true), 0) || maySend(SmsUi(okAt = 1), 30))
    }

    @Test fun setupComesAfterTheDemo() {
        val ticked = AppSettings(termsAccepted = 10).demoFromStart()
        assertTrue(ticked.setupDone)
        assertFalse(ticked.afterDemo().setupDone)
        // Someone who uses the app already and only had a look at the demo.
        assertTrue(AppSettings(termsAccepted = 10, setupDone = true).afterDemo().setupDone)
    }

    @Test fun textsWithPlaces() {
        assertEquals("I agree to the terms and the privacy policy.", agreement("I agree to the %1\$s and the %2\$s.", "terms" to {}, "privacy policy" to {}).text)
        val b = boldIn("It costs %1\$s now", "12.00 €")
        assertEquals("It costs 12.00 € now", b.text); assertEquals(9, b.spanStyles.single().start)
    }
}
