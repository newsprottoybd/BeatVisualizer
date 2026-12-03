package com.beatviz.app.export

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.beatviz.app.audio.AudioFeatures
import com.beatviz.app.model.Template
import com.beatviz.app.render.ImageCache
import com.beatviz.app.render.drawTemplate
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.nio.ByteBuffer

/**
 * টেমপ্লেট + গান → MP4 (H.264 ভিডিও + AAC অডিও), সরাসরি ফোনের গ্যালারিতে (Movies/BeatVisualizer)।
 *
 * ধাপ (প্রতিটি অফলাইনে, রিয়েলটাইম নয়):
 *  ১. প্রতিটি ফ্রেম [drawTemplate] দিয়ে বিটম্যাপে এঁকে YUV420-এ রূপান্তর করে এনকোডারে দেওয়া → ভিডিও-অনলি ফাইল
 *  ২. গানের অডিও: AAC হলে সরাসরি কপি; নইলে ডিকোড করে AAC-তে এনকোড
 *  ৩. ভিডিও + অডিও এক MP4-তে মিশিয়ে গ্যালারিতে (MediaStore) সেভ
 *
 * ভিজ্যুয়ালের ডেটা (বার/বিট) প্লেয়ারের মতো একই [AudioFeatures] থেকে আসে, তাই ভিডিও প্রিভিউয়ের মতোই দেখায়।
 * সব কাজ ব্যাকগ্রাউন্ড থ্রেডে করতে হবে (suspend; কোরুটিন বাতিল করলে মাঝপথে থামে ও অস্থায়ী ফাইল মোছে)।
 */
object VideoExporter {
    private const val FPS = 30
    private const val MAX_SIDE = 1280
    private const val TIMEOUT_US = 10_000L

    class Result(val uri: Uri, val name: String)

    /** [onProgress]: ০..১ (ভিডিও ৮০%, অডিও ১০%, মিশ্রণ+সেভ ১০%)। */
    suspend fun export(
        ctx: Context,
        template: Template,
        features: AudioFeatures,
        audioUri: Uri,
        images: ImageCache,
        onProgress: (Float) -> Unit,
    ): Result {
        val work = File(ctx.cacheDir, "export").apply { deleteRecursively(); mkdirs() }
        val videoFile = File(work, "video.mp4")
        val audioFile = File(work, "audio.m4a")
        val finalFile = File(work, "final.mp4")
        try {
            encodeVideo(template, features, images, videoFile) { onProgress(it * 0.8f) }
            val audioSrc: Pair<Uri?, File?> = prepareAudio(ctx, audioUri, audioFile) { onProgress(0.8f + it * 0.1f) }
            onProgress(0.9f)
            mux(ctx, videoFile, audioSrc, finalFile)
            onProgress(0.95f)
            val name = safeName(template.name) + "_" + System.currentTimeMillis() / 1000 + ".mp4"
            val uri = saveToGallery(ctx, finalFile, name)
            onProgress(1f)
            return Result(uri, name)
        } finally {
            work.deleteRecursively()
        }
    }

    private fun safeName(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_').ifEmpty { "video" }

    // ------------------------------------------------------------------ ১. ভিডিও
    private fun evenSize(t: Template): Pair<Int, Int> {
        var w = t.width.toFloat()
        var h = t.height.toFloat()
        val k = minOf(1f, MAX_SIDE / maxOf(w, h))
        w *= k; h *= k
        return (w.toInt() / 2 * 2).coerceAtLeast(16) to (h.toInt() / 2 * 2).coerceAtLeast(16)
    }

    private suspend fun encodeVideo(
        t: Template, feats: AudioFeatures, images: ImageCache, out: File, onProgress: (Float) -> Unit,
    ) {
        val (w, h) = evenSize(t)
        val frames = ((feats.durationMs * FPS) / 1000L).toInt().coerceAtLeast(1)
        val bmp = ImageBitmap(w, h)
        val canvas = Canvas(bmp)
        val scope = CanvasDrawScope()
        val px = IntArray(w * h)

        fun render(i: Int) {
            val f = feats.frameAt(i * 1000L / FPS)
            scope.draw(Density(1f), LayoutDirection.Ltr, canvas, Size(w.toFloat(), h.toFloat())) {
                drawRect(Color.Black)
                drawTemplate(t, f, images)
            }
        }

        // ছবিগুলো ব্যাকগ্রাউন্ডে লোড হয় — সব লোড না হওয়া পর্যন্ত প্রথম ফ্রেম এঁকে অপেক্ষা
        var tries = 0
        while (tries++ < 120) {
            render(0)
            if (images.idle()) break
            delay(50)
        }
        render(0)

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, (w * h * FPS * 0.12f).toInt().coerceIn(2_000_000, 10_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxStarted = false
        val info = MediaCodec.BufferInfo()
        var sent = 0
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                // ইনপুট
                if (!inputDone) {
                    val ii = enc.dequeueInputBuffer(TIMEOUT_US)
                    if (ii >= 0) {
                        if (sent >= frames) {
                            enc.queueInputBuffer(ii, 0, 0, sent * 1_000_000L / FPS, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            if (sent > 0) render(sent)
                            bmp.asAndroidBitmap().getPixels(px, 0, w, 0, 0, w, h)
                            val image = enc.getInputImage(ii)!!
                            fillYuv(image, px, w, h)
                            enc.queueInputBuffer(ii, 0, w * h * 3 / 2, sent * 1_000_000L / FPS, 0)
                            sent++
                            if (sent % 15 == 0) onProgress(sent / frames.toFloat())
                        }
                    }
                }
                // আউটপুট
                var drained = false
                while (!drained) {
                    val oi = enc.dequeueOutputBuffer(info, if (inputDone) TIMEOUT_US else 0)
                    when {
                        oi == MediaCodec.INFO_TRY_AGAIN_LATER -> drained = true
                        oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            track = muxer.addTrack(enc.outputFormat)
                            muxer.start(); muxStarted = true
                        }
                        oi >= 0 -> {
                            val buf = enc.getOutputBuffer(oi)!!
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0 && muxStarted) {
                                buf.position(info.offset); buf.limit(info.offset + info.size)
                                muxer.writeSampleData(track, buf, info)
                            }
                            enc.releaseOutputBuffer(oi, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { outputDone = true; drained = true }
                        }
                    }
                }
            }
        } finally {
            runCatching { enc.stop() }; runCatching { enc.release() }
            runCatching { if (muxStarted) muxer.stop() }; runCatching { muxer.release() }
        }
        onProgress(1f)
    }

    /** ARGB পিক্সেল → এনকোডারের YUV420 Image (BT.601, লিমিটেড রেঞ্জ); পিচ/স্ট্রাইড অনুযায়ী লেখে। */
    private fun fillYuv(image: android.media.Image, px: IntArray, w: Int, h: Int) {
        val yP = image.planes[0]
        val uP = image.planes[1]
        val vP = image.planes[2]
        val yB = yP.buffer; val uB = uP.buffer; val vB = vP.buffer
        val yRow = yP.rowStride; val yPix = yP.pixelStride
        val uRow = uP.rowStride; val uPix = uP.pixelStride
        val vRow = vP.rowStride; val vPix = vP.pixelStride
        for (y in 0 until h) {
            val base = y * w
            for (x in 0 until w) {
                val c = px[base + x]
                val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                val yy = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yB.put(y * yRow + x * yPix, yy.coerceIn(0, 255).toByte())
                if ((y and 1) == 0 && (x and 1) == 0) {
                    // ২×২ ব্লকের গড়
                    var rs = 0; var gs = 0; var bs = 0
                    for (dy in 0..1) for (dx in 0..1) {
                        val cc = px[(y + dy) * w + (x + dx)]
                        rs += (cc shr 16) and 0xFF; gs += (cc shr 8) and 0xFF; bs += cc and 0xFF
                    }
                    rs = rs shr 2; gs = gs shr 2; bs = bs shr 2
                    val u = ((-38 * rs - 74 * gs + 112 * bs + 128) shr 8) + 128
                    val v = ((112 * rs - 94 * gs - 18 * bs + 128) shr 8) + 128
                    val cx = x / 2; val cy = y / 2
                    uB.put(cy * uRow + cx * uPix, u.coerceIn(0, 255).toByte())
                    vB.put(cy * vRow + cx * vPix, v.coerceIn(0, 255).toByte())
                }
            }
        }
    }

    // ------------------------------------------------------------------ ২. অডিও
    /** AAC হলে মূল গান সরাসরি (uri), নইলে AAC-তে রূপান্তরিত ফাইল। */
    private suspend fun prepareAudio(ctx: Context, uri: Uri, tmp: File, onProgress: (Float) -> Unit): Pair<Uri?, File?> {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            for (i in 0 until ex.trackCount) {
                val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime == MediaFormat.MIMETYPE_AUDIO_AAC) return uri to null
            }
        } finally { ex.release() }
        transcodeToAac(ctx, uri, tmp, onProgress)
        return null to tmp
    }

    private suspend fun transcodeToAac(ctx: Context, uri: Uri, out: File, onProgress: (Float) -> Unit) {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        var track = -1
        for (i in 0 until ex.trackCount) {
            if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; break }
        }
        require(track >= 0) { "গানে অডিও ট্র্যাক নেই" }
        ex.selectTrack(track)
        val inFmt = ex.getTrackFormat(track)
        val totalUs = if (inFmt.containsKey(MediaFormat.KEY_DURATION)) inFmt.getLong(MediaFormat.KEY_DURATION) else 0L
        val dec = MediaCodec.createDecoderByType(inFmt.getString(MediaFormat.KEY_MIME)!!)
        dec.configure(inFmt, null, null, 0)
        dec.start()
        var enc: MediaCodec? = null
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var mTrack = -1
        var muxStarted = false
        var sampleRate = 44100
        var channels = 2
        var pcmBytes = 0L
        val dInfo = MediaCodec.BufferInfo()
        val eInfo = MediaCodec.BufferInfo()
        var decInDone = false
        var decOutDone = false
        var encEosSent = false
        var encDone = false

        fun drainEnc(wait: Long) {
            val e = enc ?: return
            while (true) {
                val oi = e.dequeueOutputBuffer(eInfo, wait)
                when {
                    oi == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { mTrack = muxer.addTrack(e.outputFormat); muxer.start(); muxStarted = true }
                    oi >= 0 -> {
                        val buf = e.getOutputBuffer(oi)!!
                        if (eInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) eInfo.size = 0
                        if (eInfo.size > 0 && muxStarted) {
                            buf.position(eInfo.offset); buf.limit(eInfo.offset + eInfo.size)
                            muxer.writeSampleData(mTrack, buf, eInfo)
                        }
                        e.releaseOutputBuffer(oi, false)
                        if (eInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { encDone = true; return }
                    }
                }
            }
        }

        try {
            while (!encDone) {
                currentCoroutineContext().ensureActive()
                if (!decInDone) {
                    val ii = dec.dequeueInputBuffer(0)
                    if (ii >= 0) {
                        val n = ex.readSampleData(dec.getInputBuffer(ii)!!, 0)
                        if (n < 0) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); decInDone = true }
                        else {
                            dec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            if (totalUs > 0) onProgress((ex.sampleTime.toFloat() / totalUs).coerceIn(0f, 1f))
                            ex.advance()
                        }
                    }
                }
                if (!decOutDone) {
                    val oi = dec.dequeueOutputBuffer(dInfo, TIMEOUT_US)
                    when {
                        oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED || (oi >= 0 && enc == null) -> {
                            val of = dec.outputFormat
                            sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            require(channels in 1..2) { "অডিওর চ্যানেল সংখ্যা সমর্থিত নয় ($channels)" }
                            if (enc == null) {
                                val ef = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                                    setInteger(MediaFormat.KEY_BIT_RATE, 160_000)
                                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 16)
                                }
                                enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also {
                                    it.configure(ef, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); it.start()
                                }
                            }
                            if (oi >= 0) feedEncoder(dec, oi, dInfo, enc!!, ::drainEnc, sampleRate, channels, pcmBytes).also { pcmBytes += dInfo.size }
                        }
                        oi >= 0 -> {
                            feedEncoder(dec, oi, dInfo, enc!!, ::drainEnc, sampleRate, channels, pcmBytes).also { pcmBytes += dInfo.size }
                        }
                    }
                    if (oi >= 0 && dInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decOutDone = true
                }
                if (decOutDone && !encEosSent && enc != null) {
                    while (true) {
                        val ii = enc!!.dequeueInputBuffer(TIMEOUT_US)
                        if (ii >= 0) {
                            enc!!.queueInputBuffer(ii, 0, 0, pcmBytes / (2L * channels) * 1_000_000L / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            encEosSent = true; break
                        }
                        drainEnc(0)
                        currentCoroutineContext().ensureActive()
                    }
                }
                drainEnc(0)
            }
        } finally {
            ex.release()
            runCatching { dec.stop() }; runCatching { dec.release() }
            enc?.let { runCatching { it.stop() }; runCatching { it.release() } }
            runCatching { if (muxStarted) muxer.stop() }; runCatching { muxer.release() }
        }
    }

    /** ডিকোডারের একটি PCM বাফার এনকোডারে ঢোকায় (প্রয়োজনে একাধিক ইনপুট-বাফারে ভেঙে), তারপর ডিকোডার-বাফার ছাড়ে। */
    private fun feedEncoder(
        dec: MediaCodec, index: Int, info: MediaCodec.BufferInfo, enc: MediaCodec,
        drain: (Long) -> Unit, sampleRate: Int, channels: Int, bytesSoFar: Long,
    ) {
        val src: ByteBuffer = dec.getOutputBuffer(index)!!
        src.position(info.offset); src.limit(info.offset + info.size)
        var done = 0L
        while (src.hasRemaining()) {
            val ii = enc.dequeueInputBuffer(TIMEOUT_US)
            if (ii < 0) { drain(0); continue }
            val dst = enc.getInputBuffer(ii)!!
            dst.clear()
            val n = minOf(dst.remaining(), src.remaining())
            val oldLimit = src.limit()
            src.limit(src.position() + n)
            dst.put(src)
            src.limit(oldLimit)
            val pts = (bytesSoFar + done) / (2L * channels) * 1_000_000L / sampleRate
            enc.queueInputBuffer(ii, 0, n, pts, 0)
            done += n
            drain(0)
        }
        dec.releaseOutputBuffer(index, false)
    }

    // ------------------------------------------------------------------ ৩. মিশ্রণ
    private fun mux(ctx: Context, video: File, audio: Pair<Uri?, File?>, out: File) {
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val exV = MediaExtractor().apply { setDataSource(video.path) }
        val exA = MediaExtractor().apply {
            if (audio.second != null) setDataSource(audio.second!!.path) else setDataSource(ctx, audio.first!!, null)
        }
        try {
            val vt = (0 until exV.trackCount).first { exV.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
            val at = (0 until exA.trackCount).first { exA.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
            exV.selectTrack(vt); exA.selectTrack(at)
            val mv = muxer.addTrack(exV.getTrackFormat(vt))
            val ma = muxer.addTrack(exA.getTrackFormat(at))
            muxer.start()
            val vDurUs = exV.getTrackFormat(vt).let { if (it.containsKey(MediaFormat.KEY_DURATION)) it.getLong(MediaFormat.KEY_DURATION) else Long.MAX_VALUE }
            copyTrack(exV, muxer, mv, Long.MAX_VALUE)
            // অডিও ভিডিওর দৈর্ঘ্যের বেশি হলে ছেঁটে দিই
            copyTrack(exA, muxer, ma, if (vDurUs == Long.MAX_VALUE) Long.MAX_VALUE else vDurUs + 100_000L)
            muxer.stop()
        } finally {
            exV.release(); exA.release(); runCatching { muxer.release() }
        }
    }

    private fun copyTrack(ex: MediaExtractor, muxer: MediaMuxer, track: Int, maxUs: Long) {
        val buf = ByteBuffer.allocate(1 shl 20)
        val info = MediaCodec.BufferInfo()
        while (true) {
            buf.clear()
            val n = ex.readSampleData(buf, 0)
            if (n < 0 || ex.sampleTime > maxUs) break
            info.set(0, n, ex.sampleTime, if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            muxer.writeSampleData(track, buf, info)
            ex.advance()
        }
    }

    // ------------------------------------------------------------------ গ্যালারিতে সেভ
    private fun saveToGallery(ctx: Context, file: File, name: String): Uri {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/BeatVisualizer")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val r = ctx.contentResolver
            val uri = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: error("গ্যালারিতে ফাইল তৈরি করা যায়নি")
            try {
                r.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
                r.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                runCatching { r.delete(uri, null, null) }
                throw e
            }
            return uri
        }
        // পুরোনো অ্যান্ড্রয়েড (≤ ৯): Movies ফোল্ডারে ফাইল লিখে মিডিয়া স্ক্যান
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "BeatVisualizer").apply { mkdirs() }
        val dest = File(dir, name)
        file.inputStream().use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
        MediaScannerConnection.scanFile(ctx, arrayOf(dest.path), arrayOf("video/mp4"), null)
        return Uri.fromFile(dest)
    }
}
