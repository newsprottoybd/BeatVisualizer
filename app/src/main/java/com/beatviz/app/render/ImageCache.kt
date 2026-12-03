package com.beatviz.app.render

import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** ডিস্ক থেকে ছবি লোড করে মেমরিতে রাখে। লোড শেষে `version` বাড়ে → ক্যানভাস আবার আঁকে। */
class ImageCache(private val scope: CoroutineScope, private val maxSide: Int = 1600) {
    private val map = ConcurrentHashMap<String, ImageBitmap>()
    private val requested = ConcurrentHashMap.newKeySet<String>()
    private val inflight = AtomicInteger(0)
    var version by mutableIntStateOf(0)
        private set

    /** কোনো ছবি লোড চলছে না (ভিডিও এক্সপোর্ট শুরুর আগে সব ছবি তৈরি আছে কি না জানতে)। */
    fun idle(): Boolean = inflight.get() == 0

    fun get(path: String): ImageBitmap? {
        @Suppress("UNUSED_VARIABLE") val subscribe = version // draw-এ পড়লে redraw সাবস্ক্রাইব হয়
        map[path]?.let { return it }
        if (requested.add(path)) {
            inflight.incrementAndGet()
            scope.launch(Dispatchers.IO) {
                try { runCatching {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(path, o)
                    var sample = 1
                    while (maxOf(o.outWidth, o.outHeight) / sample > maxSide) sample *= 2
                    val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
                    if (bmp != null) {
                        map[path] = bmp.asImageBitmap()
                        version++
                    }
                } } finally { inflight.decrementAndGet() }
            }
        }
        return null
    }

    /**
     * কালার-কি: [keyColor]-এর কাছাকাছি (প্রতি চ্যানেলে ±[tol]×২৫৫) পিক্সেল স্বচ্ছ করে দেওয়া ছবি।
     * ফলাফল আলাদা কী-তে ক্যাশ হয়; মূল ফাইল অক্ষত থাকে।
     */
    fun getKeyed(path: String, keyColor: Int, tol: Float): ImageBitmap? {
        @Suppress("UNUSED_VARIABLE") val subscribe = version
        val id = "$path|key|$keyColor|$tol"
        map[id]?.let { return it }
        if (requested.add(id)) {
            inflight.incrementAndGet()
            scope.launch(Dispatchers.IO) {
                try { runCatching {
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(path, o)
                    var sample = 1
                    while (maxOf(o.outWidth, o.outHeight) / sample > maxSide) sample *= 2
                    val raw = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
                    if (raw != null) {
                        val bmp = raw.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
                        bmp.setHasAlpha(true)
                        val w = bmp.width
                        val h = bmp.height
                        val px = IntArray(w * h)
                        bmp.getPixels(px, 0, w, 0, 0, w, h)
                        val t = (tol * 255f).toInt().coerceIn(0, 255)
                        val kr = (keyColor shr 16) and 0xFF
                        val kg = (keyColor shr 8) and 0xFF
                        val kb = keyColor and 0xFF
                        for (i in px.indices) {
                            val c = px[i]
                            if (kotlin.math.abs(((c shr 16) and 0xFF) - kr) <= t &&
                                kotlin.math.abs(((c shr 8) and 0xFF) - kg) <= t &&
                                kotlin.math.abs((c and 0xFF) - kb) <= t
                            ) px[i] = 0
                        }
                        bmp.setPixels(px, 0, w, 0, 0, w, h)
                        map[id] = bmp.asImageBitmap()
                        version++
                    }
                } } finally { inflight.decrementAndGet() }
            }
        }
        return null
    }
}
