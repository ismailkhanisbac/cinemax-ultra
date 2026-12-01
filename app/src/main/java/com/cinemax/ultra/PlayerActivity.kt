package com.cinemax.ultra

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private var id = ""
    private var retries = 0
    private var multi = false
    private fun key(i: Int) = if (multi) "$id#$i" else id
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { save(); h.postDelayed(this, 5000) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(applicationContext)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        id = intent.getStringExtra("id").orEmpty()
        val url = intent.getStringExtra("url")
        if (url == null) { finish(); return }
        val view = PlayerView(this).apply { setShowSubtitleButton(true); keepScreenOn = true }
        setContentView(view)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, view).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        Mem.get(id)?.let { Store.addHistory(it) }
        val p = ExoPlayer.Builder(this).build()
        val urls = intent.getStringArrayExtra("urls") ?: arrayOf(url)
        val names = intent.getStringArrayExtra("names")
        val start = intent.getIntExtra("start", 0).coerceIn(0, urls.size - 1)
        multi = urls.size > 1
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setPreferredAudioLanguage("hi").build()
        p.setMediaItems(urls.mapIndexed { i, u ->
            MediaItem.Builder().setUri(u).setMediaMetadata(MediaMetadata.Builder()
                .setTitle(names?.getOrNull(i) ?: intent.getStringExtra("title")).build()).build() },
            start, Store.pos(key(start)))
        p.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                val langs = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                    .flatMap { g -> (0 until g.length).map { g.getTrackFormat(it).language ?: "und" } }.distinct()
                if (langs.isNotEmpty()) {
                    if (id.isNotEmpty()) Store.setAudio(id, langs.joinToString(","))
                    val hi = if (langs.any { it.startsWith("hi") }) "  (Hindi audio available)" else ""
                    Toast.makeText(this@PlayerActivity, "Audio tracks: " + langs.joinToString(", ") + hi, Toast.LENGTH_LONG).show()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                if (retries++ < 3) player?.prepare()
                else Toast.makeText(this@PlayerActivity, "Playback failed: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
            }
        })
        p.prepare(); p.playWhenReady = true
        view.player = p; player = p
        addOnPictureInPictureModeChangedListener { view.useController = !it.isInPictureInPictureMode }
    }

    private fun save() {
        val p = player ?: return
        if (id.isEmpty() || p.currentPosition <= 0) return
        Store.setPos(key(p.currentMediaItemIndex), if (p.duration > 0 && p.currentPosition > p.duration - 30_000) 0 else p.currentPosition)
    }

    override fun onStart() { super.onStart(); h.postDelayed(tick, 5000) }
    override fun onStop() {
        super.onStop(); h.removeCallbacks(tick); save()
        if (!isInPictureInPictureMode) player?.pause()
    }
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (player?.isPlaying == true) enterPictureInPictureMode(PictureInPictureParams.Builder().build())
    }
    override fun onDestroy() { player?.release(); player = null; super.onDestroy() }
}
