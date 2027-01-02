package app.plumen.navi

import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import app.plumen.R
import app.plumen.ui.DarkPalette
import app.plumen.ui.LightPalette
import kotlinx.coroutines.launch

/** The navigation on the phone, to try it without a car: the planned route, really driven or only played. */
class TryActivity : AppCompatActivity() {
    private var car: CarSurface? = null
    private lateinit var map: CarMapView
    private lateinit var line: TextView
    private lateinit var buttons: LinearLayout
    private val navi by lazy { Navigator.of(this) }
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { navi.locate() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val dark = intent.getBooleanExtra("dark", resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
        val p = if (dark) DarkPalette else LightPalette
        val d = resources.displayMetrics.density
        // The way the map takes to the display of the car, here onto the phone: in landscape, with the cards of Android Auto left out.
        if (intent.getBooleanExtra("car", false)) {
            val out = CarSurface(this, dark)
            car = out
            setContentView(SurfaceView(this).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(h: SurfaceHolder) = Unit
                    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, t: Int) { out.onVisibleAreaChanged(Rect(w * 2 / 5, 0, w, t)); out.on(h.surface, w, t, resources.configuration.densityDpi) }
                    override fun surfaceDestroyed(h: SurfaceHolder) = out.destroy()
                })
            })
            lifecycleScope.launch { navi.state.collect(out::show) }
            byIntent(savedInstanceState == null)
            return
        }
        map = CarMapView(this, dark)
        line = TextView(this).apply { textSize = 18f; setTextColor(p.text.toArgb()); setBackgroundColor(p.card.toArgb()); setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt()) }
        buttons = LinearLayout(this)
        fun button(text: Int, go: () -> Unit) = buttons.addView(Button(this).apply { setText(text); setOnClickListener { go() } })
        button(R.string.navi_drive) { begin(false) }
        button(R.string.navi_play) { begin(true) }
        button(R.string.navi_stop) { navi.end(); map.center() }
        val page = FrameLayout(this)
        page.addView(map)
        page.addView(line, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        page.addView(buttons, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        setContentView(page)
        ViewCompat.setOnApplyWindowInsetsListener(page) { _, i -> i.getInsets(WindowInsetsCompat.Type.systemBars()).let { page.setPadding(it.left, it.top, it.right, it.bottom) }; i }
        map.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> map.room(Rect(0, line.height, map.width, map.height - buttons.height)) }
        line.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> map.room(Rect(0, line.height, map.width, map.height - buttons.height)) }
        var x = 0f; var y = 0f
        map.setOnTouchListener { _: View, e: MotionEvent ->
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (e.pointerCount == 1) map.push(x - e.x, y - e.y)
                MotionEvent.ACTION_UP -> if (e.eventTime - e.downTime < 200) map.center()
            }
            x = e.x; y = e.y; true
        }
        if (!PhonePosition.allowed(this)) ask.launch(PhonePosition.PERMISSIONS.toTypedArray())
        lifecycleScope.launch { navi.state.collect { s -> map.show(s); line.text = NaviText.line(this@TryActivity, s) } }
        byIntent(savedInstanceState == null)
    }

    /** For pictures and measurements without a tap: from and to, like "48.14,11.58;48.17,11.60". With "gps" the phone really has to move. */
    private fun byIntent(first: Boolean) {
        val at = intent.getStringExtra("way")?.split(";")?.map { it.split(",").mapNotNull(String::toDoubleOrNull) }?.takeIf { l -> l.size > 1 && l.all { it.size == 2 } } ?: return
        if (first) navi.start(Goal("Test", at.last()[0], at.last()[1], at.subList(1, at.lastIndex).map { NaviStop("Test", it[0], it[1], 80.0, 20) }), (at[0][0] to at[0][1]).takeIf { !intent.getBooleanExtra("gps", false) })
    }

    private fun begin(play: Boolean) {
        lifecycleScope.launch {
            val goal = navi.planned()
            if (goal == null) { line.setText(R.string.navi_none); return@launch }
            val car = (applicationContext as app.plumen.PLumenApp).repository.status.value
            val here = navi.state.value.fix?.let { it.lat to it.lon } ?: car?.latitude?.let { a -> car.longitude?.let { b -> a to b } }
            if (play && here == null) { line.setText(R.string.navi_no_gps); return@launch }
            map.center()
            navi.start(goal, here.takeIf { play })
        }
    }

    override fun onStart() { super.onStart(); navi.show(); car?.visible(true) ?: map.start() }
    override fun onStop() { super.onStop(); car?.visible(false) ?: map.stop(); navi.hide() }
    override fun onDestroy() { super.onDestroy(); car?.destroy() ?: map.destroy() }
    @Deprecated("Deprecated in Java") override fun onLowMemory() { super.onLowMemory(); if (car == null) map.lowMemory() }
}
