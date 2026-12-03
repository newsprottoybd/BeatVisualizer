package com.beatviz.app.render

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.beatviz.app.audio.FrameData
import com.beatviz.app.model.AudioSource
import com.beatviz.app.model.AnimType
import com.beatviz.app.model.BorderAnimType
import com.beatviz.app.model.FxAnim
import com.beatviz.app.model.InnerAnimType
import com.beatviz.app.model.Layer
import com.beatviz.app.model.LayerType
import com.beatviz.app.model.Target
import com.beatviz.app.model.Template
import com.beatviz.app.model.b
import com.beatviz.app.model.f
import com.beatviz.app.model.s
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import androidx.compose.ui.graphics.Paint as ComposePaint

fun parseColor(s: String, fallback: Color = Color.White): Color =
    try { Color(android.graphics.Color.parseColor(s)) } catch (_: Exception) { fallback }

private fun Layer.color(key: String, alpha: Float = 1f): Color {
    val c = parseColor(s(key))
    return c.copy(alpha = (c.alpha * alpha).coerceIn(0f, 1f))
}

fun fmtTime(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(t / 60, t % 60)
}

/**
 * পুরো টেমপ্লেট আঁকে। লেয়ার তালিকার প্রথমটি সবার নিচে, শেষটি সবার ওপরে।
 * সিলেকশন বক্স/হ্যান্ডেল/গাইড আঁকে [drawGizmo] (Gizmo.kt) — আলাদাভাবে, যাতে এক্সপোর্টে না আসে।
 */
fun DrawScope.drawTemplate(t: Template, f: FrameData, images: ImageCache) =
    drawLayers(t, t.layers.size, f, images, 0)

/**
 * [end]-এর আগের লেয়ারগুলো (০ থেকে end-1) নিচ থেকে ওপরে আঁকে।
 * - মাস্ক: লেয়ারের "mask" প্রপার্টিতে অন্য লেয়ারের আইডি থাকলে সেই লেয়ারের আকৃতি দিয়ে কেটে আঁকা হয়।
 * - ইফেক্ট লেয়ার (ব্লার/গ্লো, মোশন ব্লার): তালিকায় তার নিচের সবকিছুর ওপর কাজ করে।
 * [depth] = ইফেক্টের ভেতরের অফস্ক্রিন আঁকার গভীরতা (সর্বোচ্চ ২)।
 */
private fun DrawScope.drawLayers(
    t: Template, end: Int, f: FrameData, images: ImageCache, depth: Int,
    only: Set<String>? = null,
) {
    for (i in 0 until end) {
        val layer = t.layers[i]
        // only != null (ব্লার ইফেক্টের "সোর্স লেয়ার"): শুধু ওই লেয়ারগুলো, লুকানো থাকলেও আঁকা হয়
        if (only != null) { if (layer.id !in only) continue } else if (!layer.visible) continue
        if (layer.type == LayerType.BLUR_EFFECT || layer.type == LayerType.MOTION_BLUR) {
            drawEffect(t, i, f, images, depth)
            continue
        }
        val masks = maskLayers(t, layer)
        withBlend(layer.s("blend")) {
            if (masks.isEmpty()) {
                drawOneLayer(layer, f, images)
            } else {
                val canvas = drawContext.canvas
                val bounds = Rect(0f, 0f, size.width, size.height)
                canvas.saveLayer(bounds, ComposePaint())
                drawOneLayer(layer, f, images)
                canvas.saveLayer(
                    bounds,
                    ComposePaint().apply { blendMode = if (layer.b("maskInvert")) BlendMode.DstOut else BlendMode.DstIn },
                )
                // মাস্ক-লেয়ার লুকানো থাকলেও মাস্ক হিসেবে কাজ করে; একাধিক মাস্ক-লেয়ার = সবার মিলিত আকৃতি
                for (m in masks) drawOneLayer(m, f, images)
                canvas.restore()
                canvas.restore()
            }
        }
    }
}

/** "mask" প্রপার্টি = এক বা একাধিক লেয়ার-আইডি (কমা দিয়ে আলাদা)। */
private fun maskLayers(t: Template, layer: Layer): List<Layer> {
    val ids = layer.s("mask")
    if (ids.isEmpty()) return emptyList()
    return ids.split(',').mapNotNull { id -> t.layers.firstOrNull { it.id == id && it.id != layer.id } }
}

/** মিশ্রণ মোড ("blend"): add = যোগ (Add/AddAlpha), screen = স্ক্রিন; নইলে স্বাভাবিক। */
private fun DrawScope.withBlend(blend: String, block: DrawScope.() -> Unit) {
    val mode = when (blend) {
        "add" -> BlendMode.Plus
        "screen" -> BlendMode.Screen
        "multiply" -> BlendMode.Multiply
        "overlay" -> BlendMode.Overlay
        "softlight" -> BlendMode.Softlight
        "hardlight" -> BlendMode.Hardlight
        "lighten" -> BlendMode.Lighten
        "darken" -> BlendMode.Darken
        "dodge" -> BlendMode.ColorDodge
        "burn" -> BlendMode.ColorBurn
        "difference" -> BlendMode.Difference
        "exclusion" -> BlendMode.Exclusion
        else -> null
    }
    if (mode == null) {
        block()
        return
    }
    val canvas = drawContext.canvas
    canvas.saveLayer(Rect(0f, 0f, size.width, size.height), ComposePaint().apply { blendMode = mode })
    block()
    canvas.restore()
}

/** একটি লেয়ার: অডিও-রিঅ্যাকশন + অ্যানিমেশন প্রয়োগ করে নিজের জায়গায় আঁকে (দৃশ্যমানতা এখানে দেখা হয় না)। */
private fun DrawScope.drawOneLayer(layer: Layer, f: FrameData, images: ImageCache) {
    val W = size.width
    val H = size.height
    val tt = f.timeMs / 1000f
    var sc = 1f
    var rot = layer.rotation
    var op = layer.opacity
    var ox = 0f
    var oy = 0f
    for (r in layer.reactions) {
        val v = r.source.value(f) * r.amount
        when (r.target) {
            Target.SCALE -> sc += v
            Target.ROTATION -> rot += v
            Target.OPACITY -> op += v
            Target.OFFSET_X -> ox += v * W
            Target.OFFSET_Y -> oy += v * H
        }
    }
    // টাইম-ভিত্তিক অ্যানিমেশন (গানের তাল ছাড়াই)
    val a = layer.anim
    if (a.type != AnimType.NONE) {
        val ph = 2f * PI.toFloat() * a.speed * tt
        // গানের তালে তীব্রতা বাড়ে (boost = ০ হলে আগের মতোই)
        val sg = if (a.boost > 0f) audioSig((a.source as AudioSource?)?.name ?: "BEAT", f) * a.boost else 0f
        val am = a.amount + sg
        when (a.type) {
            AnimType.PULSE -> sc += am * 0.3f * sin(ph)
            AnimType.SPIN -> rot += 360f * a.speed * tt + sg * 40f
            AnimType.FLOAT -> oy += am * 0.05f * H * sin(ph)
            AnimType.SWAY -> ox += am * 0.05f * W * sin(ph)
            AnimType.WOBBLE -> rot += am * 30f * sin(ph)
            AnimType.BLINK -> op *= 1f - am * (0.5f - 0.5f * cos(ph))
            AnimType.BOUNCE -> oy -= am * 0.08f * H * abs(sin(ph / 2f))
            AnimType.ORBIT -> {
                ox += am * 0.06f * W * cos(ph)
                oy += am * 0.06f * H * sin(ph)
            }
            AnimType.NONE -> {}
        }
    }
    op = op.coerceIn(0f, 1f)
    sc = max(0f, sc)
    if (op <= 0.003f) return
    val lw = layer.w * W
    val lh = layer.h * H
    withTransform({
        translate(layer.x * W + ox, layer.y * H + oy)
        rotate(rot, Offset.Zero)
        scale(sc, sc, Offset.Zero)
    }) {
        drawLayer(layer, lw, lh, op, f, images)
    }
}

// ---------------------------------------------------------------- ইফেক্ট লেয়ার
/** অফস্ক্রিন বাফার — প্রতি ফ্রেমে নতুন বিটম্যাপ না বানিয়ে (depth, মাপ) অনুযায়ী পুনর্ব্যবহার। */
private object FxPool {
    // থ্রেড-প্রতি আলাদা (এক্সপোর্ট ব্যাকগ্রাউন্ডে চলে, UI মূল থ্রেডে আঁকে)
    private val maps = ThreadLocal.withInitial { HashMap<String, ImageBitmap>() }
    fun get(slot: Int, w: Int, h: Int): ImageBitmap {
        val map = maps.get()!!
        if (map.size > 8) map.clear()
        return map.getOrPut("$slot:$w:$h") { ImageBitmap(w, h) }
    }
}

/** [end]-এর আগের সব লেয়ার [k] গুণ ছোট মাপে অফস্ক্রিন বিটম্যাপে এঁকে ফেরত দেয়। */
private fun DrawScope.captureLayers(
    t: Template, end: Int, f: FrameData, images: ImageCache, depth: Int, k: Float,
    only: Set<String>? = null,
): ImageBitmap? {
    if (depth >= 2) return null
    val w = (size.width * k).toInt().coerceAtLeast(2)
    val h = (size.height * k).toInt().coerceAtLeast(2)
    val bmp = FxPool.get(depth, w, h)
    val canvas = Canvas(bmp)
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), ComposePaint().apply { blendMode = BlendMode.Clear })
    CanvasDrawScope().draw(this, layoutDirection, canvas, Size(w.toFloat(), h.toFloat())) {
        drawLayers(t, end, f, images, depth + 1, only)
    }
    return bmp
}

private fun DrawScope.drawEffect(t: Template, i: Int, f: FrameData, images: ImageCache, depth: Int) {
    val l = t.layers[i]
    val W = size.width
    val H = size.height
    var op = l.opacity
    for (r in l.reactions) if (r.target == Target.OPACITY) op += r.source.value(f) * r.amount
    op = op.coerceIn(0f, 1f)
    if (op <= 0.003f || i == 0) return
    val dst = IntSize(W.toInt(), H.toInt())
    when (l.type) {
        LayerType.BLUR_EFFECT -> {
            // ছোট মাপে এঁকে বড় করে বসালে নরম ব্লার পাওয়া যায়; মাত্রা বাড়লে বাফার আরও ছোট হয়
            val k = (1f / (2f + l.f("radius") * 2f)).coerceIn(0.02f, 0.5f)
            // "sources" থাকলে নিচের সব লেয়ার নয়, শুধু ওই সোর্স লেয়ারগুলো ব্লার হয় (Avee-র "সোর্স কম্পোজিশন")
            val only = l.s("sources").takeIf { it.isNotEmpty() }?.split(',')?.toSet()
            val src = captureLayers(t, if (only != null) t.layers.size else i, f, images, depth, k, only) ?: return
            val a = (l.f("strength") * op).coerceIn(0f, 1f)
            val blend = if (l.s("mode") == "add") BlendMode.Plus else BlendMode.SrcOver
            val tintC = parseColor(l.s("tint"), Color.White)
            val cf = if (tintC == Color.White) null else ColorFilter.tint(tintC, BlendMode.Modulate)
            if (l.s("area") == "edges") {
                val canvas = drawContext.canvas
                canvas.saveLayer(Rect(0f, 0f, W, H), ComposePaint().apply { blendMode = blend })
                drawImage(src, dstSize = dst, alpha = a, colorFilter = cf, filterQuality = FilterQuality.High)
                val e = l.f("edgeSize").coerceIn(0.02f, 0.49f)
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.White, e to Color.Transparent,
                        (1f - e) to Color.Transparent, 1f to Color.White,
                        startY = 0f, endY = H,
                    ),
                    blendMode = BlendMode.DstIn,
                )
                canvas.restore()
            } else {
                drawImage(src, dstSize = dst, alpha = a, colorFilter = cf, filterQuality = FilterQuality.High, blendMode = blend)
            }
        }
        LayerType.MOTION_BLUR -> {
            val source = AudioSource.entries.firstOrNull { it.name == l.s("source") } ?: AudioSource.BEAT
            val k = (source.value(f) * l.f("amount")).coerceIn(0f, 2f)
            if (k < 0.004f) return
            val buf = captureLayers(t, i, f, images, depth, 0.5f) ?: return
            val n = l.f("samples").toInt().coerceIn(2, 10)
            val dir = l.s("dir")
            for (j in 1..n) {
                val u = j / n.toFloat()
                val sign = if (j % 2 == 0) 1f else -1f
                val alpha = (op * 0.4f * (1.2f - u)).coerceIn(0f, 1f)
                withTransform({
                    when (dir) {
                        "horizontal" -> translate(sign * k * 0.04f * W * u, 0f)
                        "vertical" -> translate(0f, sign * k * 0.04f * H * u)
                        else -> {
                            val z = 1f + k * 0.08f * u
                            scale(z, z, Offset(W / 2f, H / 2f))
                        }
                    }
                }) {
                    drawImage(buf, dstSize = dst, alpha = alpha, filterQuality = FilterQuality.Low)
                }
            }
        }
        else -> {}
    }
}

/**
 * লেয়ার তালিকার প্রিভিউ থাম্বনেইল: লেয়ারটি একা, নিজের বাউন্ডিং বক্স থাম্বনেইলে ফিট করে আঁকা হয়।
 * [canvasAspect] = টেমপ্লেটের প্রস্থ/উচ্চতা, যাতে লেয়ার ক্যানভাসে যেমন দেখায় ঠিক তেমন দেখায়।
 */
fun DrawScope.drawLayerPreview(l: Layer, canvasAspect: Float, f: FrameData, images: ImageCache) {
    val refH = 1000f
    val refW = refH * canvasAspect
    val lw = max(l.w * refW, 1f)
    val lh = max(l.h * refH, 1f)
    val tw = size.width
    val th = size.height
    val k = min(tw / lw, th / lh) * 0.92f
    clipRect(0f, 0f, tw, th) {
        // লেয়ার-আঁকার কোড size থেকে টেক্সট/কণার মাপ নেয়, তাই রেফারেন্স ক্যানভাসের মাপ বসিয়ে নিই
        val saved = drawContext.size
        drawContext.size = Size(refW, refH)
        withTransform({
            translate(tw / 2f, th / 2f)
            scale(k, k, Offset.Zero)
        }) {
            drawLayer(l, lw, lh, 1f, f, images)
        }
        drawContext.size = saved
    }
}

/**
 * লেয়ার আঁকার প্রবেশদ্বার: "rgb"/"rgbBase" প্রপার্টি (RGB স্প্লিট) চালু থাকলে [drawRgbSplit], নইলে সরাসরি [drawLayerBody]।
 * canvas, লাইব্রেরি থাম্বনেইল ও MP4 এক্সপোর্ট — সবখানে এই একই পথ, তাই ফল হুবহু এক।
 */
private fun DrawScope.drawLayer(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData, images: ImageCache) {
    if (l.f("rgb") > 0f || l.f("rgbBase") > 0f) drawRgbSplit(l, lw, lh, op, f, images)
    else drawLayerBody(l, lw, lh, op, f, images)
}

/**
 * RGB স্প্লিট: লেয়ারটি তিনবার আঁকা হয় — লাল চ্যানেল একদিকে, নীল উল্টো দিকে, সবুজ মাঝে — তারপর যোগ করে মেলানো হয়।
 * ফাঁক = rgbBase + rgb × (বেছে নেওয়া সাউন্ড; ডিফল্ট বিট), ক্যানভাসের ছোট দিকের অনুপাতে। বিটের সময় দিকটাও এলোমেলো কাঁপে
 * (rgbShake)। কাঁপুনি পুরোটাই timeMs-এর ফাংশন, তাই সিক করলে বা MP4 এক্সপোর্টেও হুবহু একই দেখায়।
 */
private fun DrawScope.drawRgbSplit(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData, images: ImageCache) {
    val source = AudioSource.entries.firstOrNull { it.name == l.s("rgbSource") } ?: AudioSource.BEAT
    val dist = (l.f("rgbBase") + l.f("rgb") * source.value(f)) * min(size.width, size.height)
    if (dist < 0.25f) {
        drawLayerBody(l, lw, lh, op, f, images)
        return
    }
    val tick = (f.timeMs / 45L).toInt()
    val deg = l.f("rgbAngle") + (hash(tick, 91) - 0.5f) * 360f * l.f("rgbShake") * source.value(f).coerceIn(0f, 1f)
    val a = Math.toRadians(deg.toDouble())
    val dx = (cos(a) * dist).toFloat()
    val dy = (sin(a) * dist).toFloat()
    val pad = dist * 2f + l.f("glow") + max(lw, lh) * 0.25f
    val bounds = Rect(-lw / 2f - pad, -lh / 2f - pad, lw / 2f + pad, lh / 2f + pad)
    val canvas = drawContext.canvas
    // বাইরের স্তর: তিন চ্যানেল আলাদা স্তরে জমে, শেষে একবারে নিচের ছবির ওপর বসে (ব্যাকগ্রাউন্ড উজ্জ্বল হয়ে যায় না)
    canvas.saveLayer(bounds, ComposePaint())
    val channels = listOf(Color(0xFFFF0000) to 1f, Color(0xFF00FF00) to 0f, Color(0xFF0000FF) to -1f)
    for ((tint, k) in channels) {
        canvas.saveLayer(
            bounds,
            ComposePaint().apply {
                blendMode = BlendMode.Plus
                colorFilter = ColorFilter.tint(tint, BlendMode.Modulate)
            },
        )
        withTransform({ translate(dx * k, dy * k) }) { drawLayerBody(l, lw, lh, op, f, images) }
        canvas.restore()
    }
    canvas.restore()
}

private fun DrawScope.drawLayerBody(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData, images: ImageCache) {
    when (l.type) {
        LayerType.IMAGE -> drawImageLayer(l, lw, lh, op, f, images)
        LayerType.SHAPE -> drawShape(l, lw, lh, op, f)
        LayerType.TEXT -> drawLayerText(l.s("text"), l, lw, lh, op)
        LayerType.TIME_TEXT -> {
            val txt = when (l.s("mode")) {
                "remaining" -> "-" + fmtTime(f.durationMs - f.timeMs)
                "remainingPlain" -> fmtTime(f.durationMs - f.timeMs)
                "total" -> fmtTime(f.durationMs)
                else -> fmtTime(f.timeMs)
            }
            drawLayerText(txt, l, lw, lh, op)
        }
        LayerType.PROGRESS_BAR -> drawProgress(l, lw, lh, op, f)
        LayerType.WAVE_BARS -> drawWaveBars(l, lw, lh, op, f)
        LayerType.WAVE_LINE -> drawWaveLine(l, lw, lh, op, f)
        LayerType.SPECTRUM_BARS -> drawSpectrumBars(l, lw, lh, op, f)
        LayerType.CIRCLE_SPECTRUM -> drawCircleSpectrum(l, lw, lh, op, f)
        LayerType.VISUALIZER -> drawVisualizer(l, lw, lh, op, f)
        LayerType.SPINNING_IMAGE -> drawSpinningLogo(l, lw, lh, op, f, images)
        LayerType.PARTICLES -> drawParticles(l, lw, lh, op, f)
        LayerType.DOT_VIZ -> drawDotViz(l, lw, lh, op, f)
        LayerType.RIPPLE_VIZ -> drawRipple(l, lw, lh, op, f)
        LayerType.DOT_GRID -> drawDotGrid(l, lw, lh, op, f)
        LayerType.BEAT_FLASH -> drawBeatFlash(l, lw, lh, op, f)
        LayerType.SCAN_DASH -> drawScanDash(l, lw, lh, op, f)
        LayerType.GLOW_EDGES -> drawGlowEdges(l, lw, lh, op, f)
        LayerType.LIGHT_STREAKS -> drawStreaks(l, lw, lh, op, f)
        // ইফেক্ট লেয়ার আসল আঁকায় drawEffect দিয়ে চলে; এখানে শুধু থাম্বনেইল/সিলেকশনের জন্য ডটেড বক্স
        LayerType.BLUR_EFFECT, LayerType.MOTION_BLUR -> drawRect(
            Color(0x88FFFFFF), Offset(-lw / 2, -lh / 2), Size(lw, lh),
            style = Stroke(2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
        )
    }
}

// ---------------------------------------------------------------- IMAGE
private fun imageFor(l: Layer, images: ImageCache): ImageBitmap? {
    val src = l.s("src")
    return when {
        src.isEmpty() -> null
        l.b("keyOn") -> images.getKeyed(src, parseColor(l.s("keyColor"), Color.Black).toArgb(), l.f("keyTol"))
        else -> images.get(src)
    }
}

private fun DrawScope.drawImageLayer(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData, images: ImageCache) {
    val circle = l.s("clip") == "circle"
    val rect = Rect(-lw / 2f, -lh / 2f, lw / 2f, lh / 2f)
    val path = Path().apply { if (circle) addOval(rect) else addRect(rect) }
    val tt = f.timeMs / 1000f
    // ভেতরের জুম/সরণ অ্যানিমেশন: শুধু ছবির কনটেন্ট নড়ে, ফ্রেম (বর্ডার) স্থির থাকে
    var zs = 1f
    var zx = 0f
    var zy = 0f
    for (a in l.innerAnims) {
        val ph = 2f * PI.toFloat() * a.speed * tt
        val am = fxAmount(a, f)
        when (innerType(a)) {
            InnerAnimType.ZOOM -> zs *= 1f + am * 0.3f * (0.5f - 0.5f * cos(ph))
            InnerAnimType.PAN -> { zs *= 1f + am * 0.2f; zx += am * 0.08f * lw * sin(ph); zy += am * 0.04f * lh * cos(ph) }
            else -> {}
        }
    }
    fun body() {
        if (zs == 1f && zx == 0f && zy == 0f) drawImageBody(l, lw, lh, op, images)
        else withTransform({ translate(zx, zy); scale(zs, zs, Offset.Zero) }) { drawImageBody(l, lw, lh, op, images) }
    }
    fun content() {
        if (l.innerAnims.isEmpty()) body()
        else withAnimLayer(lw, lh) {
            body()
            // ছবির দৃশ্যমান (অস্বচ্ছ) পিক্সেলের ওপরেই ভেতরের অ্যানিমেশন বসে; স্বচ্ছ অংশ ফাঁকাই থাকে
            drawInnerAnims(l.innerAnims, lw, lh, op, f)
        }
    }
    if (circle || l.innerAnims.isNotEmpty()) clipPath(path) { content() } else content()

    val sw = l.f("strokeWidth")
    if (sw > 0f || l.borderAnims.isNotEmpty()) {
        val paths = imageBorderPaths(l, lw, lh, images) ?: listOf(path)
        if (sw > 0f) for (p in paths) drawPath(p, l.color("stroke", op), style = Stroke(sw, join = StrokeJoin.Round))
        if (l.borderAnims.isNotEmpty()) drawBorderAnims(paths, l.borderAnims, op, f)
    }
}

/** ছবির দৃশ্যমান অংশের সীমানা (স্বচ্ছ অংশ বাদ)। পুরো ছবি দৃশ্যমান বা এখনো লোড না হলে null (তখন আয়ত/বৃত্ত)। */
private fun imageBorderPaths(l: Layer, lw: Float, lh: Float, images: ImageCache): List<Path>? {
    val img = imageFor(l, images) ?: return null
    val id = if (l.b("keyOn")) "${l.s("src")}|key|${l.s("keyColor")}|${l.s("keyTol")}" else l.s("src")
    val loops = MaskOutline.get(id, img, lw / lh, l.s("fit") == "fit", l.s("mirror") == "h", l.s("clip") == "circle")
    if (loops.isEmpty()) return null
    return loops.map { a ->
        Path().apply {
            for (i in 0 until a.size / 2) {
                val x = (a[2 * i] - 0.5f) * lw
                val y = (a[2 * i + 1] - 0.5f) * lh
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
    }
}

private fun DrawScope.drawImageBody(l: Layer, lw: Float, lh: Float, op: Float, images: ImageCache) {
    val src = l.s("src")
    val img = when {
        src.isEmpty() -> null
        l.b("keyOn") -> images.getKeyed(src, parseColor(l.s("keyColor"), Color.Black).toArgb(), l.f("keyTol"))
        else -> images.get(src)
    }
    val tl = Offset(-lw / 2, -lh / 2)
    if (img == null) {
        drawRect(
            Brush.verticalGradient(listOf(l.color("c1", op), l.color("c2", op)), startY = -lh / 2, endY = lh / 2),
            tl, Size(lw, lh),
        )
    } else {
        val ia = img.width.toFloat() / img.height
        val la = lw / lh
        var sx = 0; var sy = 0; var sw = img.width; var sh = img.height
        var dx = tl.x; var dy = tl.y; var dw = lw; var dh = lh
        if (l.s("fit") == "fit") {
            if (ia > la) { dh = lw / ia; dy = -dh / 2 } else { dw = lh * ia; dx = -dw / 2 }
        } else {
            if (ia > la) { sw = (img.height * la).toInt(); sx = (img.width - sw) / 2 }
            else { sh = (img.width / la).toInt(); sy = (img.height - sh) / 2 }
        }
        // "mul": ছবির প্রতিটি পিক্সেলকে এই রঙে গুণ (Avee-র Color টিন্ট); সাদা = অপরিবর্তিত
        val mulC = parseColor(l.s("mul"), Color.White)
        val cf = if (mulC == Color.White) null else ColorFilter.tint(mulC, BlendMode.Modulate)
        fun blit() = drawImage(
            img, IntOffset(sx, sy), IntSize(sw, sh),
            IntOffset(dx.toInt(), dy.toInt()), IntSize(dw.toInt(), dh.toInt()), alpha = op, colorFilter = cf,
        )
        clipRect(-lw / 2, -lh / 2, lw / 2, lh / 2) {
            if (l.s("mirror") == "h") {
                clipRect(-lw / 2, -lh / 2, 0f, lh / 2) { blit() }
                clipRect(0f, -lh / 2, lw / 2, lh / 2) {
                    withTransform({ scale(-1f, 1f, Offset.Zero) }) { blit() }
                }
            } else blit()
        }
    }
    val ta = l.f("tintAlpha")
    if (ta > 0f) drawRect(l.color("tint", ta * op), tl, Size(lw, lh))
}

// ---------------------------------------------------------------- SHAPE
/** কেন্দ্র (0,0) ধরে w×h বক্সে শেপের Path; সাধারণ আয়ত/বৃত্ত/রিং-এর জন্য null (সেগুলো সরাসরি আঁকা হয়)। */
private fun shapePath(kind: String, w: Float, h: Float, points: Int): Path? {
    val hw = w / 2f
    val hh = h / 2f
    fun poly(n: Int, startDeg: Float) = Path().apply {
        for (i in 0 until n) {
            val a = Math.toRadians((startDeg + i * 360.0 / n))
            val x = (cos(a) * hw).toFloat()
            val y = (sin(a) * hh).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
    // -1..1 স্বাভাবিক স্থানাঙ্কের তালিকা থেকে পলিগন
    fun norm(vararg c: Float) = Path().apply {
        var i = 0
        while (i < c.size) {
            val x = c[i] * hw
            val y = c[i + 1] * hh
            if (i == 0) moveTo(x, y) else lineTo(x, y)
            i += 2
        }
        close()
    }
    return when (kind) {
        "triangle" -> poly(3, -90f)
        "diamond" -> poly(4, -90f)
        "pentagon" -> poly(5, -90f)
        "hexagon" -> poly(6, 0f)
        "star" -> Path().apply {
            val n = points.coerceIn(3, 12)
            for (i in 0 until n * 2) {
                val r = if (i % 2 == 0) 1.0 else 0.45
                val a = Math.toRadians(-90.0 + i * 180.0 / n)
                val x = (cos(a) * r * hw).toFloat()
                val y = (sin(a) * r * hh).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        "heart" -> Path().apply {
            moveTo(0f, 0.95f * hh)
            cubicTo(-0.2f * hw, 0.75f * hh, -1.0f * hw, 0.25f * hh, -1.0f * hw, -0.3f * hh)
            cubicTo(-1.0f * hw, -0.8f * hh, -0.45f * hw, -1.0f * hh, 0f, -0.45f * hh)
            cubicTo(0.45f * hw, -1.0f * hh, 1.0f * hw, -0.8f * hh, 1.0f * hw, -0.3f * hh)
            cubicTo(1.0f * hw, 0.25f * hh, 0.2f * hw, 0.75f * hh, 0f, 0.95f * hh)
            close()
        }
        "arrow" -> norm(
            -1f, -0.35f, 0.2f, -0.35f, 0.2f, -0.8f, 1f, 0f,
            0.2f, 0.8f, 0.2f, 0.35f, -1f, 0.35f,
        )
        "cross" -> norm(
            -0.33f, -1f, 0.33f, -1f, 0.33f, -0.33f, 1f, -0.33f, 1f, 0.33f, 0.33f, 0.33f,
            0.33f, 1f, -0.33f, 1f, -0.33f, 0.33f, -1f, 0.33f, -1f, -0.33f, -0.33f, -0.33f,
        )
        else -> null
    }
}

/** শেপের পূর্ণ Path (ভেতরের অ্যানিমেশন ক্লিপ ও বর্ডার অ্যানিমেশনের জন্য)। */
private fun shapeFullPath(kind: String, lw: Float, lh: Float, points: Int, radius: Float): Path =
    shapePath(kind, lw, lh, points) ?: Path().apply {
        val r = Rect(-lw / 2f, -lh / 2f, lw / 2f, lh / 2f)
        when (kind) {
            "rect" -> addRect(r)
            "circle", "ring" -> addOval(r)
            else -> addRoundRect(RoundRect(r, CornerRadius(radius)))
        }
    }

private fun DrawScope.drawShape(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    if (l.innerAnims.isEmpty() && l.borderAnims.isEmpty()) { drawShapeBase(l, lw, lh, op); return }
    if (l.innerAnims.isNotEmpty()) {
        // ভেতরের অ্যানিমেশন শুধু শেপের দৃশ্যমান ফিলের ওপর (SrcAtop) — স্বচ্ছ/ফাঁকা অংশে কিছু আঁকা হয় না
        withAnimLayer(lw, lh) {
            drawShapeBase(l, lw, lh, op, 1)
            drawInnerAnims(l.innerAnims, lw, lh, op, f)
        }
        drawShapeBase(l, lw, lh, op, 2)
    } else drawShapeBase(l, lw, lh, op)
    if (l.borderAnims.isNotEmpty()) {
        val path = shapeFullPath(l.s("shape"), lw, lh, l.f("points").toInt(), l.f("radius") * min(lw, lh))
        drawBorderAnims(listOf(path), l.borderAnims, op, f)
    }
}

/** আলাদা অফস্ক্রিন লেয়ারে আঁকে, যাতে ভেতরের অ্যানিমেশন (SrcAtop) কেবল নিচের দৃশ্যমান পিক্সেলে বসে। */
private fun DrawScope.withAnimLayer(lw: Float, lh: Float, block: DrawScope.() -> Unit) {
    val canvas = drawContext.canvas
    canvas.saveLayer(Rect(-lw / 2f - 2f, -lh / 2f - 2f, lw / 2f + 2f, lh / 2f + 2f), ComposePaint())
    block()
    canvas.restore()
}

// ---------------------------------------------------------------- ভেতরের ও বর্ডার অ্যানিমেশন (শেপ + ছবি)
@Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
private fun fxAmount(a: FxAnim, f: FrameData): Float {
    val src: AudioSource = a.source ?: AudioSource.BEAT // পুরোনো JSON-এ ফিল্ড না থাকলে Gson null দিতে পারে
    return (a.amount + a.boost * src.value(f)).coerceIn(0f, 1f)
}

private fun frac(v: Float): Float = v - floor(v)

private fun innerType(a: FxAnim): InnerAnimType? = runCatching { InnerAnimType.valueOf(a.type) }.getOrNull()

private fun borderType(a: FxAnim): BorderAnimType? = runCatching { BorderAnimType.valueOf(a.type) }.getOrNull()

/** শেপ/ছবির ভেতরে (ক্লিপের মধ্যে, কেন্দ্র = 0,0) একের পর এক অ্যানিমেশন আঁকে; ZOOM/PAN ছবির লেয়ারে আলাদাভাবে চলে। */
private fun DrawScope.drawInnerAnims(list: List<FxAnim>, lw: Float, lh: Float, op: Float, f: FrameData) {
    val bm = BlendMode.SrcAtop
    val tt = f.timeMs / 1000f
    val diag = sqrt(lw * lw + lh * lh)
    val tl = Offset(-lw / 2f, -lh / 2f)
    val sz = Size(lw, lh)
    val twoPi = 2f * PI.toFloat()
    for (a in list) {
        val type = innerType(a) ?: continue
        val am = fxAmount(a, f)
        val col = parseColor(a.color)
        val ph = a.speed * tt
        when (type) {
            InnerAnimType.SHIMMER -> {
                val cx = (frac(ph) - 0.5f) * lw * 1.6f
                val bw = lw * 0.35f
                withTransform({ rotate(20f, Offset.Zero) }) {
                    drawRect(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, col.copy(alpha = (am * op).coerceIn(0f, 1f)), Color.Transparent),
                            startX = cx - bw / 2f, endX = cx + bw / 2f,
                        ),
                        Offset(cx - bw / 2f, -diag), Size(bw, diag * 2f), blendMode = bm,
                    )
                }
            }
            InnerAnimType.COLOR_CYCLE ->
                drawRect(Color.hsv(frac(ph) * 360f, 0.85f, 1f, (am * 0.6f * op).coerceIn(0f, 1f)), tl, sz, blendMode = bm)
            InnerAnimType.BREATHE ->
                drawRect(col.copy(alpha = (am * 0.8f * (0.5f - 0.5f * cos(twoPi * ph)) * op).coerceIn(0f, 1f)), tl, sz, blendMode = bm)
            InnerAnimType.RIPPLE -> for (i in 0 until 3) {
                val p = frac(ph + i / 3f)
                drawCircle(
                    col.copy(alpha = ((1f - p) * am * op).coerceIn(0f, 1f)), radius = p * diag / 2f, center = Offset.Zero,
                    style = Stroke(max(2f, min(lw, lh) * 0.03f)), blendMode = bm,
                )
            }
            InnerAnimType.STRIPES -> {
                val period = max(4f, min(lw, lh) * 0.2f)
                val n = (diag / period).toInt() + 2
                val off = frac(ph) * period * 2f
                withTransform({ rotate(45f, Offset.Zero) }) {
                    for (i in -n..n) drawRect(
                        col.copy(alpha = (am * 0.5f * op).coerceIn(0f, 1f)),
                        Offset(i * period * 2f + off, -diag), Size(period, diag * 2f), blendMode = bm,
                    )
                }
            }
            InnerAnimType.SPIN_GRADIENT -> {
                val c = col.copy(alpha = (am * 0.8f * op).coerceIn(0f, 1f))
                withTransform({ rotate(360f * ph, Offset.Zero) }) {
                    drawRect(
                        Brush.sweepGradient(listOf(c, Color.Transparent, c), Offset.Zero),
                        Offset(-diag, -diag), Size(diag * 2f, diag * 2f), blendMode = bm,
                    )
                }
            }
            InnerAnimType.ZOOM, InnerAnimType.PAN -> {}
        }
    }
}

/** [paths]-এর (দৃশ্যমান অংশের সীমানা) বরাবর একের পর এক অ্যানিমেশন আঁকে — প্রতিটির নিজস্ব রং/পুরুত্ব/গতি। */
private fun DrawScope.drawBorderAnims(paths: List<Path>, list: List<FxAnim>, op: Float, f: FrameData) {
  for (path in paths) drawBorderAnimsOne(path, list, op, f)
}

private fun DrawScope.drawBorderAnimsOne(path: Path, list: List<FxAnim>, op: Float, f: FrameData) {
    val tt = f.timeMs / 1000f
    val twoPi = 2f * PI.toFloat()
    for (a in list) {
        val type = borderType(a) ?: continue
        val am = fxAmount(a, f)
        val col = parseColor(a.color)
        val ph = a.speed * tt
        val w = max(1f, a.width)
        when (type) {
            BorderAnimType.GLOW_PULSE -> {
                val k = 0.5f - 0.5f * cos(twoPi * ph)
                for (i in 3 downTo 1) drawPath(
                    path, col.copy(alpha = (am * op * (0.15f + 0.25f * k) / i).coerceIn(0f, 1f)),
                    style = Stroke(w + i * w * 1.2f * (0.5f + k), join = StrokeJoin.Round),
                )
                drawPath(path, col.copy(alpha = (am * op).coerceIn(0f, 1f)), style = Stroke(w, join = StrokeJoin.Round))
            }
            BorderAnimType.COLOR_CYCLE ->
                drawPath(path, Color.hsv(frac(ph) * 360f, 0.85f, 1f, (op * (0.3f + 0.7f * am)).coerceIn(0f, 1f)), style = Stroke(w, join = StrokeJoin.Round))
            BorderAnimType.MARCH -> {
                val dash = max(10f, w * 3f)
                val gap = max(8f, w * 2f)
                drawPath(
                    path, col.copy(alpha = (op * (0.3f + 0.7f * am)).coerceIn(0f, 1f)),
                    style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap), -ph * (dash + gap))),
                )
            }
            BorderAnimType.TRAVEL -> {
                val pm = PathMeasure()
                pm.setPath(path, false)
                val len = pm.length
                if (len > 1f) {
                    val seg = len * (0.08f + 0.4f * am)
                    val start = frac(ph) * len
                    val dst = Path()
                    pm.getSegment(start, min(start + seg, len), dst, true)
                    if (start + seg > len) pm.getSegment(0f, start + seg - len, dst, true)
                    drawPath(dst, col.copy(alpha = op.coerceIn(0f, 1f)), style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            BorderAnimType.THICKNESS ->
                drawPath(path, col.copy(alpha = op.coerceIn(0f, 1f)), style = Stroke(w * (1f + am * 2f * (0.5f - 0.5f * cos(twoPi * ph))), join = StrokeJoin.Round))
            BorderAnimType.BLINK ->
                drawPath(path, col.copy(alpha = (op * (1f - am * (0.5f - 0.5f * cos(twoPi * ph)))).coerceIn(0f, 1f)), style = Stroke(w, join = StrokeJoin.Round))
        }
    }
}

/** mode: 0 = ফিল + বর্ডার, 1 = শুধু ফিল, 2 = শুধু স্ট্রোক (ভেতরের অ্যানিমেশন ফিলের ওপর, স্ট্রোক তার ওপরে আঁকার জন্য)। */
private fun DrawScope.drawShapeBase(l: Layer, lw: Float, lh: Float, op: Float, mode: Int = 0) {
    val tl = Offset(-lw / 2, -lh / 2)
    val sz = Size(lw, lh)
    val fill = l.color("fill", l.f("fillAlpha") * op)
    val stroke = l.color("stroke", op)
    val sw = l.f("strokeWidth")
    val rad = CornerRadius(l.f("radius") * min(lw, lh))
    val kind = l.s("shape")
    val drawFill = mode != 2
    val drawStroke = mode != 1 && sw > 0
    val path = shapePath(kind, lw, lh, l.f("points").toInt())
    if (path != null) {
        if (drawFill) drawPath(path, fill)
        if (drawStroke) drawPath(path, stroke, style = Stroke(sw, join = StrokeJoin.Round))
        return
    }
    when (kind) {
        "rect" -> {
            if (drawFill) drawRect(fill, tl, sz)
            if (drawStroke) drawRect(stroke, tl, sz, style = Stroke(sw))
        }
        "circle" -> {
            if (drawFill) drawOval(fill, tl, sz)
            if (drawStroke) drawOval(stroke, tl, sz, style = Stroke(sw))
        }
        "ring" -> {
            // রিং: বর্ডার না থাকলে ফিল রঙেই আঁকা হয় (তখন সেটি ফিল-অংশ)
            if ((sw > 0 && mode != 1) || (sw <= 0 && mode != 2)) {
                drawOval(if (sw > 0) stroke else fill, tl, sz, style = Stroke(max(sw, 2f)))
            }
        }
        else -> {
            if (drawFill) drawRoundRect(fill, tl, sz, rad)
            if (drawStroke) drawRoundRect(stroke, tl, sz, rad, style = Stroke(sw))
        }
    }
}

// ---------------------------------------------------------------- TEXT
private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

private fun DrawScope.drawLayerText(text: String, l: Layer, lw: Float, lh: Float, op: Float) {
    val c = l.color("color", op)
    val p = textPaint
    p.color = c.toArgb()
    p.textSize = l.f("size") * size.height
    val fontPath = l.s("font")
    val baseFace = if (fontPath.isNotEmpty()) FontCache.get(fontPath) else Typeface.DEFAULT
    p.typeface = Typeface.create(baseFace, if (l.b("bold")) Typeface.BOLD else Typeface.NORMAL)
    p.letterSpacing = l.f("spacing")
    p.clearShadowLayer()
    val g = l.f("glow")
    if (g > 0f) p.setShadowLayer(g, 0f, 0f, c.toArgb())
    val x = when (l.s("align")) {
        "left" -> { p.textAlign = Paint.Align.LEFT; -lw / 2 }
        "right" -> { p.textAlign = Paint.Align.RIGHT; lw / 2 }
        else -> { p.textAlign = Paint.Align.CENTER; 0f }
    }
    val fm = p.fontMetrics
    drawContext.canvas.nativeCanvas.drawText(text, x, -(fm.ascent + fm.descent) / 2f, p)
}

// ---------------------------------------------------------------- PROGRESS
private fun DrawScope.drawProgress(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val r = if (l.b("round")) CornerRadius(lh / 2) else CornerRadius.Zero
    val tl = Offset(-lw / 2, -lh / 2)
    drawRoundRect(l.color("track", op), tl, Size(lw, lh), r)
    val p = if (f.durationMs > 0) (f.timeMs.toFloat() / f.durationMs).coerceIn(0f, 1f) else 0f
    if (p > 0f) drawRoundRect(l.color("fill", op), tl, Size(max(lh, lw * p), lh), r)
}

// ---------------------------------------------------------------- AUDIO VISUALS
/** pos (০..১) অনুযায়ী ব্যান্ডের মান (লিনিয়ার ইন্টারপোলেশন)। */
private fun bandAt(b: FloatArray, pos: Float): Float {
    val x = pos.coerceIn(0f, 1f) * (b.size - 1)
    val i = x.toInt().coerceIn(0, b.size - 1)
    val j = min(i + 1, b.size - 1)
    return b[i] + (b[j] - b[i]) * (x - i)
}

private fun DrawScope.drawWaveBars(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val n = l.f("count").toInt().coerceAtLeast(2)
    val slot = lw / n
    val bw = max(1f, slot * l.f("barWidth"))
    val gain = l.f("gain")
    val col = l.color("color", op)
    val mirror = l.b("mirror")
    val round = l.b("round")
    val half = (n - 1) / 2f
    for (i in 0 until n) {
        // বেস মাঝখানে, ট্রেবল দুই প্রান্তে
        val p = abs(i - half) / half
        val v = (bandAt(f.bands, p) * gain).coerceIn(0f, 1f)
        var h = v * lh
        if (l.b("idleDot")) h = max(h, bw)
        if (h < 0.5f) continue
        val cx = -lw / 2 + slot * (i + 0.5f)
        val top = if (mirror) -h / 2 else lh / 2 - h
        drawRoundRect(
            col, Offset(cx - bw / 2, top), Size(bw, h),
            if (round) CornerRadius(bw / 2) else CornerRadius.Zero,
        )
    }
}

private fun DrawScope.drawWaveLine(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val n = 64
    val gain = l.f("gain")
    val path = Path()
    for (i in 0..n) {
        val p = i / n.toFloat()
        val v = (bandAt(f.bands, abs(p - 0.5f) * 2f) * gain).coerceIn(0f, 1f)
        val sign = if (i % 2 == 0) 1 else -1
        val x = -lw / 2 + p * lw
        val y = sign * v * lh / 2
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, l.color("color", op), style = Stroke(l.f("thickness"), cap = StrokeCap.Round))
    if (l.b("fillArea")) {
        val fp = Path().apply {
            addPath(path)
            lineTo(lw / 2, lh / 2); lineTo(-lw / 2, lh / 2); close()
        }
        drawPath(fp, l.color("color", op * 0.25f))
    }
}

private fun DrawScope.drawSpectrumBars(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val n = l.f("count").toInt().coerceAtLeast(2)
    val slot = lw / n
    val bw = max(1f, slot * l.f("barWidth"))
    val c1 = l.color("c1", op)
    val c2 = l.color("c2", op)
    val gain = l.f("gain")
    val flip = l.b("flip") // Avee-র flipInput: বেস ডানে, ট্রেবল বাঁয়ে
    for (i in 0 until n) {
        val p = i / (n - 1f)
        val v = (bandAt(f.bands, if (flip) 1f - p else p) * gain).coerceIn(0f, 1f)
        val h = max(v * lh, bw)
        val cx = -lw / 2 + slot * (i + 0.5f)
        drawRoundRect(
            lerp(c1, c2, p), Offset(cx - bw / 2, lh / 2 - h), Size(bw, h),
            if (l.b("round")) CornerRadius(bw / 2) else CornerRadius.Zero,
        )
    }
}

private fun DrawScope.drawCircleSpectrum(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val R = min(lw, lh) / 2
    val r0 = R * l.f("inner")
    val maxLen = R - r0
    val n = l.f("count").toInt().coerceAtLeast(8)
    val thick = max(1f, (2f * PI.toFloat() * r0 / n) * l.f("barWidth"))
    val c1 = l.color("c1", op)
    val c2 = l.color("c2", op)
    val gain = l.f("gain")
    val spin = l.f("spin") * f.timeMs / 1000f
    val mirror = l.b("mirror")
    for (i in 0 until n) {
        val p = if (mirror) {
            val h = n / 2f
            (if (i < h) i / h else (n - i) / h)
        } else i / n.toFloat()
        val v = (bandAt(f.bands, p) * gain).coerceIn(0f, 1f)
        val len = max(thick, v * maxLen)
        val a = Math.toRadians((i * 360.0 / n) + spin - 90.0)
        val ca = cos(a).toFloat()
        val sa = sin(a).toFloat()
        drawLine(
            lerp(c1, c2, p), Offset(ca * r0, sa * r0), Offset(ca * (r0 + len), sa * (r0 + len)),
            strokeWidth = thick, cap = StrokeCap.Round,
        )
    }
}

// ---------------------------------------------------------------- VISUALIZER (রিং / ত্রিভুজ / X / লাইন)
private class VPt(val p: Offset, val n: Offset)

/** আউটলাইনের [samples]টি বিন্দু + প্রতিটির বাইরের দিকের একক নরমাল। কেন্দ্র (0,0), ব্যাসার্ধ [r]। */
private fun vizOutline(shape: String, r: Float, samples: Int): List<VPt> {
    val out = ArrayList<VPt>(samples)
    when (shape) {
        "triangle" -> {
            val v = List(3) { k ->
                val a = Math.toRadians(-90.0 + k * 120.0)
                Offset((cos(a) * r).toFloat(), (sin(a) * r).toFloat())
            }
            for (i in 0 until samples) {
                val u = i * 3f / samples
                val sIdx = u.toInt().coerceIn(0, 2)
                val tt = u - sIdx
                val a = v[sIdx]
                val b = v[(sIdx + 1) % 3]
                val mx = (a.x + b.x) / 2f
                val my = (a.y + b.y) / 2f
                val ml = sqrt(mx * mx + my * my).coerceAtLeast(1e-3f)
                out.add(VPt(Offset(a.x + (b.x - a.x) * tt, a.y + (b.y - a.y) * tt), Offset(mx / ml, my / ml)))
            }
        }
        "x" -> {
            val half = (samples / 2).coerceAtLeast(2)
            for (i in 0 until half * 2) {
                val seg = if (i < half) 0 else 1
                val k = if (seg == 0) i else i - half
                val d = r * 0.8f * ((k / (half - 1f)) * 2f - 1f)
                if (seg == 0) out.add(VPt(Offset(d, d), Offset(0.7071f, -0.7071f)))
                else out.add(VPt(Offset(d, -d), Offset(0.7071f, 0.7071f)))
            }
        }
        else -> for (i in 0 until samples) {
            val a = 2.0 * PI * i / samples
            val nx = sin(a).toFloat()
            val ny = (-cos(a)).toFloat()
            out.add(VPt(Offset(nx * r, ny * r), Offset(nx, ny)))
        }
    }
    return out
}

/** d = ওপর থেকে ঘড়ির কাঁটার দিকে কোণ (-১৮০..১৮০, ০ = ওপরে)। */
private fun inSector(s: String, d: Float): Boolean {
    val a = abs(d)
    return when (s) {
        "top" -> a < 70f
        "topbottom" -> a < 40f || a > 140f
        "sides" -> a in 50f..130f
        "right" -> d in 15f..165f
        "left" -> d in -165f..-15f
        "wings" -> a in 20f..85f
        "sidesWide" -> a in 15f..165f // দুই পাশে ১৫০° করে চাপ; ওপর-নিচে ৩০° ফাঁক
        else -> true
    }
}

private fun DrawScope.drawVisualizer(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val shape = l.s("shape")
    val mode = l.s("colorMode")
    val c1 = l.color("c1", op)
    val c2 = l.color("c2", op)
    val gain = l.f("gain")
    val glow = l.f("glow")
    val th = l.f("thickness")
    val t = f.timeMs / 1000f
    val n = l.f("count").toInt().coerceAtLeast(4)
    val length = l.f("length")
    val barKind = l.s("bars")

    // p (০..১) → রং
    fun colAt(p: Float): Color = when (mode) {
        "rainbow" -> Color.hsv(((p * 360f) % 360f + 360f) % 360f, 0.9f, 1f, op.coerceIn(0f, 1f))
        "solid" -> c1
        else -> lerp(c1, c2, p.coerceIn(0f, 1f))
    }
    // আউটলাইন বরাবর অবস্থান (০..১) → রঙের অবস্থান; গ্র্যাডিয়েন্ট ঘুরে এসে মিলে যায়
    fun cpos(u: Float): Float = if (mode == "rainbow") u else 1f - abs(2f * u - 1f)

    // বারের মাথা: গোল (ডিফল্ট) বা সমতল (Avee-র Bars/SharpBars); গ্লোর আলাদা রং থাকলে সেটি (বারের স্বচ্ছতা মেনে)
    val capKind = if (l.s("cap") == "flat") StrokeCap.Butt else StrokeCap.Round
    val glowBase: Color? = if (l.b("glowCustom")) parseColor(l.s("glowColor"), Color.White) else null
    // উল্টো দিকের (মিরর/প্রতিফলন) বারের স্বচ্ছতা
    val mirrorA = l.f("mirrorAlpha").coerceIn(0f, 1f)
    fun seg(a: Offset, b: Offset, w: Float, c: Color) {
        if (glow > 0f) {
            val gc = glowBase?.let { it.copy(alpha = it.alpha * c.alpha) } ?: c
            drawLine(gc.copy(alpha = gc.alpha * 0.22f), a, b, w + glow, capKind)
        }
        drawLine(c, a, b, w, capKind)
    }
    val markerPx = l.f("markerSize") * min(lw, lh)
    val markerSpin = l.f("markerSpin") * t
    // dots/ticks ছোট সিগন্যালে লুকায়; spike ও মার্কার (trefoil/star/diamond) সব সময় দেখা যায়
    val sparse = barKind == "dots" || barKind == "ticks"
    fun bar(a: Offset, b: Offset, w: Float, c: Color) {
        when (barKind) {
            "spike" -> { // গোড়ায় চওড়া, ডগায় সূচালো — মিরর করলে ডায়মন্ড/পাহাড়ের চূড়ার মতো ওয়েভফর্ম
                val dx = b.x - a.x
                val dy = b.y - a.y
                val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-3f)
                val nx = -dy / len * w / 2f
                val ny = dx / len * w / 2f
                val tri = Path().apply {
                    moveTo(a.x + nx, a.y + ny); lineTo(b.x, b.y); lineTo(a.x - nx, a.y - ny); close()
                }
                if (glow > 0f) {
                    val gc = glowBase?.let { it.copy(alpha = it.alpha * c.alpha) } ?: c
                    drawPath(tri, gc.copy(alpha = gc.alpha * 0.22f), style = Stroke(glow))
                }
                drawPath(tri, c)
            }
            "trefoil", "star", "diamond" -> {
                val ang = Math.toDegrees(atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())).toFloat() + 90f + markerSpin
                withTransform({ rotate(ang, b) }) { drawMarker(barKind, b, markerPx, c, glow, glowBase) }
            }
            "dots" -> drawCircle(c, w * 0.9f, b)
            "ticks" -> {
                val dx = b.x - a.x
                val dy = b.y - a.y
                val len = sqrt(dx * dx + dy * dy)
                val k = (len / (w * 2.6f).coerceAtLeast(2f)).toInt().coerceAtLeast(1)
                for (q in 0..k) {
                    val u = q / k.toFloat()
                    drawCircle(c, w * 0.5f, Offset(a.x + dx * u, a.y + dy * u))
                }
            }
            else -> seg(a, b, w, c)
        }
    }

    if (shape == "wave") {
        val fake = l.copy(
            type = LayerType.WAVE_LINE,
            props = mapOf("color" to l.s("c1"), "thickness" to l.s("thickness"), "gain" to l.s("gain"), "fillArea" to "false"),
        )
        drawWaveLine(fake, lw, lh, op, f)
        return
    }
    if (shape == "line") {
        val slot = lw / n
        val bw = max(1.5f, slot * l.f("barWidth"))
        val dual = l.f("lines").toInt() >= 2
        val mirror = l.b("mirror")
        val center = l.s("freq") == "center"
        val tilt = tan(Math.toRadians(l.f("tilt").toDouble())).toFloat()
        val half = (n - 1) / 2f
        val flip = l.b("flip")
        fun pAt(i: Int): Float {
            val p = if (center) abs(i - half) / half.coerceAtLeast(1f) else i / (n - 1f)
            return if (flip) 1f - p else p
        }
        fun xAt(i: Int): Float = -lw / 2f + slot * (i + 0.5f)
        // এক-একটি লাইন: baseY = বেসলাইনের y, dirSign = বার কোন দিকে (-১ = ওপরে)
        fun line(baseY: Float, dirSign: Float, both: Boolean) {
            if (th > 0f) {
                val m = 28
                for (q in 0 until m) {
                    val u0 = q / m.toFloat()
                    val u1 = (q + 1) / m.toFloat()
                    val pc = if (center) abs(u0 + 0.5f / m - 0.5f) * 2f else u0
                    seg(Offset(-lw / 2f + lw * u0, baseY), Offset(-lw / 2f + lw * u1, baseY), th, colAt(pc))
                }
            }
            if (length <= 0f) return
            for (i in 0 until n) {
                val p = pAt(i)
                val v = (bandAt(f.bands, p) * gain).coerceIn(0f, 1f)
                if (sparse && v < 0.04f) continue
                val h = max(v * length * lh * if (dual) 0.5f else 1f, bw * 0.6f)
                val x = xAt(i)
                val lean = tilt * h * (if (x < 0f) -1f else 1f)
                val c = colAt(p)
                bar(Offset(x, baseY), Offset(x + lean, baseY + dirSign * h), bw, c)
                if (both) bar(Offset(x, baseY), Offset(x - lean, baseY - dirSign * h), bw, c.copy(alpha = c.alpha * mirrorA))
            }
        }
        if (dual) {
            val gap = lh * 0.3f
            line(-gap / 2f, -1f, mirror)
            line(gap / 2f, 1f, mirror)
        } else if (mirror) {
            line(0f, -1f, true)
        } else {
            line(lh / 2f, -1f, false)
        }
        if (l.b("core") && !dual) {
            val white = Color.White.copy(alpha = op.coerceIn(0f, 1f))
            for (i in 0 until n) {
                val v = (bandAt(f.bands, pAt(i)) * gain).coerceIn(0f, 1f)
                val h = max(v * 0.35f * lh, bw * 0.5f)
                val x = xAt(i)
                seg(Offset(x, -h / 2f), Offset(x, h / 2f), max(1.5f, bw * 0.6f), white)
            }
        }
        return
    }

    // ---- রিং / ত্রিভুজ / X
    val R = min(lw, lh) / 2f
    val rough = l.f("rough")
    val pulse = 1f + l.f("pulse") * f.bass
    val r0 = R * l.f("inner") * pulse
    val rings = l.f("rings").toInt().coerceIn(1, 4)
    val sector = l.s("sector")
    val mirror = l.b("mirror")
    val tick = (t * 10f).toInt()
    withTransform({ rotate(l.f("spin") * t, Offset.Zero) }) {
        // আউটলাইন (একাধিক কপি: ছোট হতে থাকে; এবড়োখেবড়ো হলে প্রতিটি আলাদাভাবে কাঁপে)
        if (th > 0f) {
            val m = 150
            for (j in 0 until rings) {
                val pts = vizOutline(shape, r0 * (1f - j * 0.09f), m)
                val tw = if (shape == "triangle" && rings > 1) j * 7f else 0f
                withTransform({ rotate(tw, Offset.Zero) }) {
                    fun jp(i: Int): Offset {
                        val q = pts[i.coerceIn(0, pts.size - 1)]
                        if (rough <= 0f) return q.p
                        val jr = rough * R * 0.07f * (hash(i + tick * 131, 11 + j) - 0.5f) * 2f * (0.5f + f.level)
                        return Offset(q.p.x + q.n.x * jr, q.p.y + q.n.y * jr)
                    }
                    val closed = shape != "x"
                    val last = if (closed) pts.size else pts.size - 1
                    for (i in 0 until last) {
                        if (shape == "x" && i == pts.size / 2 - 1) continue // দুই কর্ণের মাঝের জোড়া এড়ানো
                        val u = i / pts.size.toFloat()
                        seg(jp(i), jp((i + 1) % pts.size), th, colAt(cpos(u)))
                    }
                }
            }
        }
        // বার: আউটলাইনের নরমাল বরাবর বাইরের দিকে (mirror হলে ভেতরেও)
        if (length > 0f) {
            val bp = vizOutline(shape, r0, n)
            val bw = max(1.5f, (2f * PI.toFloat() * r0 / n) * l.f("barWidth") * 0.5f)
            for ((i, pt) in bp.withIndex()) {
                val d = Math.toDegrees(atan2(pt.p.x.toDouble(), (-pt.p.y).toDouble())).toFloat()
                if (!inSector(sector, d)) continue
                val v = (bandAt(f.bands, abs(d) / 180f) * gain).coerceIn(0f, 1f)
                if (sparse && v < 0.04f) continue
                val len = max(bw * 0.8f, v * length * R)
                val c = colAt(cpos(i / n.toFloat()))
                val a = pt.p
                bar(a, Offset(a.x + pt.n.x * len, a.y + pt.n.y * len), bw, c)
                if (mirror) bar(a, Offset(a.x - pt.n.x * len, a.y - pt.n.y * len), bw, c.copy(alpha = c.alpha * mirrorA))
            }
        }
    }
}

private fun DrawScope.drawSpinningLogo(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData, images: ImageCache) {
    val D = min(lw, lh)
    val R = D / 2
    val rw = l.f("ringWidth")
    val deg = l.f("speed") * f.timeMs / 1000f
    if (rw > 0f) {
        val effect = if (l.b("dashed")) PathEffect.dashPathEffect(floatArrayOf(rw * 1.1f, rw * 1.7f)) else null
        withTransform({ rotate(deg, Offset.Zero) }) {
            drawCircle(l.color("ringColor", op), R - rw / 2, Offset.Zero, style = Stroke(rw, pathEffect = effect))
        }
    }
    val imgR = (R - rw - l.f("gap") * D).coerceAtLeast(2f)
    val clip = Path().apply { addOval(Rect(Offset.Zero, imgR)) }
    val src = l.s("src")
    val img = if (src.isNotEmpty()) images.get(src) else null
    clipPath(clip) {
        withTransform({ if (l.b("spinImage")) rotate(deg, Offset.Zero) }) {
            if (img != null) {
                val side = min(img.width, img.height)
                drawImage(
                    img, IntOffset((img.width - side) / 2, (img.height - side) / 2), IntSize(side, side),
                    IntOffset((-imgR).toInt(), (-imgR).toInt()), IntSize((imgR * 2).toInt(), (imgR * 2).toInt()),
                    alpha = op,
                )
            } else {
                drawCircle(l.color("fbBg", op), imgR, Offset.Zero)
                val fake = l.copy(props = l.props + mapOf(
                    "color" to l.s("fbColor"),
                    "size" to (imgR * 1.1f / size.height).toString(),
                    "align" to "center", "bold" to "true", "glow" to "0", "spacing" to "0",
                ))
                drawLayerText(l.s("fbText"), fake, imgR * 2, imgR * 2, op)
            }
        }
    }
}

// ---------------------------------------------------------------- EFFECTS
/** মার্কার আঁকা: [p] কেন্দ্র, [s] আকার (পিক্সেল)। trefoil = তিন পাপড়ির লোগো-ঘোরানো চিহ্ন। */
private fun DrawScope.drawMarker(kind: String, p: Offset, s: Float, c: Color, glow: Float, glowBase: Color?) {
    val path = Path()
    when (kind) {
        "trefoil" -> for (k in 0 until 3) {
            val a = Math.toRadians(-90.0 + k * 120.0)
            val ca = cos(a).toFloat()
            val sa = sin(a).toFloat()
            fun pt(along: Float, side: Float) = Offset(p.x + ca * s * along - sa * s * side, p.y + sa * s * along + ca * s * side)
            path.moveTo(p.x, p.y)
            path.lineTo(pt(0.26f, 0.17f).x, pt(0.26f, 0.17f).y)
            path.lineTo(pt(0.55f, 0f).x, pt(0.55f, 0f).y)
            path.lineTo(pt(0.26f, -0.17f).x, pt(0.26f, -0.17f).y)
            path.close()
        }
        "star" -> for (k in 0 until 10) {
            val a = Math.toRadians(-90.0 + k * 36.0)
            val r = if (k % 2 == 0) s * 0.5f else s * 0.2f
            val x = p.x + cos(a).toFloat() * r
            val y = p.y + sin(a).toFloat() * r
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            if (k == 9) path.close()
        }
        else -> { // diamond
            path.moveTo(p.x, p.y - s * 0.5f); path.lineTo(p.x + s * 0.32f, p.y)
            path.lineTo(p.x, p.y + s * 0.5f); path.lineTo(p.x - s * 0.32f, p.y); path.close()
        }
    }
    if (glow > 0f) {
        val gc = glowBase?.let { it.copy(alpha = it.alpha * c.alpha) } ?: c
        drawPath(path, gc.copy(alpha = gc.alpha * 0.22f), style = Stroke(glow))
    }
    drawPath(path, c)
}

// ---------------------------------------------------------------- Beat Ripple (ঢেউ রিং)
/**
 * কেন্দ্র থেকে বেরিয়ে বড় হতে হতে মিলিয়ে যাওয়া রিং। অবস্থান = সাউন্ড-চালিত "ভ্রমণ" ([FrameData.travel]) থেকে, তাই
 * জোরালো বিটে রিং দ্রুত ছড়ায়, নীরবে ধীরে। পুরোটাই timeMs-এর ফাংশন — সিক ও MP4 এক্সপোর্টে হুবহু একই।
 */
private fun DrawScope.drawRipple(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val n = l.f("rings").toInt().coerceIn(1, 6)
    val R = min(lw, lh) / 2f
    val r0 = l.f("minR") * R
    val r1 = max(l.f("maxR"), l.f("minR") + 0.01f) * R
    val th = l.f("thickness")
    val glow = l.f("glow")
    val fade = l.f("fade")
    val sig = audioSig(l.s("source"), f).coerceIn(0f, 1f)
    val travel = f.travel(l.s("source"), l.f("idle"), l.f("speed"), l.f("power"), l.f("lead").toInt())
    val col = parseColor(l.s("color"))
    val aMin = l.f("minAlpha").coerceIn(0f, 1f)
    for (i in 0 until n) {
        val ph = frac(travel + i / n.toFloat())
        val r = r0 + (r1 - r0) * ph
        val a = ((1f - ph).pow(fade) * (aMin + (1f - aMin) * sig) * op).coerceIn(0f, 1f)
        if (a <= 0.004f) continue
        val c = col.copy(alpha = (col.alpha * a).coerceIn(0f, 1f))
        if (glow > 0f) drawCircle(c.copy(alpha = c.alpha * 0.22f), r, Offset.Zero, style = Stroke(th + glow))
        drawCircle(c, r, Offset.Zero, style = Stroke(th))
    }
}

// ---------------------------------------------------------------- Dot Grid (ডট ম্যাট্রিক্স)
private fun DrawScope.drawDotGrid(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val cols = l.f("cols").toInt().coerceIn(1, 120)
    val rows = l.f("rows").toInt().coerceIn(1, 60)
    val cw = lw / cols
    val ch = lh / rows
    val rad = min(cw, ch) * l.f("dotSize") / 2f
    val aMin = l.f("opacityMin").coerceIn(0f, 1f)
    val mode = l.s("mode")
    val square = l.s("dotShape") == "square"
    val sig = audioSig(l.s("source"), f).coerceIn(0f, 1f) * l.f("gain")
    val t = f.timeMs / 1000f * l.f("speed")
    val seed = l.f("seed").toInt() * 1000
    val col = parseColor(l.s("color"))
    for (r in 0 until rows) for (c in 0 until cols) {
        val id = seed + r * 131 + c
        val h = hash(id, 1)
        val state = when (mode) {
            "sweep" -> (1f - frac(t * 0.5f - c / cols.toFloat() - r * 0.02f)).pow(2f)
            "pulse" -> 0.35f + 0.65f * h
            "static" -> 1f
            else -> 0.5f + 0.5f * sin(t * 3f * (0.5f + h) + hash(id, 2) * 6.2832f)
        }
        val boost = if (mode == "static") 0f else sig * (0.4f + 0.6f * hash(id, 3))
        val a = ((aMin + (1f - aMin) * state + boost) * op).coerceIn(0f, 1f)
        if (a <= 0.004f) continue
        val p = Offset(-lw / 2f + cw * (c + 0.5f), -lh / 2f + ch * (r + 0.5f))
        val cc = col.copy(alpha = (col.alpha * a).coerceIn(0f, 1f))
        if (square) drawRect(cc, Offset(p.x - rad, p.y - rad), Size(rad * 2f, rad * 2f)) else drawCircle(cc, rad, p)
    }
}

// ---------------------------------------------------------------- Beat Flash
private fun DrawScope.drawBeatFlash(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val th = l.f("threshold").coerceIn(0f, 0.95f)
    val sig = audioSig(l.s("source"), f) * l.f("gain")
    val k = ((sig - th).coerceAtLeast(0f) / (1f - th)).coerceIn(0f, 1f).pow(l.f("power").coerceAtLeast(0.1f))
    val a = (l.f("strength") * k * op).coerceIn(0f, 1f)
    if (a <= 0.004f) return
    val c = parseColor(l.s("color"))
    drawRect(c.copy(alpha = (c.alpha * a).coerceIn(0f, 1f)), Offset(-lw / 2f, -lh / 2f), Size(lw, lh))
}

// ---------------------------------------------------------------- Scan Dash (চলমান আলোর দাগ)
private fun DrawScope.drawScanDash(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val n = l.f("count").toInt().coerceIn(1, 6)
    val len = lw * l.f("length")
    val th = l.f("thickness")
    val inset = l.f("inset") * lh
    val edges = l.s("edges")
    val alt = l.b("alternate")
    val sig = audioSig(l.s("source"), f).coerceIn(0f, 1f)
    val k = (0.6f + 0.4f * sig * l.f("gain")).coerceIn(0f, 1f) * op
    val travel = f.travel(l.s("source"), l.f("idle"), l.f("speed"), l.f("power"), l.f("lead").toInt())
    val c = l.color("color", 1f)
    val core = lerp(c, Color.White, 0.45f)
    fun dash(y: Float, dirSign: Float, phase: Float) {
        val u = frac(phase + dirSign * travel)
        val cx = -lw / 2f + u * lw
        withTransform({ translate(cx, y) }) {
            val glowBrush = Brush.horizontalGradient(listOf(Color.Transparent, c.copy(alpha = k * 0.28f), Color.Transparent), startX = -len / 2f, endX = len / 2f)
            val brush = Brush.horizontalGradient(listOf(Color.Transparent, c.copy(alpha = k), Color.Transparent), startX = -len / 2f, endX = len / 2f)
            val coreBrush = Brush.horizontalGradient(listOf(Color.Transparent, core.copy(alpha = k), Color.Transparent), startX = -len * 0.3f, endX = len * 0.3f)
            drawRect(glowBrush, Offset(-len / 2f, -th * 1.6f), Size(len, th * 3.2f))
            drawRect(brush, Offset(-len / 2f, -th / 2f), Size(len, th))
            drawRect(coreBrush, Offset(-len * 0.3f, -th * 0.2f), Size(len * 0.6f, th * 0.4f))
        }
    }
    clipRect(-lw / 2f, -lh / 2f - th * 2f, lw / 2f, lh / 2f + th * 2f) {
        for (i in 0 until n) {
            val ph = i / n.toFloat()
            val rv = if (l.b("reverse")) -1f else 1f
            if (edges != "bottom") dash(-lh / 2f + inset + th / 2f, rv, ph)
            if (edges != "top") dash(lh / 2f - inset - th / 2f, if (alt) -rv else rv, ph + 0.5f / n)
        }
    }
}

private fun hash(i: Int, k: Int): Float {
    var x = i * 374761393 + k * 668265263
    x = (x xor (x ushr 13)) * 1274126177.toInt()
    x = x xor (x ushr 16)
    return (x and 0xFFFFFF) / 16777216f
}

private fun DrawScope.drawParticles(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val n = l.f("count").toInt()
    val seed = l.f("seed").toInt() * 1000
    val t = f.timeMs / 1000f
    val speed = l.f("speed")
    val base = l.f("size") * min(size.width, size.height)
    val pulse = 1f + l.f("beatPulse") * f.beat
    val twinkle = l.b("twinkle")
    val shape = l.s("shape")
    fun wrap(v: Float) = ((v % 1f) + 1f) % 1f
    for (i in 0 until n) {
        val id = seed + i
        val sp = 0.3f + hash(id, 3)
        val dir = hash(id, 4) * 2f * PI.toFloat()
        val x = wrap(hash(id, 1) + cos(dir) * speed * sp * t * 0.2f)
        val y = wrap(hash(id, 2) + sin(dir) * speed * sp * t * 0.2f)
        val tw = if (twinkle) 0.45f + 0.55f * (0.5f + 0.5f * sin(t * 2f * sp + hash(id, 5) * 6.28f)) else 1f
        val s = base * (0.6f + 0.4f * hash(id, 6)) * pulse
        val c = l.color("color", op * tw)
        val p = Offset(-lw / 2 + x * lw, -lh / 2 + y * lh)
        val sw = max(1.5f, s * 0.14f)
        when (shape) {
            "dot" -> drawCircle(c, s / 2, p)
            "square" -> withTransform({ rotate(hash(id, 7) * 90f + t * 20f * sp, p) }) {
                drawRect(c, Offset(p.x - s / 2, p.y - s / 2), Size(s, s), style = Stroke(sw))
            }
            "x" -> {
                drawLine(c, Offset(p.x - s / 2, p.y - s / 2), Offset(p.x + s / 2, p.y + s / 2), sw)
                drawLine(c, Offset(p.x - s / 2, p.y + s / 2), Offset(p.x + s / 2, p.y - s / 2), sw)
            }
            "line" -> withTransform({ rotate(hash(id, 7) * 180f, p) }) {
                drawLine(c, Offset(p.x - s, p.y), Offset(p.x + s, p.y), sw)
            }
            else -> { // plus
                drawLine(c, Offset(p.x - s / 2, p.y), Offset(p.x + s / 2, p.y), sw)
                drawLine(c, Offset(p.x, p.y - s / 2), Offset(p.x, p.y + s / 2), sw)
            }
        }
    }
}

/**
 * Music Visualizer – Dot। প্রতিটি ডট নিজের সরলরেখায় (ডান দিকের ±spread° ফ্যানে) ছোটে; সব ডটের "ভ্রমণ" একই
 * বেস-চালিত গতির ইন্টিগ্রাল [FrameData.travel] থেকে আসে, ডটভেদে গতি ±১৫% (বড় ডট একটু দ্রুত)।
 * প্রান্ত পেরোলে উল্টো প্রান্তে নতুন র‍্যান্ডম উচ্চতা/কোণে ফিরে আসে। পুরোটাই timeMs-এর ফাংশন — কোনো সংরক্ষিত অবস্থা নেই,
 * তাই সিক ও MP4 এক্সপোর্টেও হুবহু একই দেখায়।
 */
private fun DrawScope.drawDotViz(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val n = l.f("count").toInt().coerceIn(1, 400)
    val seed = l.f("seed").toInt() * 1000
    val dir = l.s("direction")
    val vertical = dir == "up" || dir == "down"
    val along = if (vertical) lh else lw
    val across = if (vertical) lw else lh
    val minSide = min(size.width, size.height)
    val sMin = l.f("sizeMin") * minSide
    val sMax = max(l.f("sizeMax"), l.f("sizeMin")) * minSide
    val aMin = l.f("opacityMin").coerceIn(0f, 1f)
    val soft = l.f("soft")
    val slopeMax = tan(Math.toRadians(l.f("spread").toDouble().coerceIn(0.0, 80.0))).toFloat()
    val fade = l.f("edgeFade")
    val twinkle = l.f("twinkle")
    val pulse = 1f + l.f("beatPulse") * f.beat
    val t = f.timeMs / 1000f
    val col = parseColor(l.s("color"))
    val travel = f.travel(l.s("source"), l.f("idle"), 1.47f * l.f("speed"), l.f("power"), l.f("lead").toInt())
    for (i in 0 until n) {
        val id = seed + i
        val u = hash(id, 1)
        val ratio = 0.87f + 0.29f * u + (hash(id, 2) - 0.5f) * 0.06f
        val raw = hash(id, 3) + ratio * travel
        val cyc = floor(raw)
        val a = raw - cyc
        val cid = id + cyc.toInt() * 7919
        val slope = (hash(cid, 5) + hash(cid, 6) - 1f) * slopeMax
        var yy = (hash(cid, 4) * across + slope * a * along) % across
        if (yy < 0f) yy += across
        val p = when (dir) {
            "left" -> Offset(lw / 2f - a * lw, -lh / 2f + yy)
            "down" -> Offset(-lw / 2f + yy, -lh / 2f + a * lh)
            "up" -> Offset(-lw / 2f + yy, lh / 2f - a * lh)
            else -> Offset(-lw / 2f + a * lw, -lh / 2f + yy)
        }
        val edge = if (fade > 0f) min(1f, min(a / fade, (1f - a) / fade)) else 1f
        val tw = 1f - twinkle * (0.5f + 0.5f * sin(t * 3.1f * (0.6f + hash(id, 9)) + hash(id, 10) * 6.2832f))
        val alpha = ((aMin + (1f - aMin) * hash(id, 8)) * edge * tw * op).coerceIn(0f, 1f)
        if (alpha <= 0.004f) continue
        val r = (sMin + (sMax - sMin) * u) * pulse / 2f
        val c = col.copy(alpha = (col.alpha * alpha).coerceIn(0f, 1f))
        if (soft > 0f) drawCircle(c.copy(alpha = c.alpha * soft * 0.5f), r * 1.35f, p)
        drawCircle(c, r, p)
    }
}

private fun DrawScope.drawGlowEdges(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val len = lw * l.f("length")
    val th = l.f("thickness")
    val k = (0.55f + 0.45f * audioSig(l.s("source"), f) * l.f("gain")).coerceIn(0f, 1.2f) * op
    val c = l.color("color", 1f)
    val edges = l.s("edges")
    fun bar(y: Float) {
        val brush = Brush.horizontalGradient(
            listOf(Color.Transparent, c.copy(alpha = (k).coerceIn(0f, 1f)), Color.Transparent),
            startX = -len / 2, endX = len / 2,
        )
        val glowBrush = Brush.horizontalGradient(
            listOf(Color.Transparent, c.copy(alpha = (k * 0.25f).coerceIn(0f, 1f)), Color.Transparent),
            startX = -len / 2, endX = len / 2,
        )
        drawRect(glowBrush, Offset(-len / 2, y - th * 2), Size(len, th * 4))
        drawRect(brush, Offset(-len / 2, y - th / 2), Size(len, th))
    }
    if (edges != "bottom") bar(-lh / 2 + th / 2)
    if (edges != "top") bar(lh / 2 - th / 2)
}

private fun audioSig(name: String, f: FrameData): Float =
    runCatching { AudioSource.valueOf(name).value(f) }.getOrDefault(f.treble)

private fun DrawScope.drawStreaks(l: Layer, lw: Float, lh: Float, op: Float, f: FrameData) {
    val n = l.f("count").toInt()
    val t = f.timeMs / 1000f
    // গানের সাথে সমন্বয়: নির্বাচিত সিগন্যাল (ডিফল্ট ট্রেবল) × "সিঙ্ক" মাত্রা → উজ্জ্বলতা ও প্রস্থ
    val sig = audioSig(l.s("source"), f) * l.f("sync")
    val bw = lw * l.f("width") * (1f + 0.25f * sig)
    val strength = (l.f("strength") * (0.7f + 0.8f * sig)).coerceIn(0f, 1f) * op
    val c = l.color("color", 1f)
    val custom = l.b("pivotCustom")
    // কিনারার নরমভাব: ১ = আগের মতো (দুই পাশে পুরো মিলিয়ে যায়), ০ = প্রায় স্পষ্ট কিনারা
    val edge = (l.f("softness").coerceIn(0f, 1f) * 0.5f).coerceAtLeast(0.002f)
    // Pivot Point: লেয়ার বক্সের ভেতরে (০..১) — চালু থাকলে সব রেখা এই বিন্দুকে কেন্দ্র করে কোণে ঘোরে;
    // বন্ধ থাকলে প্রতিটি রেখা নিজের কেন্দ্রে (আগের আচরণ)
    val pv = Offset((l.f("pivotX") - 0.5f) * lw, (l.f("pivotY") - 0.5f) * lh)
    clipRect(-lw / 2, -lh / 2, lw / 2, lh / 2) {
        for (i in 0 until n) {
            val ph = frac(t * l.f("speed") + i / n.toFloat()) // ঋণাত্মক গতিতেও ০..১
            val xc = -lw / 2 - bw + ph * (lw + bw * 2)
            withTransform({ rotate(l.f("angle"), if (custom) pv else Offset(xc, 0f)) }) {
                drawRect(
                    Brush.horizontalGradient(
                        0f to Color.Transparent, edge to c.copy(alpha = strength),
                        (1f - edge) to c.copy(alpha = strength), 1f to Color.Transparent,
                        startX = xc - bw / 2, endX = xc + bw / 2,
                    ),
                    Offset(xc - bw / 2, -lh * 1.5f), Size(bw, lh * 3f),
                )
            }
        }
    }
}
