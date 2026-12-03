package com.beatviz.app.data

import com.beatviz.app.model.Layer
import com.beatviz.app.model.LayerSpecs
import com.beatviz.app.model.LayerType
import com.beatviz.app.model.Template
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** ছবি/ফাইল অ্যাপের ফোল্ডারে রেখে পাথ ফেরত দেয়। */
fun interface VizAssetSink {
    fun put(name: String, bytes: ByteArray): String
}

class VizResult(val template: Template, val notes: List<String>, val elementCount: Int)

/**
 * `.viz` (Avee-ধাঁচের scene.json + ছবির প্যাকেজ) → অ্যাপের [Template]।
 *
 * কম্পোজিশন-গ্রাফ সমতল (flat) লেয়ার-তালিকায় খুলে দেওয়া হয়:
 *  - প্রতিটি element (ছবি, টেক্সট, বার, ইফেক্ট...) আলাদা একটি লেয়ার হয়; কোনোটি বাদ পড়ে না।
 *  - "composition:N" দিয়ে অন্য কম্পোজিশনকে ছবির মতো বসালে সেই কম্পোজিশনের element-গুলো ঠিক ওই
 *    জায়গায় (নিচ→ওপর ক্রমে) বসে; ওই ছবির অবস্থান/মাপ/ঘূর্ণন/রং-টিন্ট ভেতরের প্রতিটি লেয়ারে প্রয়োগ হয়।
 *  - MaskImage (composition:N) → লেয়ারের "mask" প্রপার্টি (এক বা একাধিক লেয়ার আইডি, কমা দিয়ে)।
 *  - Blur Effect-এর সোর্স কম্পোজিশন → "sources" প্রপার্টি।
 *  - যা আদৌ ক্যানভাসে দেখা যায় না (ক্যানভাসের বাইরের মাস্ক / visible=0) তাও লেয়ার হিসেবে থাকে, তবে লুকানো।
 *
 * কোনো Android ক্লাস লাগে না (JVM-এ টেস্ট করা যায়)।
 */
object VizConverter {

    /** Avee fontSize → ক্যানভাসের উচ্চতার অনুপাত (পুরোনো রেফারেন্স-মিলানো রূপান্তরের সাথে সামঞ্জস্য: 23 → 0.030)। */
    private const val TEXT_SIZE_PER_FONT = 0.0013f

    /** Bars-এর সর্বোচ্চ উচ্চতা = এই ধ্রুবক × heightScale × scale.y (ভয়েস-কার্ডের ওয়েভ ~০.১ উচ্চতা)। */
    private const val BARS_HEIGHT_K = 0.30f

    private val FRIENDLY = mapOf(
        "bg" to "ব্যাকগ্রাউন্ড", "logo" to "লোগো", "vn" to "ভয়েস কার্ড", "edge" to "আলোর রেখা",
        "nick" to "নাম", "no" to "নম্বর", "time" to "সময়", "bars" to "ওয়েভ বার",
    )

    /** ZIP-এর ভেতরের কোন JSON-টি মূল দৃশ্য: scene.json; না থাকলে "compositions" আছে এমন প্রথম JSON। */
    fun findScene(files: Map<String, ByteArray>): String? {
        files.keys.firstOrNull { it.equals("scene.json", true) }?.let { if (isViz(files[it]!!)) return it }
        return files.keys.sorted().firstOrNull { it.endsWith(".json", true) && isViz(files[it]!!) }
    }

    fun isViz(bytes: ByteArray): Boolean = try {
        val o = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
        o.has("compositions") && o.get("compositions").isJsonArray
    } catch (_: Exception) { false }

    fun convert(
        sceneJson: String,
        files: Map<String, ByteArray>,
        sink: VizAssetSink,
        dims: (ByteArray) -> Pair<Int, Int>?,
        id: String,
        name: String,
        builtin: Boolean = false,
        width: Int = 1280,
        height: Int = 720,
    ): VizResult = Run(sceneJson, files, sink, dims, width, height).run(id, name, builtin)

    // ------------------------------------------------------------------ রং
    private class Rgba(val r: Float, val g: Float, val b: Float, val a: Float) {
        operator fun times(o: Rgba) = Rgba(r * o.r, g * o.g, b * o.b, a * o.a)
        fun isWhite() = r > 0.998f && g > 0.998f && b > 0.998f
        private fun c(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        fun hex6(): String = String.format(Locale.US, "#%02X%02X%02X", c(r), c(g), c(b))
        fun hex8(): String = String.format(Locale.US, "#%02X%02X%02X%02X", c(a), c(r), c(g), c(b))
    }

    private val WHITE = Rgba(1f, 1f, 1f, 1f)

    /** Avee-র "Color" = HSLA (সবগুলো ০..১); সাদা = "1 1 1 1"। */
    private fun hsla(h: Float, s: Float, l: Float, a: Float): Rgba {
        val hh = ((h % 1f) + 1f) % 1f
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        fun hue(t0: Float): Float {
            var t = t0
            if (t < 0f) t += 1f
            if (t > 1f) t -= 1f
            return when {
                t < 1f / 6f -> p + (q - p) * 6f * t
                t < 0.5f -> q
                t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
                else -> p
            }
        }
        return Rgba(hue(hh + 1f / 3f), hue(hh), hue(hh - 1f / 3f), a)
    }

    private fun argbInt(v: Int) = Rgba(
        ((v shr 16) and 0xFF) / 255f, ((v shr 8) and 0xFF) / 255f, (v and 0xFF) / 255f, ((v shr 24) and 0xFF) / 255f,
    )

    // ------------------------------------------------------------------ JSON সাহায্যকারী
    /** প্রপার্টি হয় {"v":..., "t":...} নয়তো সরাসরি মান। */
    private fun JsonObject.raw(key: String): JsonElement? {
        val e = get(key) ?: return null
        return if (e.isJsonObject && e.asJsonObject.has("v")) e.asJsonObject.get("v") else e
    }

    private fun JsonObject.str(key: String, def: String = ""): String {
        val e = raw(key) ?: return def
        return if (e.isJsonPrimitive) e.asString else def
    }

    private fun JsonObject.num(key: String, def: Float): Float = str(key).trim().toFloatOrNull() ?: def
    private fun JsonObject.intVal(key: String): Int? = str(key).trim().let { it.toIntOrNull() ?: it.toLongOrNull()?.toInt() }

    private fun JsonObject.pair(key: String, a: Float, b: Float): Pair<Float, Float> {
        val p = str(key).trim().split(Regex("\\s+"))
        return (p.getOrNull(0)?.toFloatOrNull() ?: a) to (p.getOrNull(1)?.toFloatOrNull() ?: b)
    }

    private fun JsonObject.hslaColor(key: String): Rgba {
        val p = str(key).trim().split(Regex("\\s+")).mapNotNull { it.toFloatOrNull() }
        return if (p.size >= 3) hsla(p[0], p[1], p[2], p.getOrElse(3) { 1f }) else WHITE
    }

    private fun refIndex(s: String, prefix: String): Int? =
        if (s.startsWith(prefix)) s.removePrefix(prefix).trim().toIntOrNull() else null

    private fun blendKey(s: String): String = when (s) {
        "Add", "AddAlpha" -> "add"
        "Screen" -> "screen"
        else -> ""
    }

    // ------------------------------------------------------------------ কম্পোজিশন গ্রুপের রূপান্তর
    private class G(
        val x: Float, val y: Float, val sx: Float, val sy: Float, val rot: Float,
        val mul: Rgba, val gradFrom: Rgba?, val gradTo: Rgba?,
        val dup: Boolean, val hidden: Boolean, val helper: Boolean,
        val maskComp: Int?, val path: String,
    ) {
        val identity: Boolean
            get() = abs(x - 0.5f) < 1e-4f && abs(y - 0.5f) < 1e-4f &&
                abs(sx - 1f) < 1e-4f && abs(sy - 1f) < 1e-4f && abs(rot) < 1e-3f
    }

    private class Item(
        var layer: Layer,
        val comp: Int,
        val identity: Boolean,
        val dup: Boolean,
        val helper: Boolean,
        val maskComp: Int?,
        val srcComp: Int?,
    ) {
        val isEffect get() = layer.type == LayerType.BLUR_EFFECT || layer.type == LayerType.MOTION_BLUR
    }

    private class Run(
        sceneJson: String,
        val files: Map<String, ByteArray>,
        val sink: VizAssetSink,
        val dims: (ByteArray) -> Pair<Int, Int>?,
        val cw: Int,
        val ch: Int,
    ) {
        private val W = cw.toFloat()
        private val H = ch.toFloat()
        private val root: JsonObject = JsonParser.parseString(sceneJson).asJsonObject
        private val comps: List<JsonObject> = root.getAsJsonArray("compositions").map { it.asJsonObject }
        private val providers = ArrayList<JsonObject>()
        private val notes = LinkedHashSet<String>()
        private val assetPaths = HashMap<String, String>()
        private val instances = HashMap<Int, Int>()
        private val offCanvasCache = HashMap<Int, Boolean>()

        fun run(id: String, name: String, builtin: Boolean): VizResult {
            for (c in comps) for (el in c.getAsJsonArray("elements") ?: continue) {
                val o = el.asJsonObject
                if (o.str("objType") == "AudioProvider") providers.add(o)
            }
            val items = ArrayList<Item>()
            expand(0, rootGroup(), items, 0)
            // ছবির দিক থেকে কোনো কম্পোজিশন কোথাও বসানো না হলে (শুধু কম্পোজিশন ০ থাকে) কিছু করার নেই
            val layers = resolve(items)
            val total = comps.sumOf { it.getAsJsonArray("elements")?.size() ?: 0 }
            if (layers.isEmpty()) throw IllegalArgumentException("scene.json-এ আঁকার মতো কোনো element নেই")
            return VizResult(Template(id, name, cw, ch, builtin, layers), notes.toList(), total)
        }

        private fun rootGroup() = G(0.5f, 0.5f, 1f, 1f, 0f, WHITE, null, null, false, false, false, null, "")

        // -------------------------------------------------------------- জ্যামিতি
        private fun place(g: G, lx: Float, ly: Float): Pair<Float, Float> {
            val dx = (lx - 0.5f) * g.sx * W
            val dy = (ly - 0.5f) * g.sy * H
            val a = Math.toRadians(g.rot.toDouble())
            val c = cos(a).toFloat()
            val s = sin(a).toFloat()
            return (g.x + (dx * c - dy * s) / W) to (g.y + (dx * s + dy * c) / H)
        }

        /** ১.০-এর খুব কাছের মান (ছবির অনুপাত-গোলমাল) ঠিক ১.০ করে। */
        private fun snap(v: Float): Float = if (abs(v - 1f) < 0.002f) 1f else v

        private fun asset(name: String): String? {
            assetPaths[name]?.let { return it }
            val bytes = files[name] ?: files[name.trim()] ?: return null
            val safe = "viz_" + name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val p = sink.put(safe, bytes)
            assetPaths[name] = p
            return p
        }

        // -------------------------------------------------------------- বিস্তার
        private fun expand(ci: Int, g: G, out: MutableList<Item>, depth: Int) {
            if (ci !in comps.indices || depth > 8) { notes.add("কম্পোজিশন $ci খোলা যায়নি"); return }
            instances[ci] = (instances[ci] ?: 0) + 1
            val els = comps[ci].getAsJsonArray("elements") ?: return
            val tags = HashMap<String, Int>()
            for (el in els) { val t = el.asJsonObject.str("tag").trim(); if (t.isNotEmpty()) tags[t] = (tags[t] ?: 0) + 1 }
            val seen = HashMap<String, Int>()
            for ((idx, el) in els.withIndex()) {
                val e = el.asJsonObject
                val type = e.str("objType").ifEmpty { e.str("v") }
                val tag = e.str("tag").trim()
                val label = labelFor(e, tag, tags, seen, ci, idx, g)
                val elemId = g.path + "c${ci}e${idx}"
                val visible = e.num("visible", 1f) != 0f
                when (type) {
                    "AudioProvider" -> {}
                    "Image" -> image(e, ci, idx, elemId, label, visible, g, out, depth)
                    "Text" -> text(e, ci, elemId, label, visible, g, out)
                    "Bars" -> bars(e, ci, elemId, label, visible, g, out)
                    "Particles" -> particles(e, ci, elemId, label, visible, g, out)
                    "MotionBlurEffect" -> motionBlur(e, ci, elemId, label, visible, g, out, depth)
                    "BlurEffect" -> blur(e, ci, elemId, label, visible, g, out)
                    else -> notes.add("$type ($label) সমর্থিত নয় — বাদ")
                }
            }
        }

        private fun labelFor(
            e: JsonObject, tag: String, tags: Map<String, Int>, seen: MutableMap<String, Int>,
            ci: Int, idx: Int, g: G,
        ): String {
            val nm = e.str("_name").ifEmpty { e.str("objType") }
            val effectLabel = when (e.str("objType")) {
                "MotionBlurEffect" -> "মোশন ব্লার ইফেক্ট"
                "BlurEffect" -> "ব্লার / গ্লো ইফেক্ট"
                else -> null
            }
            var base = if (effectLabel != null) {
                if (tag.isNotEmpty()) "$effectLabel · $tag" else effectLabel
            } else if (tag.isNotEmpty()) {
                val f = FRIENDLY[tag.split(' ').first()]
                var s = if (f != null) "$f · $tag" else tag
                if ((tags[tag] ?: 0) > 1) {
                    val k = (seen[tag] ?: 0) + 1; seen[tag] = k; s += " #$k"
                }
                s
            } else "$nm · c$ci#${idx + 1}"
            if (g.helper) base = "[মাস্ক/সোর্স] $base"
            else if (g.dup) base = "[কপি] $base"
            return base
        }

        private fun blendProps(e: JsonObject, props: MutableMap<String, String>) {
            val b = blendKey(e.str("blendMode"))
            if (b.isNotEmpty()) props["blend"] = b
        }

        private fun add(out: MutableList<Item>, g: G, ci: Int, layer: Layer, maskComp: Int? = null, srcComp: Int? = null) {
            val l = if (g.hidden) layer.copy(visible = false) else layer
            out.add(Item(l, ci, g.identity, g.dup, g.helper, maskComp ?: g.maskComp, srcComp))
        }

        // -------------------------------------------------------------- ছবি / কম্পোজিশন-রেফারেন্স
        private fun image(e: JsonObject, ci: Int, idx: Int, elemId: String, label: String, visible: Boolean, g: G, out: MutableList<Item>, depth: Int) {
            val src = e.str("customImage")
            val (px, py) = e.pair("position", 0.5f, 0.5f)
            val (sx, sy) = e.pair("scale", 1f, 1f)
            val rot = e.num("rotation", 0f)
            val color = e.hslaColor("Color")
            val colorTo = e.hslaColor("ColorTo")
            val ownMask = refIndex(e.str("MaskImage"), "composition:")

            val target = refIndex(src, "composition:")
            if (target != null) {
                val (cx, cy) = place(g, px, py)
                val hasGrad = !colorTo.isWhite()
                val gf = if (hasGrad) g.mul * color else g.gradFrom
                val gt = if (hasGrad) g.mul * colorTo else g.gradTo
                val mc = ownMask ?: g.maskComp
                if (ownMask != null && g.maskComp != null && ownMask != g.maskComp) {
                    notes.add("$label: ভেতরের মাস্ক (c$ownMask) বাইরের মাস্কের (c${g.maskComp}) চেয়ে অগ্রাধিকার পেয়েছে")
                }
                val offMask = ownMask != null && maskIsOffCanvas(ownMask, depth)
                if (offMask) notes.add("$label: মাস্ক c$ownMask ক্যানভাসের বাইরে — টেমপ্লেটেও এটি দেখা যায় না, তাই লেয়ারগুলো লুকানো রাখা হয়েছে")
                val child = G(
                    cx, cy, g.sx * sx, g.sy * sy, g.rot + rot, g.mul * color, gf, gt,
                    dup = g.dup || (instances[target] ?: 0) > 0, hidden = g.hidden || !visible || offMask,
                    helper = g.helper, maskComp = mc, path = "$elemId/",
                )
                expand(target, child, out, depth + 1)
                return
            }

            val (cx, cy) = place(g, px, py)
            val tint = g.mul * color
            val props = LinkedHashMap<String, String>()
            blendProps(e, props)
            val opacity = tint.a.coerceIn(0f, 1f)
            val rotation = g.rot + rot

            if (src == "internalres:white") {
                props["shape"] = "rect"; props["fill"] = tint.hex6(); props["fillAlpha"] = "1"
                val l = LayerSpecs.newLayer(LayerType.SHAPE).copy(
                    id = elemId, name = label, visible = visible, x = cx, y = cy,
                    w = sx * g.sx, h = sy * g.sy, rotation = rotation, opacity = opacity, props = props,
                )
                add(out, g, ci, l, ownMask)
                return
            }
            if (src.startsWith("internalres:")) {
                notes.add("$label: অ্যাপ-অভ্যন্তরীণ ছবি \"${src.removePrefix("internalres:")}\" অ্যাপে নেই — নরম গোল আলো দিয়ে আনুমানিক")
                props["shape"] = "circle"; props["fill"] = tint.hex6(); props["fillAlpha"] = "0.5"
                val l = LayerSpecs.newLayer(LayerType.SHAPE).copy(
                    id = elemId, name = label, visible = visible, x = cx, y = cy,
                    w = sx * g.sx, h = sy * g.sy, rotation = rotation, opacity = opacity, props = props,
                )
                add(out, g, ci, l, ownMask)
                return
            }

            // স্থানীয় ফাইল (local:NAME) — নইলে (content://, অনুপস্থিত) প্লেসহোল্ডার
            val fileName = if (src.startsWith("local:")) src.removePrefix("local:") else ""
            val path = if (fileName.isNotEmpty()) asset(fileName) else null
            val bytes = if (fileName.isNotEmpty()) (files[fileName] ?: files[fileName.trim()]) else null
            if (path == null || bytes == null) {
                notes.add("$label: ছবি প্যাকেজে নেই (${if (src.isEmpty()) "খালি" else src.take(60)}) — ফাঁকা ছবি-লেয়ার রাখা হয়েছে, পরে ছবি দিন")
            } else props["src"] = path
            val ia = bytes?.let { dims(it) }?.let { it.first.toFloat() / it.second } ?: 0f

            val uniform = e.num("scaleIsUniform", 0f) != 0f
            val keepAspect = e.num("keepAspectRatio", 1f) != 0f
            val cropFit = e.num("keepAspectRatioAndCropToFit", 0f) != 0f
            val boxW = if (uniform) sx * H else sx * W
            val boxH = sy * H
            var lw = boxW
            var lh = boxH
            var fit = "crop"
            if (ia > 0f && keepAspect && !cropFit) {
                fit = "fit"
                if (ia > boxW / boxH) lh = boxW / ia else lw = boxH * ia
            }
            props["fit"] = fit
            if (e.str("Shape") == "Circle") props["clip"] = "circle"
            else if (e.str("Shape").let { it.isNotEmpty() && it != "None" }) notes.add("$label: আকৃতি \"${e.str("Shape")}\" সমর্থিত নয় (শুধু Circle)")
            if (e.num("colorKeyEnabled", 0f) != 0f) {
                val kc = e.intVal("colorKey")?.let { argbInt(it) } ?: Rgba(0f, 0f, 0f, 1f)
                props["keyOn"] = "true"; props["keyColor"] = kc.hex6(); props["keyTol"] = "0.06"
            }
            if (!tint.isWhite()) props["mul"] = tint.hex6()
            if (e.num("blurEnabled", 0f) != 0f) notes.add("$label: ছবির নিজস্ব ব্লার সমর্থিত নয়")
            val l = LayerSpecs.newLayer(LayerType.IMAGE).copy(
                id = elemId, name = label, visible = visible, x = cx, y = cy,
                w = snap(lw / W * g.sx), h = snap(lh / H * g.sy), rotation = rotation, opacity = opacity, props = props,
            )
            add(out, g, ci, l, ownMask)
        }

        // -------------------------------------------------------------- টেক্সট
        private fun text(e: JsonObject, ci: Int, elemId: String, label: String, visible: Boolean, g: G, out: MutableList<Item>) {
            val (px, py) = e.pair("position", 0.5f, 0.5f)
            val (cx, cy) = place(g, px, py)
            val raw = e.str("text")
            val fontSize = e.num("fontSize", 24f)
            val size = fontSize * TEXT_SIZE_PER_FONT * g.sy
            val base = e.intVal("color")?.let { argbInt(it) } ?: WHITE
            val col = Rgba(base.r * g.mul.r, base.g * g.mul.g, base.b * g.mul.b, base.a * g.mul.a)
            val bold = e.str("typeFace") == "internal_0"
            val props = LinkedHashMap<String, String>()
            blendProps(e, props)
            props["color"] = col.hex8(); props["size"] = size.toString(); props["bold"] = bold.toString(); props["align"] = "center"
            val token = Regex("^\\{(\\w+)\\}$").find(raw.trim())?.groupValues?.get(1)
            val mode = when (token) {
                "TimeCurrent", "TimeElapsed" -> "elapsed"
                "TimeTotal", "TimeDuration" -> "total"
                "TimeLeft", "TimeRemaining" -> "remaining"
                else -> null
            }
            val type: LayerType
            if (mode != null) {
                type = LayerType.TIME_TEXT; props["mode"] = mode
            } else {
                type = LayerType.TEXT; props["text"] = raw
                if (raw.contains('{')) notes.add("$label: \"$raw\" — টেমপ্লেট-ভেরিয়েবল অ্যাপে আলাদা করে নেই, লেখা হিসেবেই রাখা হয়েছে")
            }
            val w = max(0.07f, raw.length.coerceAtLeast(6) * size * 0.62f * H / W)
            val l = LayerSpecs.newLayer(type).copy(
                id = elemId, name = label, visible = visible, x = cx, y = cy, w = w, h = size * 1.7f,
                rotation = g.rot + e.num("rotation", 0f), opacity = 1f, props = props,
            )
            add(out, g, ci, l)
        }

        // -------------------------------------------------------------- বার
        private fun bars(e: JsonObject, ci: Int, elemId: String, label: String, visible: Boolean, g: G, out: MutableList<Item>) {
            val (px, py) = e.pair("position", 0.5f, 0.5f)
            val (sx, sy) = e.pair("scale", 1f, 1f)
            val (cx, cy) = place(g, px, py)
            val c1 = g.gradFrom ?: g.mul
            val c2 = g.gradTo ?: g.mul
            val pIdx = e.intVal("audioProviderIndex") ?: 0
            val prov = providers.getOrNull(pIdx)
            val count = (
                if (prov == null) 64
                else if (prov.str("sampleProvider") == "Waveform") 1 shl (prov.intVal("sampleOutCountPower") ?: 6)
                else prov.intVal("sampleOutCount") ?: 64
                ).coerceIn(8, 256)
            val heightScale = e.num("heightScale", 1f)
            val props = LinkedHashMap<String, String>()
            blendProps(e, props)
            props["c1"] = c1.hex6(); props["c2"] = c2.hex6()
            props["count"] = count.toString(); props["barWidth"] = "0.6"; props["gain"] = "1"
            props["round"] = e.str("Segment1").contains("Round").toString()
            props["flip"] = (e.num("flipInput", 0f) != 0f).toString()
            val shape = e.str("ShapePath")
            if (shape.isNotEmpty() && shape != "HorizontalLine") notes.add("$label: বারের পথ \"$shape\" অ্যাপে সোজা লাইন হিসেবে আঁকা হয়")
            val l = LayerSpecs.newLayer(LayerType.SPECTRUM_BARS).copy(
                id = elemId, name = label, visible = visible, x = cx, y = cy,
                w = sx * g.sx, h = BARS_HEIGHT_K * heightScale * sy * g.sy,
                rotation = g.rot + e.num("rotation", 0f), opacity = (c1.a * c2.a).coerceIn(0f, 1f), props = props,
            )
            add(out, g, ci, l)
        }

        // -------------------------------------------------------------- পার্টিকেল (আনুমানিক)
        private fun particles(e: JsonObject, ci: Int, elemId: String, label: String, visible: Boolean, g: G, out: MutableList<Item>) {
            val col = e.intVal("color")?.let { argbInt(it) } ?: WHITE
            val props = LinkedHashMap<String, String>()
            blendProps(e, props)
            props["shape"] = "dot"; props["color"] = (col * g.mul).hex6()
            props["count"] = (e.intVal("CountLimit") ?: 40).coerceIn(1, 120).toString()
            props["size"] = "0.012"; props["speed"] = "0.15"
            notes.add("$label: পার্টিকেলের বিস্তারিত সেটিং অ্যাপের পার্টিকেলে আনুমানিক")
            val l = LayerSpecs.newLayer(LayerType.PARTICLES).copy(
                id = elemId, name = label, visible = visible, props = props,
            )
            add(out, g, ci, l)
        }

        // -------------------------------------------------------------- ইফেক্ট
        private fun motionBlur(e: JsonObject, ci: Int, elemId: String, label: String, visible: Boolean, g: G, out: MutableList<Item>, depth: Int) {
            // এই ইফেক্ট TargetImage কম্পোজিশনকেই আঁকে — তাই আগে সেটির লেয়ার, তারপর ইফেক্ট
            val target = refIndex(e.str("TargetImage"), "composition:")
            if (target != null) {
                val child = G(
                    0.5f, 0.5f, 1f, 1f, 0f, g.mul, g.gradFrom, g.gradTo,
                    dup = g.dup || (instances[target] ?: 0) > 0, hidden = g.hidden, helper = g.helper,
                    maskComp = g.maskComp, path = "$elemId/",
                )
                expand(target, child, out, depth + 1)
            }
            val amt = e.str("blurAmountMultiplier").trim().split(Regex("\\s+"))
            val src = when (amt.firstOrNull()?.lowercase()) {
                "volume", "level" -> "LEVEL"
                "bass" -> "BASS"
                "mid" -> "MID"
                "treble" -> "TREBLE"
                else -> "BEAT"
            }
            if (amt.firstOrNull().equals("Constant", true)) notes.add("$label: ধ্রুব মোশন-ব্লার — অ্যাপে বিট-নির্ভর")
            val props = linkedMapOf("source" to src, "dir" to "zoom", "amount" to "0.8", "samples" to "6")
            val l = LayerSpecs.newLayer(LayerType.MOTION_BLUR).copy(
                id = elemId, name = label, visible = visible, props = props,
                opacity = (e.intVal("color")?.let { argbInt(it).a } ?: 1f).coerceIn(0f, 1f),
            )
            add(out, g, ci, l)
        }

        private fun blur(e: JsonObject, ci: Int, elemId: String, label: String, visible: Boolean, g: G, out: MutableList<Item>) {
            val srcComp = e.intVal("sourceCompositionIndex")?.takeIf { it in comps.indices }
            val radius = (e.num("blurRadius", 2f) * 4f).coerceIn(1f, 30f)
            val tintInt = e.intVal("1layerColor") ?: e.intVal("color")
            val tint = tintInt?.let { argbInt(it) } ?: WHITE
            val props = LinkedHashMap<String, String>()
            props["mode"] = if (e.str("blendModeContent") == "Add" || e.str("blendMode") == "Add") "add" else "normal"
            props["area"] = if (srcComp != null) "full" else "edges"
            props["radius"] = radius.toString(); props["strength"] = "1"; props["tint"] = tint.hex6()
            val l = LayerSpecs.newLayer(LayerType.BLUR_EFFECT).copy(
                id = elemId, name = label, visible = visible, props = props,
            )
            add(out, g, ci, l, maskComp = null, srcComp = srcComp)
        }

        // -------------------------------------------------------------- মাস্ক ক্যানভাসের বাইরে কি না
        private fun maskIsOffCanvas(comp: Int, depth: Int): Boolean = offCanvasCache.getOrPut(comp) {
            val tmp = ArrayList<Item>()
            val before = HashMap(instances)
            val g = G(0.5f, 0.5f, 1f, 1f, 0f, WHITE, null, null, false, true, true, null, "probe$comp/")
            val savedNotes = LinkedHashSet(notes)
            expand(comp, g, tmp, depth + 1)
            instances.clear(); instances.putAll(before)
            notes.clear(); notes.addAll(savedNotes)
            val shapes = tmp.filter { !it.isEffect }
            shapes.isNotEmpty() && shapes.all {
                val l = it.layer
                abs(l.rotation) < 1e-3f &&
                    (l.x + l.w / 2f <= 0f || l.x - l.w / 2f >= 1f || l.y + l.h / 2f <= 0f || l.y - l.h / 2f >= 1f)
            }
        }

        // -------------------------------------------------------------- মাস্ক / সোর্স আইডি ঠিক করা
        private fun resolve(items: List<Item>): List<Layer> {
            val out = ArrayList<Layer>()
            val cache = HashMap<Int, List<String>>()

            fun idsFor(comp: Int): List<String> {
                cache[comp]?.let { return it }
                // প্রথমে: ওই কম্পোজিশনের ইতিমধ্যে দৃশ্যমান, স্বাভাবিক-অবস্থানের কপি (যেমন ভয়েস-কার্ড) — সেটিই মাস্ক
                val vis = items.filter { it.comp == comp && it.identity && !it.dup && !it.helper && !it.isEffect && it.layer.visible }
                if (vis.isNotEmpty()) return vis.map { it.layer.id }.also { cache[comp] = it }
                // নইলে: লুকানো সহায়ক লেয়ার
                val tmp = ArrayList<Item>()
                val g = G(0.5f, 0.5f, 1f, 1f, 0f, WHITE, null, null, false, true, true, null, "h$comp/")
                val saved = HashMap(instances)
                expand(comp, g, tmp, 1)
                instances.clear(); instances.putAll(saved)
                out.addAll(tmp.map { it.layer })
                return tmp.filter { !it.isEffect }.map { it.layer.id }.also { cache[comp] = it }
            }

            for (it in items) {
                var l = it.layer
                val extra = LinkedHashMap<String, String>()
                it.maskComp?.let { m -> idsFor(m).filter { id -> id != l.id }.takeIf { ids -> ids.isNotEmpty() }?.let { ids -> extra["mask"] = ids.joinToString(",") } }
                it.srcComp?.let { s -> idsFor(s).takeIf { ids -> ids.isNotEmpty() }?.let { ids -> extra["sources"] = ids.joinToString(",") } }
                if (extra.isNotEmpty()) l = l.copy(props = l.props + extra)
                out.add(l)
            }
            return out
        }
    }
}
