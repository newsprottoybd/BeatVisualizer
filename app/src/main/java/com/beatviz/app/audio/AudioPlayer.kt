package com.beatviz.app.audio

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** MediaPlayer-এর ওপর ছোট র‍্যাপার; অবস্থান Compose state হিসেবে প্রকাশ করে। */
class AudioPlayer(private val ctx: Context) {
    private var mp: MediaPlayer? = null
    var playing by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set

    fun load(uri: Uri) {
        release()
        val p = MediaPlayer()
        p.setDataSource(ctx, uri)
        p.prepare()
        p.setOnCompletionListener {
            playing = false
            positionMs = 0
            it.seekTo(0)
        }
        mp = p
        durationMs = p.duration.toLong()
        positionMs = 0
    }

    fun toggle() { if (playing) pause() else play() }

    fun play() { mp?.let { it.start(); playing = true } }

    fun pause() { mp?.let { if (it.isPlaying) it.pause() }; playing = false }

    fun seekTo(ms: Long) {
        mp?.seekTo(ms.toInt())
        positionMs = ms
    }

    /** প্রতি ফ্রেমে UI থেকে ডাকা হয়। */
    fun tick() {
        val p = mp ?: return
        if (playing) positionMs = p.currentPosition.toLong()
    }

    fun release() {
        mp?.release()
        mp = null
        playing = false
    }
}
