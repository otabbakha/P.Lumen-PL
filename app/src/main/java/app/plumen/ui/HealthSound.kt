package app.plumen.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import app.plumen.R

/** The short sound of the battery health popup. It uses the volume for touch sounds and is not played on silent or vibrate. */
class HealthSound(private val context: Context) {
    private var player: MediaPlayer? = null

    fun play() {
        val audio = context.getSystemService(AudioManager::class.java) ?: return
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        stop()
        val how = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        // Music that is playing goes on: no audio focus is asked for. Without a player there is just no sound.
        player = runCatching { MediaPlayer.create(context, R.raw.battery_health, how, audio.generateAudioSessionId()) }.getOrNull()?.also { p ->
            p.setOnCompletionListener { stop() }
            runCatching { p.start() }
        }
    }

    fun stop() {
        player?.let { runCatching { it.release() } }
        player = null
    }
}
