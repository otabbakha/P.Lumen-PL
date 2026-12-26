package app.plumen.sync

import android.app.Application
import android.content.Context
import androidx.room.Room
import app.plumen.api.HttpResult
import app.plumen.api.StellantisApi
import app.plumen.api.StellantisAuth
import app.plumen.core.AppJson
import app.plumen.core.AppLog
import app.plumen.data.SecureStore
import app.plumen.data.Settings
import app.plumen.db.AppDatabase
import app.plumen.remote.Command
import app.plumen.remote.CommandProblem
import app.plumen.remote.CommandReport
import app.plumen.remote.RemoteControl
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A failure that was put away stays away after a restart; its report is kept, and a new failure shows again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CommandFaultTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val db by lazy { Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build() }

    @After fun stop() = db.close()

    /** The app after a start, with what is saved. */
    private fun started(): Repository = runBlocking {
        val settings = Settings(ctx)
        val store = SecureStore(ctx.getSharedPreferences("test", Context.MODE_PRIVATE))
        AppLog.init(ctx)
        val auth = StellantisAuth(settings, store)
        val api = StellantisApi(auth) { _, _ -> HttpResult(404, "") }
        Repository(ctx, settings, store, db, auth, api, RemoteControl(auth, api, store, OkHttpClient())).also { it.load() }
    }

    private fun save(r: CommandReport) = runBlocking { started().putKv("command:fault", AppJson.encodeToString(CommandReport.serializer(), r)) }

    @Test fun putAwayStaysAway() = runBlocking {
        val first = CommandReport(Command.WAKE, 1_000L, CommandProblem.CAR, emptyList())
        save(first)
        val repo = started()
        assertEquals(first, repo.commandFault.value)
        assertNotEquals(first.atMs, repo.faultSeen.value)
        repo.seeFault(first)
        assertEquals(first.atMs, repo.faultSeen.value)

        val again = started()
        assertEquals(first, again.commandFault.value)
        assertEquals(first.atMs, again.faultSeen.value)

        save(first.copy(atMs = 2_000L))
        val later = started()
        assertNotEquals(later.commandFault.value!!.atMs, later.faultSeen.value)
    }
}
