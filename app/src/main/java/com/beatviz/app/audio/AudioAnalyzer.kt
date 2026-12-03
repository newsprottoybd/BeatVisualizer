package com.beatviz.app.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** একটি মুহূর্তের অডিও তথ্য — সব মান ০..১। */
class FrameData(
    val timeMs: Long,
    val durationMs: Long,
    val bands: FloatArray,
    val level: Float,
    val bass: Float,
    val mid: Float,
    val treble: Float,
    val beat: Float,
    /** এই ফ্রেম যে বিশ্লেষণ থেকে এসেছে (না থাকলে null) — ডট ভিজ্যুয়ালাইজার এ থেকে "ভ্রমণ দূরত্ব" নেয়। */
    val feats: AudioFeatures? = null,
) {
    /**
     * বেস-চালিত ভ্রমণ দূরত্ব (লেয়ারের দৈর্ঘ্যের গুণিতকে)। বিশ্লেষণ না থাকলে শুধু নীরব-গতিতে সময় ধরে এগোয়।
     * পুরোটাই timeMs-এর ওপর নির্ভরশীল (স্টেটলেস), তাই প্লেব্যাক, সিক ও MP4 এক্সপোর্টে একই ফল।
     */
    fun travel(source: String, base: Float, gain: Float, power: Float, leadMs: Int): Float =
        feats?.travel(source, base, gain, power, leadMs, timeMs) ?: (base * timeMs / 1000f)

    companion object {
        /** টেমপ্লেট প্রিভিউয়ের জন্য কৃত্রিম ফ্রেম। */
        fun demo(): FrameData {
            val b = FloatArray(AudioAnalyzer.NB) { i ->
                val p = i / (AudioAnalyzer.NB - 1f)
                (0.85f * (1f - p).pow(0.8f) * (0.55f + 0.45f * kotlin.math.sin(i * 1.7f)).coerceAtLeast(0.15f)).coerceIn(0f, 1f)
            }
            return FrameData(12_000, 200_000, b, 0.6f, 0.7f, 0.5f, 0.3f, 0.5f)
        }
    }
}

/** পুরো গানের আগে-থেকে-হিসাব-করা তথ্য (FPS ফ্রেমে ফ্রেমে)। এক্সপোর্টেও একই ডেটা কাজে লাগবে। */
class AudioFeatures(
    val fps: Int,
    val durationMs: Long,
    private val bands: Array<FloatArray>,
    private val level: FloatArray,
    private val bass: FloatArray,
    private val mid: FloatArray,
    private val treble: FloatArray,
    private val beat: FloatArray,
) {
    /** ডিস্ক ক্যাশে লেখার জন্য (একই গান আবার বাছাই করলে বিশ্লেষণ লাগে না)। */
    fun write(o: java.io.DataOutputStream) {
        o.writeInt(fps); o.writeLong(durationMs); o.writeInt(bands.size)
        for (b in bands) for (v in b) o.writeFloat(v)
        for (a in arrayOf(level, bass, mid, treble, beat)) for (v in a) o.writeFloat(v)
    }

    companion object {
        fun read(i: java.io.DataInputStream): AudioFeatures {
            val fps = i.readInt()
            val dur = i.readLong()
            val n = i.readInt()
            require(n in 3..2_000_000) { "bad cache" }
            val bands = Array(n) { FloatArray(AudioAnalyzer.NB) { i.readFloat() } }
            fun arr() = FloatArray(n) { i.readFloat() }
            return AudioFeatures(fps, dur, bands, arr(), arr(), arr(), arr(), arr())
        }
    }

    // ------------------------------------------------------------------ ডট ভিজ্যুয়ালাইজারের গতি
    private val driveCache = HashMap<String, FloatArray>()
    private val travelCache = HashMap<String, FloatArray>()

    /**
     * সিগন্যালের "আক্রমণ-নরম" রূপ: ওঠার সময় ধীরে (৩০fps-এ ০.৩৪ ধাপ), নামার সময় সঙ্গে সঙ্গে —
     * রেফারেন্স ভিডিওর কণার গতি মেপে এই মান বের করা (বেসের সাথে মিল ০.৮৪)।
     */
    private fun drive(source: String): FloatArray = driveCache.getOrPut(source) {
        val src = when (source) {
            "LEVEL" -> level
            "MID" -> mid
            "TREBLE" -> treble
            "BEAT" -> beat
            else -> bass
        }
        val o = FloatArray(src.size)
        var prev = 0f
        for (i in src.indices) {
            val x = src[i]
            prev += (x - prev) * (if (x > prev) 0.34f else 1f)
            o[i] = prev
        }
        o
    }

    /**
     * গতি(k) = base + gain * drive^power (প্রতি সেকেন্ডে লেয়ারের দৈর্ঘ্যের ভগ্নাংশ); এর ক্রমযোজিত যোগফল।
     * [leadMs] = ভিজ্যুয়াল গানের কতটুকু আগে সাড়া দেবে (ভিডিওতে ≈ ১০০ms)।
     */
    @Synchronized
    fun travel(source: String, base: Float, gain: Float, power: Float, leadMs: Int, ms: Long): Float {
        val key = "$source|$base|$gain|$power|$leadMs"
        val cum = travelCache.getOrPut(key) {
            if (travelCache.size > 8) travelCache.clear()
            val d = drive(source)
            val n = d.size
            val lead = leadMs * fps / 1000f
            val out = FloatArray(n + 1)
            for (k in 0 until n) {
                val p = (k + lead).coerceIn(0f, (n - 1).toFloat())
                val i0 = p.toInt()
                val i1 = min(i0 + 1, n - 1)
                val v = d[i0] + (d[i1] - d[i0]) * (p - i0)
                out[k + 1] = out[k] + (base + gain * v.coerceIn(0f, 1f).pow(power)) / fps
            }
            out
        }
        val pos = (ms.coerceAtLeast(0) * fps / 1000f).coerceIn(0f, (cum.size - 1).toFloat())
        val i0 = pos.toInt()
        val i1 = min(i0 + 1, cum.size - 1)
        return cum[i0] + (cum[i1] - cum[i0]) * (pos - i0)
    }

    fun frameAt(ms: Long): FrameData {
        val n = bands.size
        val pos = (ms.coerceAtLeast(0) * fps / 1000f)
        val i0 = pos.toInt().coerceIn(0, n - 1)
        val i1 = min(i0 + 1, n - 1)
        val fr = (pos - i0).coerceIn(0f, 1f)
        fun l(a: FloatArray) = a[i0] + (a[i1] - a[i0]) * fr
        val b = FloatArray(bands[i0].size) { bands[i0][it] + (bands[i1][it] - bands[i0][it]) * fr }
        return FrameData(ms, durationMs, b, l(level), l(bass), l(mid), l(treble), l(beat), this)
    }
}

object AudioAnalyzer {
    const val FPS = 30
    const val NB = 48
    private const val N = 2048
    private const val BASS_END = 12
    private const val MID_END = 32

    suspend fun analyze(ctx: Context, uri: Uri, onProgress: (Float) -> Unit): AudioFeatures =
        withContext(Dispatchers.Default) {
            val ex = MediaExtractor()
            ex.setDataSource(ctx, uri, null)
            var track = -1
            for (i in 0 until ex.trackCount) {
                val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
                if (mime?.startsWith("audio/") == true) { track = i; break }
            }
            require(track >= 0) { "এই ফাইলে অডিও ট্র্যাক পাওয়া যায়নি" }
            ex.selectTrack(track)
            val inFmt = ex.getTrackFormat(track)
            val totalUs = if (inFmt.containsKey(MediaFormat.KEY_DURATION)) inFmt.getLong(MediaFormat.KEY_DURATION) else 0L
            val codec = MediaCodec.createDecoderByType(inFmt.getString(MediaFormat.KEY_MIME)!!)
            // রিয়েলটাইম নয়, পুরো গতিতে ডিকোড করার ইঙ্গিত (সর্বোচ্চ গতি)
            runCatching {
                inFmt.setInteger(MediaFormat.KEY_PRIORITY, 1)
                inFmt.setInteger(MediaFormat.KEY_OPERATING_RATE, Short.MAX_VALUE.toInt())
            }
            codec.configure(inFmt, null, null, 0)
            codec.start()

            var channels = inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val proc = FrameProcessor()
            proc.setRate(inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE))
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var lastProgress = 0f
            var tmp = ShortArray(8192)
            try {
                while (!outDone) {
                    ensureActive()
                    // ইনপুট: যতগুলো বাফার খালি আছে সব একসাথে ভরি (অপেক্ষা ছাড়া) — আগের ১০ms করে আটকে থাকা বন্ধ
                    while (!inDone) {
                        val ii = codec.dequeueInputBuffer(0)
                        if (ii < 0) break
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            if (totalUs > 0) {
                                val p = (ex.sampleTime.toFloat() / totalUs).coerceIn(0f, 1f)
                                if (p - lastProgress > 0.02f) { lastProgress = p; onProgress(p) }
                            }
                            ex.advance()
                        }
                    }
                    // আউটপুট: যা তৈরি আছে সব তুলে নিই
                    var timeout = 3_000L
                    while (true) {
                        val oi = codec.dequeueOutputBuffer(info, timeout)
                        timeout = 0L
                        if (oi >= 0) {
                            val ob = codec.getOutputBuffer(oi)!!
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            val sb = ob.order(ByteOrder.nativeOrder()).asShortBuffer()
                            val cnt = sb.remaining()
                            if (tmp.size < cnt) tmp = ShortArray(cnt)
                            sb.get(tmp, 0, cnt)
                            val ch = max(1, channels)
                            val inv = 1f / (ch * 32768f)
                            var k = 0
                            while (k + ch <= cnt) {
                                var sum = 0
                                for (c in 0 until ch) sum += tmp[k + c]
                                proc.push(sum * inv)
                                k += ch
                            }
                            codec.releaseOutputBuffer(oi, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) { outDone = true; break }
                        } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val nf = codec.outputFormat
                            channels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            proc.setRate(nf.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                        } else break
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
                ex.release()
            }
            onProgress(1f)
            proc.finish()
        }

    /** স্ট্রিম করা PCM → FPS হারে ব্যান্ড-ম্যাগনিটিউড। */
    private class FrameProcessor {
        private val fft = Fft(N)
        private val win = FloatArray(N) { (0.5 - 0.5 * cos(2.0 * PI * it / (N - 1))).toFloat() }
        private val ring = FloatArray(N)
        private var wp = 0
        private var hop = 0
        private var hopCount = 0
        private var lo = IntArray(NB)
        private var hi = IntArray(NB)
        private val re = FloatArray(N)
        private val im = FloatArray(N)
        private val rawBands = ArrayList<FloatArray>()
        private val rawRms = ArrayList<Float>()

        fun setRate(sr: Int) {
            hop = max(1, sr / FPS)
            val f0 = 40.0
            val f1 = min(16000.0, sr / 2.0 - 1)
            for (b in 0 until NB) {
                val fa = f0 * (f1 / f0).pow(b.toDouble() / NB)
                val fb = f0 * (f1 / f0).pow((b + 1.0) / NB)
                val l = (fa * N / sr).toInt().coerceIn(1, N / 2 - 2)
                lo[b] = l
                hi[b] = max(l + 1, (fb * N / sr).toInt()).coerceAtMost(N / 2 - 1)
            }
        }

        fun push(s: Float) {
            ring[wp] = s
            wp = (wp + 1) % N
            if (++hopCount >= hop) { hopCount = 0; process() }
        }

        private fun process() {
            var sq = 0f
            for (i in 0 until N) {
                val v = ring[(wp + i) % N]
                re[i] = v * win[i]; im[i] = 0f
                sq += v * v
            }
            fft.transform(re, im)
            val out = FloatArray(NB)
            for (b in 0 until NB) {
                var sum = 0f
                for (k in lo[b] until hi[b]) sum += sqrt(re[k] * re[k] + im[k] * im[k])
                out[b] = ln(1f + sum / (hi[b] - lo[b]))
            }
            rawBands.add(out)
            rawRms.add(sqrt(sq / N))
        }

        fun finish(): AudioFeatures {
            val n = rawBands.size
            require(n > 2) { "অডিও খুব ছোট" }
            // প্রতিটি ব্যান্ড ৯৫ শতাংশকে ১ ধরে স্বাভাবিক করা
            val bands = Array(n) { FloatArray(NB) }
            for (b in 0 until NB) {
                val col = FloatArray(n) { rawBands[it][b] }
                val sorted = col.sortedArray()
                val p95 = max(sorted[(n * 0.95f).toInt().coerceIn(0, n - 1)], 1e-4f)
                for (k in 0 until n) bands[k][b] = (col[k] / p95).coerceIn(0f, 1f).pow(1.5f)
            }
            val rmsSorted = rawRms.sorted()
            val rmsP95 = max(rmsSorted[(n * 0.95f).toInt().coerceIn(0, n - 1)], 1e-4f)
            val levelRaw = FloatArray(n) { (rawRms[it] / rmsP95).coerceIn(0f, 1f).pow(0.8f) }
            val bassRaw = FloatArray(n) { k -> avg(bands[k], 0, BASS_END) }
            val midRaw = FloatArray(n) { k -> avg(bands[k], BASS_END, MID_END) }
            val trebRaw = FloatArray(n) { k -> avg(bands[k], MID_END, NB) }

            // বিট শনাক্তকরণ: বেসের পজিটিভ ফ্লাক্স + অ্যাডাপ্টিভ থ্রেশহোল্ড
            val beat = FloatArray(n)
            var meanFlux = 0f
            var last = -10
            var env = 0f
            for (k in 1 until n) {
                val flux = max(0f, bassRaw[k] - bassRaw[k - 1])
                val onset = flux > meanFlux * 1.8f + 0.03f && k - last >= 4
                meanFlux += (flux - meanFlux) / 30f
                env *= 0.80f
                if (onset) { last = k; env = max(env, (0.65f + flux * 2f).coerceAtMost(1f)) }
                beat[k] = env
            }
            // আক্রমণ দ্রুত, ক্ষয় ধীর — নরম নড়াচড়ার জন্য
            for (b in 0 until NB) smooth(bands, b)
            return AudioFeatures(
                FPS, n * 1000L / FPS, bands,
                smooth(levelRaw), smooth(bassRaw), smooth(midRaw), smooth(trebRaw), beat,
            )
        }

        private fun avg(a: FloatArray, from: Int, to: Int): Float {
            var s = 0f
            for (i in from until to) s += a[i]
            return s / (to - from)
        }

        private fun smooth(a: FloatArray): FloatArray {
            var prev = 0f
            for (i in a.indices) {
                val x = a[i]
                prev += (x - prev) * (if (x >= prev) 0.8f else 0.3f)
                a[i] = prev
            }
            return a
        }

        private fun smooth(frames: Array<FloatArray>, b: Int) {
            var prev = 0f
            for (k in frames.indices) {
                val x = frames[k][b]
                prev += (x - prev) * (if (x >= prev) 0.8f else 0.3f)
                frames[k][b] = prev
            }
        }
    }
}
