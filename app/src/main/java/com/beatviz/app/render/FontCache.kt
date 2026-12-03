package com.beatviz.app.render

import android.graphics.Typeface
import java.util.concurrent.ConcurrentHashMap

/** ইম্পোর্ট/আপলোড করা ফন্ট ফাইল (TTF/OTF/TTC) থেকে Typeface; ফাইল নষ্ট হলে ডিফল্ট ফন্ট। */
object FontCache {
    private val map = ConcurrentHashMap<String, Typeface>()

    fun get(path: String): Typeface =
        map.getOrPut(path) { runCatching { Typeface.createFromFile(path) }.getOrNull() ?: Typeface.DEFAULT }
}
