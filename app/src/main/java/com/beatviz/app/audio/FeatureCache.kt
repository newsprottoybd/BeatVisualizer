package com.beatviz.app.audio

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/** বিশ্লেষণের ফলাফল ডিস্কে জমায় — একই গান আবার বাছাই করলে সঙ্গে সঙ্গে প্রস্তুত (কোনো প্রসেসিং নেই)। */
class FeatureCache(ctx: Context) {
    private val resolver = ctx.contentResolver
    private val dir = File(ctx.cacheDir, "audio_features").apply { mkdirs() }

    private fun file(uri: Uri): File {
        val len = runCatching { resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
        val md = MessageDigest.getInstance("SHA-1").digest("$uri|$len|${AudioAnalyzer.FPS}|${AudioAnalyzer.NB}|v1".toByteArray())
        return File(dir, md.joinToString("") { "%02x".format(it) } + ".bin")
    }

    fun load(uri: Uri): AudioFeatures? = runCatching {
        val f = file(uri)
        if (!f.exists()) null
        else DataInputStream(BufferedInputStream(f.inputStream(), 1 shl 16)).use { AudioFeatures.read(it) }
    }.getOrNull()

    fun save(uri: Uri, feats: AudioFeatures) {
        runCatching {
            val f = file(uri)
            val tmp = File(dir, f.name + ".tmp")
            DataOutputStream(BufferedOutputStream(tmp.outputStream(), 1 shl 16)).use { feats.write(it) }
            tmp.renameTo(f)
            // সর্বোচ্চ ২৫টি ক্যাশ রাখি
            val all = dir.listFiles { x -> x.extension == "bin" }?.sortedBy { it.lastModified() }
            all?.dropLast(25)?.forEach { it.delete() }
        }
    }
}
