package app.plumen

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.plumen.data.Language
import app.plumen.quick.QuickCommand
import app.plumen.ui.AppLock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import app.plumen.ui.MainViewModel
import app.plumen.ui.PLumenRoot
import app.plumen.ui.PLumenTheme

val tmpPage by lazy { Runtime.getRuntime().exec(arrayOf("getprop", "debug.plumen.page")).inputStream.bufferedReader().readText().trim() }

class MainActivity : AppCompatActivity() {
    private val vm: MainViewModel by viewModels()
    /** Opened for something since the app was last left, see [MainViewModel.openedPlainly]. */
    private var forSomething = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (tmpPage.startsWith("flow")) vm.update { it.copy(demo = false, setupDone = true, termsAccepted = if (tmpPage == "flow0") 12 else 13, notesAsked = true) }
        if (tmpPage in listOf("flow0", "flow1")) getSharedPreferences("news", MODE_PRIVATE).edit().putInt("seen", 0).commit()
        handleRedirect(intent)
        handleQuick()
        handleShare(intent)
        // Lock requests (commands with the app lock on) show the system unlock dialog.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                AppLock.serve { r -> AppLock.prompt(this@MainActivity, getString(r.title), getString(R.string.lock_sub), r.onOk) }
            }
        }
        // Refresh once when the app is really started; switching apps does not refresh (pull down for that).
        if (savedInstanceState == null) vm.refresh(app.plumen.core.LogText.OPENED)
        setContent {
            val s by vm.settings.collectAsStateWithLifecycle()
            PLumenTheme(s.theme) { if (tmpPage in listOf("months", "cycles", "news", "news3", "day")) app.plumen.ui.screens.TmpStats(vm, tmpPage) else PLumenRoot(vm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleRedirect(intent)
        handleQuick()
        handleShare(intent)
    }

    override fun onStart() {
        super.onStart()
        val s = vm.settings.value
        if (s.lockMode.onOpen && !AppLock.valid(s.lockGraceMin)) {
            AppLock.lockApp()
            AppLock.prompt(this, getString(R.string.lock_open_title), getString(R.string.lock_sub)) { }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.openedPlainly.value = !forSomething
    }

    override fun onStop() {
        super.onStop()
        forSomething = false
    }

    /** Shortcuts, widgets, tiles and notification buttons open the app with a command or a place to show. */
    private fun handleQuick() {
        val r = QuickCommand.take() ?: return
        forSomething = true
        r.command?.let { vm.send(it) }
        r.tab?.let { vm.requestOpen(it) }
    }


    /** A place shared from another app (text with a map link) or opened as geo: address: show it on the map. */
    private fun handleShare(intent: Intent?) {
        val i = intent ?: return
        val text = when {
            i.action == Intent.ACTION_SEND && i.type?.startsWith("text/") == true ->
                listOfNotNull(i.getStringExtra(Intent.EXTRA_SUBJECT), i.getStringExtra(Intent.EXTRA_TEXT)).joinToString("\n")
            i.action == Intent.ACTION_VIEW && i.data?.scheme.equals("geo", ignoreCase = true) -> i.data.toString()
            else -> return
        }
        forSomething = true
        vm.openShared(text)
        setIntent(Intent(this, MainActivity::class.java))
    }

    /** The Stellantis login redirects to <brand scheme>://oauth2redirect/…?code=… (mymap, mymacsdk, mymdssdk, mymopsdk, mymvxsdk), which lands here. */
    private fun handleRedirect(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.host == "oauth2redirect" && data.getQueryParameter("code") != null) {
            forSomething = true
            vm.signInCame(data.toString())
            setIntent(Intent(this, MainActivity::class.java))
        }
    }

    companion object {
        /** The language chosen for the app, here or in Android's own settings (Android 13 and newer). */
        fun language(): Language = Language.chosen(AppCompatDelegate.getApplicationLocales().let { l -> (0 until l.size()).mapNotNull { l[it]?.toLanguageTag() } })

        /** The language the app has when it follows the phone. Not from the resources: from Android 13 on they name the language chosen for the app. */
        fun phoneLanguage(context: android.content.Context): Language =
            androidx.core.app.LocaleManagerCompat.getSystemLocales(context).let { l -> Language.of((0 until l.size()).mapNotNull { l[it]?.toLanguageTag() }) }

        fun applyLanguage(lang: Language) {
            AppCompatDelegate.setApplicationLocales(
                if (lang == Language.SYSTEM) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(lang.tag),
            )
        }
    }
}
