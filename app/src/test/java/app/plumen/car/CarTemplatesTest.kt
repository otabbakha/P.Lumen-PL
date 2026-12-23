package app.plumen.car

import android.app.Application
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.ItemList
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.PlaceListMapTemplate
import androidx.car.app.model.Row
import androidx.car.app.testing.TestCarContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What Android Auto refuses only shows in the car, as a crash. The library checks the same rules here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CarTemplatesTest {
    private val ctx = TestCarContext.createCarContext(RuntimeEnvironment.getApplication())

    private fun status(strip: ActionStrip) = PaneTemplate.Builder(Pane.Builder().addRow(Row.Builder().setTitle("Battery").build()).build())
        .setTitle("P.Lumen").setHeaderAction(Action.APP_ICON).setActionStrip(strip).build()

    @Test fun theStatusButtonsAreAllowed() {
        assertEquals(2, status(statusActions(ctx, {}, {})).actionStrip!!.actions.size)
        assertEquals(1, status(statusActions(ctx, null, {})).actionStrip!!.actions.size)
    }

    /** Why the remote control is a symbol there. */
    @Test fun twoButtonsWithTextAreRefused() {
        fun text(t: String) = Action.Builder().setTitle(t).setOnClickListener {}.build()
        assertThrows(IllegalArgumentException::class.java) {
            status(ActionStrip.Builder().addAction(text("Remote")).addAction(text("Chargers")).build())
        }
    }

    /** Throws a SecurityException without the permission in the manifest. */
    @Test fun theMapListIsAllowed() {
        PlaceListMapTemplate.Builder().setTitle("Chargers").setHeaderAction(Action.BACK)
            .setItemList(ItemList.Builder().setNoItemsMessage("None").build()).build()
            .checkPermissions(ctx)
    }
}
