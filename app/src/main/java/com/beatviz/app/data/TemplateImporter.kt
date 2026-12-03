package com.beatviz.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.beatviz.app.model.Layer
import com.beatviz.app.model.LayerSpecs
import com.beatviz.app.model.LayerType
import com.beatviz.app.model.Template
import com.caverock.androidsvg.SVG
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class ImportResult(val template: Template, val summary: String)

/**
 * যেকোনো ফাইল/প্যাকেজ ইম্পোর্ট: ফাইলের এক্সটেনশন নয়, ভেতরের বাইট (magic number) দেখে ফরম্যাট চেনে।
 *
 * সমর্থিত:
 *  - ZIP-ভিত্তিক যেকোনো প্যাকেজ (.bvt, .zip, .lottie, নেস্টেড ZIP সহ) — ভেতরের সবকিছু আলাদাভাবে প্রসেস
 *  - নেটিভ টেমপ্লেট (template.json + assets/) — ছবি ও ফন্টসহ হুবহু ফেরত
 *  - PSD (8-bit RGB; প্রতিটি লেয়ার আলাদা ছবি-লেয়ার, নাম/স্বচ্ছতা/দৃশ্যমানতা/অবস্থানসহ; লেয়ার না থাকলে কম্পোজিট)
 *  - Lottie (.json / .lottie / .tgs): ছবি, সলিড, টেক্সট ও সাধারণ আয়ত/বৃত্ত শেপ লেয়ার
 *  - SVG (AndroidSVG দিয়ে ছবিতে রূপান্তর — আইকন/ভেক্টর)
 *  - ছবি (PNG, JPEG, WebP, GIF, BMP ইত্যাদি — যা Android পড়তে পারে)
 *  - ফন্ট (TTF, OTF, TTC) — টেক্সট লেয়ারে প্রয়োগ হয়
 *  - GZIP (.gz/.tgs) খুলে ভেতরের ফরম্যাট শনাক্ত
 * একসাথে একাধিক ফাইল বাছাই করলে সব মিলিয়ে একটি টেমপ্লেট হয়।
 */
class TemplateImporter(private val ctx: Context, private val repo: TemplateRepository) {

    private enum class Fmt { ZIP, GZIP, PSD, PSB, SVG, FONT, WOFF, JSON, IMAGE, UNKNOWN }

    private class Build {
        var width = 1280
        var height = 720
        var canvasSet = false          // ক্যানভাস অনুপাত কোনো উৎস (ছবি/PSD/Lottie) থেকে ঠিক হয়ে গেছে
        var designSource = false       // PSD/Lottie — নিজস্ব ব্যাকগ্রাউন্ড আছে ধরা হয়
        val layers = ArrayList<Layer>()
        val fonts = ArrayList<String>()
        var native: Template? = null
        var vizSummary: String? = null
        var images = 0
        var svgs = 0
        var psdLayers = 0
        var lottieLayers = 0
        val skipped = ArrayList<String>()
        var sourceName: String? = null
    }

    private val MAX_BYTES = 300L * 1024 * 1024
    private val STD = listOf(1080 to 1080, 1080 to 1350, 720 to 1280, 1280 to 720, 1280 to 960, 960 to 1280)
    private val QUIET_JSON = setOf("manifest.json", "package.json", "meta.json", "metadata.json", "state.json")

    private fun uid() = UUID.randomUUID().toString()

    // ===================================================================== প্রবেশ
    fun import(uris: List<Uri>): ImportResult {
        val b = Build()
        for (u in uris) {
            val name = displayName(u) ?: "file"
            val bytes = ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() }
            require(bytes.size <= MAX_BYTES) { "\"$name\" অতিরিক্ত বড় (সর্বোচ্চ ৩০০ MB)" }
            if (b.sourceName == null) b.sourceName = name.substringBeforeLast('.')
            process(name, bytes, b, 0, emptyMap())
        }
        return finish(b)
    }

    private fun displayName(uri: Uri): String? =
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && i >= 0) c.getString(i) else null
        }

    // ===================================================================== ফরম্যাট শনাক্ত
    private fun sniff(b: ByteArray): Fmt {
        fun at(vararg v: Int) = b.size >= v.size && v.indices.all { (b[it].toInt() and 0xFF) == v[it] }
        if (at(0x50, 0x4B, 0x03, 0x04) || at(0x50, 0x4B, 0x05, 0x06)) return Fmt.ZIP
        if (at(0x1F, 0x8B)) return Fmt.GZIP
        if (at(0x38, 0x42, 0x50, 0x53)) return if (b.size > 5 && b[5].toInt() == 2) Fmt.PSB else Fmt.PSD
        if (at(0x77, 0x4F, 0x46, 0x46) || at(0x77, 0x4F, 0x46, 0x32)) return Fmt.WOFF
        if (at(0x00, 0x01, 0x00, 0x00) || at(0x4F, 0x54, 0x54, 0x4F) || at(0x74, 0x72, 0x75, 0x65) || at(0x74, 0x74, 0x63, 0x66)) return Fmt.FONT
        if (at(0x89, 0x50, 0x4E, 0x47) || at(0xFF, 0xD8, 0xFF) || at(0x47, 0x49, 0x46, 0x38) ||
            (at(0x52, 0x49, 0x46, 0x46) && b.size > 12 && String(b, 8, 4, Charsets.ISO_8859_1) == "WEBP")
        ) return Fmt.IMAGE
        val head = String(b, 0, min(b.size, 2048), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        if (head.startsWith("{")) return Fmt.JSON
        if (head.contains("<svg", ignoreCase = true)) return Fmt.SVG
        if (decodeBounds(b) != null) return Fmt.IMAGE // BMP, HEIC ইত্যাদি — Android যা পারে
        return Fmt.UNKNOWN
    }

    private fun decodeBounds(bytes: ByteArray): Pair<Int, Int>? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
    }

    // ===================================================================== রাউটার
    private fun process(name: String, bytes: ByteArray, b: Build, depth: Int, siblings: Map<String, ByteArray>) {
        if (depth > 3) { b.skipped.add(name); return }
        try {
            when (sniff(bytes)) {
                Fmt.ZIP -> processZip(name, bytes, b, depth)
                Fmt.GZIP -> {
                    val raw = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
                    process(name, raw, b, depth + 1, siblings)
                }
                Fmt.PSD -> addPsd(name, bytes, b)
                Fmt.PSB -> b.skipped.add("$name (PSB বড়-PSD সমর্থিত নয়)")
                Fmt.SVG -> addSvg(name, bytes, b)
                Fmt.FONT -> { b.fonts.add(repo.writeAsset(bytes)) }
                Fmt.WOFF -> b.skipped.add("$name (WOFF ফন্ট সমর্থিত নয় — TTF/OTF দিন)")
                Fmt.JSON -> addJson(name, bytes, b, siblings)
                Fmt.IMAGE -> addImage(name, bytes, b)
                Fmt.UNKNOWN -> b.skipped.add(name)
            }
        } catch (e: Exception) {
            b.skipped.add("$name (${e.message ?: "পড়া যায়নি"})")
        }
    }

    private fun processZip(name: String, bytes: ByteArray, b: Build, depth: Int) {
        val entries = LinkedHashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                val leaf = File(e.name).name
                if (!e.isDirectory && !e.name.contains("__MACOSX") && !leaf.startsWith(".")) {
                    val data = zip.readBytes()
                    total += data.size
                    require(total <= MAX_BYTES) { "ZIP-এর ভেতরের ফাইল অতিরিক্ত বড়" }
                    entries[e.name] = data
                }
                e = zip.nextEntry
            }
        }
        // zip-slip এড়াতে শুধু ফাইলের নাম (leaf) ব্যবহার
        val leafMap = HashMap<String, ByteArray>()
        entries.forEach { (k, v) -> leafMap[File(k).name] = v }

        // ০) .viz (Avee-ধাঁচ: scene.json + ছবি) — কম্পোজিশন-গ্রাফ থেকে সব লেয়ার ঠিক ক্রমে
        if (b.native == null && b.layers.isEmpty()) {
            val scene = VizConverter.findScene(leafMap)
            if (scene != null) { addViz(name, scene, leafMap, b); return }
        }
        // ১) নেটিভ টেমপ্লেট (.bvt)
        val tj = entries.entries.firstOrNull { File(it.key).name == "template.json" }
        if (tj != null && b.native == null && b.layers.isEmpty()) {
            val json = String(tj.value, Charsets.UTF_8)
            if (looksNative(json)) { b.native = repo.importNative(json, leafMap); return }
        }
        // ২) Lottie (.lottie বা ZIP-এ রাখা Lottie JSON) — ছবি একই প্যাকেজ থেকে
        val lottie = entries.entries.sortedBy { it.key }.firstOrNull { en ->
            File(en.key).name !in QUIET_JSON && en.key.endsWith(".json", true) && isLottie(en.value)
        }
        if (lottie != null) { addLottie(lottie.value, leafMap, b, name); return }
        // ৩) সাধারণ প্যাকেজ: ভেতরের প্রতিটি ফাইল আলাদাভাবে শনাক্ত ও প্রসেস
        for ((path, data) in entries.entries.sortedBy { it.key }) {
            val leaf = File(path).name
            if (leaf in QUIET_JSON) continue
            process(leaf, data, b, depth + 1, leafMap)
        }
    }

    /** .viz: scene.json-এর প্রতিটি element একটি লেয়ার; ছবিগুলো প্যাকেজ থেকে অ্যাপের ফোল্ডারে। */
    private fun addViz(name: String, sceneName: String, files: Map<String, ByteArray>, b: Build) {
        val r = VizConverter.convert(
            sceneJson = String(files.getValue(sceneName), Charsets.UTF_8),
            files = files,
            sink = VizAssetSink { _, bytes -> repo.writeAsset(bytes) },
            dims = { bytes -> decodeBounds(bytes) },
            id = uid(),
            name = baseName(name).ifBlank { "viz" },
        )
        repo.save(r.template)
        b.native = r.template
        val hidden = r.template.layers.count { !it.visible }
        b.vizSummary = "\"${r.template.name}\" ইম্পোর্ট হয়েছে — $sceneName-এর ${r.elementCount}টি element থেকে " +
            "${r.template.layers.size}টি লেয়ার (${r.template.layers.size - hidden}টি দৃশ্যমান, ${hidden}টি লুকানো মাস্ক/সোর্স/অদৃশ্য)"
        b.skipped.addAll(r.notes.filter { it.contains("সমর্থিত নয়") || it.contains("প্যাকেজে নেই") })
    }

    private fun looksNative(json: String) = json.contains("\"layers\"") && json.contains("\"type\"") && !json.contains("\"ty\"")

    private fun isLottie(bytes: ByteArray): Boolean = try {
        val o = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
        o.has("layers") && o.has("w") && o.has("h") && o.get("layers").isJsonArray
    } catch (_: Exception) { false }

    private fun addJson(name: String, bytes: ByteArray, b: Build, siblings: Map<String, ByteArray>) {
        val text = String(bytes, Charsets.UTF_8)
        when {
            VizConverter.isViz(bytes) && b.native == null && b.layers.isEmpty() ->
                addViz(name, name, siblings + (name to bytes), b)
            isLottie(bytes) -> addLottie(bytes, siblings, b, name)
            looksNative(text) && b.native == null && b.layers.isEmpty() -> b.native = repo.importNative(text, siblings)
            name in QUIET_JSON -> {}
            else -> b.skipped.add("$name (অজানা JSON)")
        }
    }

    // ===================================================================== ছবি / SVG
    private fun nearestRatio(ia: Float): Pair<Int, Int> =
        STD.minByOrNull { abs(ln((it.first.toFloat() / it.second) / ia)) }!!

    private fun baseName(n: String) = n.substringBeforeLast('.').ifBlank { n }

    private fun addImage(name: String, bytes: ByteArray, b: Build) {
        val dim = decodeBounds(bytes) ?: run { b.skipped.add(name); return }
        val path = repo.writeAsset(bytes)
        b.images++
        placeBitmapLayer(baseName(name), path, dim.first.toFloat() / dim.second, b, allowBackground = true)
    }

    private fun addSvg(name: String, bytes: ByteArray, b: Build) {
        val svg = SVG.getFromInputStream(ByteArrayInputStream(bytes))
        var w = svg.documentWidth
        var h = svg.documentHeight
        if (w <= 0f || h <= 0f) {
            val vb = svg.documentViewBox
            if (vb != null) { w = vb.width(); h = vb.height() }
        }
        if (w <= 0f || h <= 0f) { w = 512f; h = 512f }
        val k = 1024f / max(w, h)
        val bw = max(1, (w * k).roundToInt())
        val bh = max(1, (h * k).roundToInt())
        svg.setDocumentWidth(bw.toFloat())
        svg.setDocumentHeight(bh.toFloat())
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        svg.renderToCanvas(Canvas(bmp))
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        b.svgs++
        // আইকন/ভেক্টর কখনো ব্যাকগ্রাউন্ড হয় না
        placeBitmapLayer("SVG: " + baseName(name), repo.writeAsset(out.toByteArray()), bw.toFloat() / bh, b, allowBackground = false)
    }

    /** প্রথম ছবি (যদি ব্যাকগ্রাউন্ড হওয়ার অনুমতি থাকে) ফুল-ক্যানভাস; বাকিগুলো নিজস্ব অনুপাতে ছোট লেয়ার। */
    private fun placeBitmapLayer(name: String, path: String, ia: Float, b: Build, allowBackground: Boolean) {
        val base = LayerSpecs.newLayer(LayerType.IMAGE)
        if (allowBackground && b.layers.isEmpty() && !b.canvasSet) {
            val r = nearestRatio(ia)
            b.width = r.first; b.height = r.second; b.canvasSet = true
            b.layers.add(base.copy(id = uid(), name = name, props = mapOf("src" to path, "fit" to "crop")))
            return
        }
        val ca = b.width.toFloat() / b.height
        var w = 0.4f
        var h = w * ca / ia
        if (h > 0.6f) { h = 0.6f; w = h * ia / ca }
        val n = b.layers.size
        val off = ((n % 5) - 2) * 0.05f
        b.layers.add(
            base.copy(
                id = uid(), name = name, x = 0.5f + off, y = 0.5f + off, w = w, h = h,
                props = mapOf("src" to path, "fit" to "crop"),
            )
        )
    }

    // ===================================================================== PSD
    private fun u16(a: ByteArray, p: Int) = ((a[p].toInt() and 0xFF) shl 8) or (a[p + 1].toInt() and 0xFF)

    private fun unpackBits(src: ByteArray, start: Int, n: Int, dst: ByteArray, off: Int, w: Int) {
        var i = start
        val end = min(start + n, src.size)
        var o = 0
        while (i < end && o < w) {
            val c = src[i++].toInt()
            if (c >= 0) {
                val cnt = c + 1
                val k = min(cnt, min(w - o, end - i))
                if (k > 0) System.arraycopy(src, i, dst, off + o, k)
                i += cnt; o += cnt
            } else if (c != -128 && i < end) {
                val cnt = 1 - c
                val v = src[i++]
                val k = min(cnt, w - o)
                for (j in 0 until k) dst[off + o + j] = v
                o += cnt
            }
        }
    }

    /** একটি চ্যানেলের (compression u16 + ডেটা) ডিকোড; raw ও RLE সমর্থিত। */
    private fun decodePlane(a: ByteArray, pos: Int, len: Int, w: Int, h: Int): ByteArray? {
        if (len < 2 || w <= 0 || h <= 0 || pos + len > a.size) return null
        val out = ByteArray(w * h)
        when (u16(a, pos)) {
            0 -> { if (len - 2 < w * h) return null; System.arraycopy(a, pos + 2, out, 0, w * h) }
            1 -> {
                var p = pos + 2 + h * 2
                for (y in 0 until h) {
                    val rl = u16(a, pos + 2 + y * 2)
                    unpackBits(a, p, rl, out, y * w, w)
                    p += rl
                }
            }
            else -> return null
        }
        return out
    }

    private fun argbBitmapBytes(r: ByteArray, g: ByteArray, bl: ByteArray, al: ByteArray?, w: Int, h: Int): ByteArray {
        val px = IntArray(w * h)
        for (i in px.indices) {
            val a = if (al != null) al[i].toInt() and 0xFF else 255
            px[i] = (a shl 24) or ((r[i].toInt() and 0xFF) shl 16) or ((g[i].toInt() and 0xFF) shl 8) or (bl[i].toInt() and 0xFF)
        }
        val bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun addPsd(name: String, a: ByteArray, b: Build) {
        val bb = ByteBuffer.wrap(a)
        bb.position(12)
        val nCh = bb.short.toInt() and 0xFFFF
        val H = bb.int
        val W = bb.int
        val depth = bb.short.toInt()
        val mode = bb.short.toInt()
        require(depth == 8 && mode == 3 && W > 0 && H > 0) { "শুধু 8-bit RGB PSD সমর্থিত" }
        fun skipBlock() { val n = bb.int; bb.position(bb.position() + n) }
        skipBlock()                                 // color mode data
        skipBlock()                                 // image resources
        val lmLen = bb.int
        val lmEnd = bb.position() + lmLen
        val before = b.layers.size

        if (!b.canvasSet) {
            val k = 1280f / max(W, H)
            b.width = max(1, (W * k).roundToInt()); b.height = max(1, (H * k).roundToInt())
            b.canvasSet = true
        }
        b.designSource = true

        if (lmLen > 0) {
            bb.int // layer info length
            var count = bb.short.toInt()
            if (count < 0) count = -count
            class Rec(val top: Int, val left: Int, val bottom: Int, val right: Int, val ids: IntArray, val lens: IntArray,
                      val opacity: Int, val visible: Boolean, val name: String)
            val recs = ArrayList<Rec>()
            for (i in 0 until min(count, 200)) {
                val top = bb.int; val left = bb.int; val bottom = bb.int; val right = bb.int
                val n = bb.short.toInt() and 0xFFFF
                val ids = IntArray(n); val lens = IntArray(n)
                for (c in 0 until n) { ids[c] = bb.short.toInt(); lens[c] = bb.int }
                bb.position(bb.position() + 8)       // '8BIM' + blend key
                val opacity = bb.get().toInt() and 0xFF
                bb.get()                              // clipping
                val flags = bb.get().toInt() and 0xFF
                bb.get()                              // filler
                val extraEnd = bb.int + bb.position()
                skipBlock()                           // layer mask
                skipBlock()                           // blending ranges
                val nl = bb.get().toInt() and 0xFF
                val nm = String(a, bb.position(), nl, Charsets.ISO_8859_1)
                bb.position(extraEnd)
                recs.add(Rec(top, left, bottom, right, ids, lens, opacity, (flags and 2) == 0, nm))
            }
            var pos = bb.position()
            var idx = 0
            for (rc in recs) {
                idx++
                val w = rc.right - rc.left
                val h = rc.bottom - rc.top
                var r: ByteArray? = null; var g: ByteArray? = null; var bl: ByteArray? = null; var al: ByteArray? = null
                val usable = w > 0 && h > 0 && w.toLong() * h <= 25_000_000L
                for (c in rc.ids.indices) {
                    if (usable) {
                        when (rc.ids[c]) {
                            0 -> r = decodePlane(a, pos, rc.lens[c], w, h)
                            1 -> g = decodePlane(a, pos, rc.lens[c], w, h)
                            2 -> bl = decodePlane(a, pos, rc.lens[c], w, h)
                            -1 -> al = decodePlane(a, pos, rc.lens[c], w, h)
                        }
                    }
                    pos += rc.lens[c]
                }
                if (!usable || r == null || g == null || bl == null) continue // গ্রুপ-মার্কার / খালি / অসমর্থিত কম্প্রেশন
                val path = repo.writeAsset(argbBitmapBytes(r, g, bl, al, w, h))
                b.layers.add(
                    LayerSpecs.newLayer(LayerType.IMAGE).copy(
                        id = uid(), name = rc.name.ifBlank { "লেয়ার $idx" }, visible = rc.visible,
                        x = (rc.left + w / 2f) / W, y = (rc.top + h / 2f) / H, w = w.toFloat() / W, h = h.toFloat() / H,
                        opacity = rc.opacity / 255f, props = mapOf("src" to path, "fit" to "crop"),
                    )
                )
                b.psdLayers++
            }
        }
        // লেয়ার না পেলে (ফ্ল্যাট PSD) কম্পোজিট ছবি
        if (b.layers.size == before && nCh >= 3) {
            val p = lmEnd
            val comp = u16(a, p)
            val planes = ArrayList<ByteArray>()
            val plane = W * H
            if (comp == 0) {
                for (c in 0 until min(nCh, 4)) planes.add(a.copyOfRange(p + 2 + c * plane, p + 2 + (c + 1) * plane))
            } else if (comp == 1) {
                var rp = p + 2 + nCh * H * 2
                for (c in 0 until min(nCh, 4)) {
                    val out = ByteArray(plane)
                    for (y in 0 until H) {
                        val rl = u16(a, p + 2 + (c * H + y) * 2)
                        unpackBits(a, rp, rl, out, y * W, W)
                        rp += rl
                    }
                    planes.add(out)
                }
                // ৪র্থ চ্যানেলের বাইরের চ্যানেলগুলোর ডেটা বাদ যায়, কিন্তু ইনডেক্স ঠিক রাখতে আগেই ক্রম মেনে পড়া হয়েছে
            } else throw IllegalArgumentException("অসমর্থিত PSD কম্প্রেশন")
            val path = repo.writeAsset(argbBitmapBytes(planes[0], planes[1], planes[2], planes.getOrNull(3), W, H))
            b.layers.add(LayerSpecs.newLayer(LayerType.IMAGE).copy(id = uid(), name = baseName(name), props = mapOf("src" to path, "fit" to "crop")))
            b.psdLayers++
        }
        if (b.layers.size == before) b.skipped.add("$name (PSD-তে পড়ার মতো লেয়ার নেই)")
    }

    // ===================================================================== Lottie
    private fun fitCanvas(cw: Float, ch: Float): Pair<Int, Int> =
        if (cw >= ch) 1280 to max(1, (1280f * ch / cw).roundToInt()) else max(1, (1280f * cw / ch).roundToInt()) to 1280

    /** Lottie প্রপার্টি ("k" স্থির সংখ্যা/অ্যারে, বা কীফ্রেমের প্রথম মান) → FloatArray। */
    private fun prop(o: JsonObject?, key: String): FloatArray? {
        val p = o?.get(key)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val k = p.get("k") ?: return null
        if (k.isJsonPrimitive) return floatArrayOf(k.asFloat)
        if (!k.isJsonArray) return null
        val arr = k.asJsonArray
        if (arr.size() == 0) return null
        if (arr.get(0).isJsonPrimitive) return FloatArray(arr.size()) { arr.get(it).asFloat }
        val s = arr.get(0).asJsonObject.get("s")
        return if (s != null && s.isJsonArray) FloatArray(s.asJsonArray.size()) { s.asJsonArray.get(it).asFloat } else null
    }

    private fun hex(r: Float, g: Float, bl: Float): String =
        "#%02X%02X%02X".format((r * 255).roundToInt().coerceIn(0, 255), (g * 255).roundToInt().coerceIn(0, 255), (bl * 255).roundToInt().coerceIn(0, 255))

    private class ShapeInfo(var kind: String? = null, var w: Float = 0f, var h: Float = 0f, var px: Float = 0f, var py: Float = 0f, var color: String? = null)

    private fun findShape(items: JsonArray?, out: ShapeInfo) {
        if (items == null) return
        for (el in items) {
            val o = el.asJsonObject
            when (o.get("ty")?.asString) {
                "gr" -> findShape(o.getAsJsonArray("it"), out)
                "rc", "el" -> if (out.kind == null) {
                    val s = prop(o, "s")
                    val p = prop(o, "p")
                    if (s != null && s.size >= 2) {
                        out.kind = if (o.get("ty").asString == "rc") "rect" else "circle"
                        out.w = s[0]; out.h = s[1]
                        out.px = p?.getOrNull(0) ?: 0f; out.py = p?.getOrNull(1) ?: 0f
                    }
                }
                "fl" -> if (out.color == null) {
                    val c = prop(o, "c")
                    if (c != null && c.size >= 3) out.color = hex(c[0], c[1], c[2])
                }
            }
        }
    }

    private fun addLottie(bytes: ByteArray, files: Map<String, ByteArray>, b: Build, name: String) {
        val root = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
        val cw = root.get("w").asFloat
        val ch = root.get("h").asFloat
        require(cw > 0f && ch > 0f) { "Lottie ক্যানভাস মাপ ঠিক নয়" }
        if (!b.canvasSet) {
            val f = fitCanvas(cw, ch)
            b.width = f.first; b.height = f.second; b.canvasSet = true
        }
        b.designSource = true
        val assets = HashMap<String, JsonObject>()
        root.getAsJsonArray("assets")?.forEach { a ->
            val o = a.asJsonObject
            o.get("id")?.asString?.let { assets[it] = o }
        }
        val arr = root.getAsJsonArray("layers") ?: return
        val before = b.layers.size
        // Lottie-তে ০ নম্বর লেয়ার সবার ওপরে; আমাদের তালিকায় শেষটি ওপরে → উল্টো ক্রমে যোগ
        for (i in arr.size() - 1 downTo 0) {
            val lo = arr.get(i).asJsonObject
            try {
                val layer = lottieLayer(lo, cw, ch, assets, files, b)
                if (layer != null) { b.layers.add(layer); b.lottieLayers++ }
            } catch (e: Exception) {
                b.skipped.add("${baseName(name)}: ${lo.get("nm")?.asString ?: "লেয়ার $i"}")
            }
        }
        if (b.layers.size == before) b.skipped.add("$name (Lottie-তে সমর্থিত লেয়ার নেই)")
    }

    private fun lottieLayer(lo: JsonObject, cw: Float, ch: Float, assets: Map<String, JsonObject>, files: Map<String, ByteArray>, b: Build): Layer? {
        val ty = lo.get("ty")?.asInt ?: return null
        val ks = lo.getAsJsonObject("ks")
        val pos = prop(ks, "p") ?: floatArrayOf(cw / 2f, ch / 2f)
        val anc = prop(ks, "a") ?: floatArrayOf(0f, 0f)
        val sc = prop(ks, "s") ?: floatArrayOf(100f, 100f)
        val rot = prop(ks, "r")?.getOrNull(0) ?: 0f
        val op = (prop(ks, "o")?.getOrNull(0) ?: 100f) / 100f
        val sx = sc[0] / 100f
        val sy = (if (sc.size > 1) sc[1] else sc[0]) / 100f
        val nm = lo.get("nm")?.asString ?: "লেয়ার"
        val hidden = lo.get("hd")?.asBoolean ?: false

        /** লেয়ারের ভেতরের বিন্দু (lcx,lcy) কে ক্যানভাস স্থানাঙ্কে এনে Layer-এর x,y,w,h (০..১ অনুপাত) বানায়। */
        fun place(lw: Float, lh: Float, lcx: Float, lcy: Float, type: LayerType, props: Map<String, String>): Layer {
            val vx = (lcx - anc[0]) * sx
            val vy = (lcy - anc[1]) * sy
            val a = Math.toRadians(rot.toDouble())
            val rx = (vx * cos(a) - vy * sin(a)).toFloat()
            val ry = (vx * sin(a) + vy * cos(a)).toFloat()
            return LayerSpecs.newLayer(type).copy(
                id = uid(), name = nm, visible = !hidden,
                x = (pos[0] + rx) / cw, y = (pos[1] + ry) / ch,
                w = abs(lw * sx) / cw, h = abs(lh * sy) / ch,
                rotation = rot, opacity = op.coerceIn(0f, 1f), props = props,
            )
        }

        return when (ty) {
            2 -> { // ছবি
                val asset = assets[lo.get("refId")?.asString ?: return null] ?: return null
                val p = asset.get("p")?.asString ?: return null
                val data: ByteArray? = if (p.startsWith("data:")) Base64.decode(p.substringAfter(','), Base64.DEFAULT) else files[File(p).name]
                if (data == null) { b.skipped.add("$nm (ছবি ফাইল প্যাকেজে নেই: ${File(p).name})"); return null }
                val path = repo.writeAsset(data)
                place(asset.get("w").asFloat, asset.get("h").asFloat, asset.get("w").asFloat / 2f, asset.get("h").asFloat / 2f,
                    LayerType.IMAGE, mapOf("src" to path, "fit" to "crop"))
            }
            1 -> { // সলিড
                val w = lo.get("sw").asFloat; val h = lo.get("sh").asFloat
                val col = lo.get("sc")?.asString ?: "#000000"
                place(w, h, w / 2f, h / 2f, LayerType.SHAPE, mapOf("shape" to "rect", "fill" to col, "fillAlpha" to "1"))
            }
            5 -> { // টেক্সট
                val d = lo.getAsJsonObject("t")?.getAsJsonObject("d")?.getAsJsonArray("k")?.get(0)?.asJsonObject?.getAsJsonObject("s") ?: return null
                val text = d.get("t")?.asString ?: return null
                val size = d.get("s")?.asFloat ?: 40f
                val fc = d.getAsJsonArray("fc")
                val col = if (fc != null && fc.size() >= 3) hex(fc[0].asFloat, fc[1].asFloat, fc[2].asFloat) else "#FFFFFF"
                val tw = max(size * text.length * 0.6f, size)
                place(tw, size * 1.4f, 0f, 0f, LayerType.TEXT,
                    mapOf("text" to text.replace("\r", "\n"), "size" to (size * abs(sy) / ch).toString(), "color" to col, "align" to "center"))
            }
            4 -> { // শেপ: প্রথম আয়ত/বৃত্ত + ফিল রং
                val info = ShapeInfo()
                findShape(lo.getAsJsonArray("shapes"), info)
                val kind = info.kind ?: run { b.skipped.add("$nm (জটিল শেপ পাথ)"); return null }
                place(info.w, info.h, info.px, info.py, LayerType.SHAPE,
                    mapOf("shape" to kind, "fill" to (info.color ?: "#FFFFFF"), "fillAlpha" to "1"))
            }
            else -> null // null/precomp/অডিও লেয়ার
        }
    }

    // ===================================================================== শেষ ধাপ
    private fun finish(b: Build): ImportResult {
        val skipNote = if (b.skipped.isEmpty()) "" else
            " · বাদ গেছে: " + b.skipped.take(3).joinToString(", ") + if (b.skipped.size > 3) " (+${b.skipped.size - 3})" else ""

        b.native?.let { t -> return ImportResult(t, (b.vizSummary ?: "\"${t.name}\" ইম্পোর্ট হয়েছে (${t.layers.size}টি লেয়ার)") + skipNote) }

        var layers: List<Layer> = b.layers.toList()
        val font = b.fonts.firstOrNull()
        if (layers.isEmpty() && font == null) {
            throw IllegalArgumentException("কোনো সমর্থিত ডিজাইন/অ্যাসেট পাওয়া যায়নি$skipNote")
        }
        // শুধু ফন্ট দিলে: ফন্টটি দেখানোর জন্য নমুনা টেক্সট লেয়ার
        if (layers.isEmpty() && font != null) {
            layers = listOf(
                LayerSpecs.newLayer(LayerType.TEXT).copy(
                    id = uid(), name = "নমুনা টেক্সট", w = 0.8f, h = 0.15f,
                    props = mapOf("text" to "Aa Bb Cc 123", "size" to "0.1"),
                )
            )
        }
        // ফন্ট থাকলে ফন্টহীন সব টেক্সট লেয়ারে বসাই
        if (font != null) {
            layers = layers.map { if (it.type == LayerType.TEXT && it.props["font"].isNullOrEmpty()) it.copy(props = it.props + ("font" to font)) else it }
        }
        // নিজস্ব ব্যাকগ্রাউন্ড না থাকলে (PSD/Lottie ছাড়া) গ্র্যাডিয়েন্ট ব্যাকগ্রাউন্ড
        val first = layers.first()
        val fullBleedImage = first.type == LayerType.IMAGE && first.w >= 0.98f && first.h >= 0.98f
        if (!b.designSource && !fullBleedImage) {
            layers = listOf(LayerSpecs.newLayer(LayerType.IMAGE).copy(id = uid(), name = "ব্যাকগ্রাউন্ড")) + layers
        }
        val t = Template(
            id = uid(), name = (b.sourceName ?: "ইম্পোর্টেড").ifBlank { "ইম্পোর্টেড" },
            width = b.width, height = b.height, builtin = false, layers = layers,
        )
        repo.save(t)
        val parts = ArrayList<String>()
        if (b.psdLayers > 0) parts.add("PSD লেয়ার ${b.psdLayers}")
        if (b.lottieLayers > 0) parts.add("Lottie লেয়ার ${b.lottieLayers}")
        if (b.images > 0) parts.add("ছবি ${b.images}")
        if (b.svgs > 0) parts.add("SVG ${b.svgs}")
        if (b.fonts.isNotEmpty()) parts.add("ফন্ট ${b.fonts.size}")
        return ImportResult(t, "\"${t.name}\" ইম্পোর্ট হয়েছে — ${parts.joinToString(", ")} (মোট ${layers.size}টি লেয়ার)$skipNote")
    }
}
