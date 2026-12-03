package com.beatviz.app.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp
import com.beatviz.app.model.Layer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * ক্যানভাসে নির্বাচিত লেয়ারের কন্ট্রোল: ৮টি রিসাইজ হ্যান্ডেল, ১টি রোটেশন হ্যান্ডেল, স্মার্ট গাইড।
 * সব হিসাব ক্যানভাসের পিক্সেল স্থানাঙ্কে; Layer-এর x,y,w,h ০..১ অনুপাতে, তাই W,H দিয়ে গুণ/ভাগ করা হয়।
 */
enum class Handle { NONE, MOVE, ROTATE, TL, T, TR, R, BR, B, BL, L }

/** টানার সময় দেখানো গাইড লাইন (ক্যানভাস পিক্সেলে): xs = উল্লম্ব লাইনের x, ys = অনুভূমিক লাইনের y। */
class Guides(val xs: List<Float>, val ys: List<Float>)

class GizmoResult(val layer: Layer, val guides: Guides?)

private val RESIZE_HANDLES = listOf(Handle.TL, Handle.TR, Handle.BR, Handle.BL, Handle.T, Handle.R, Handle.B, Handle.L)

private fun rad(deg: Float): Float = (deg * PI / 180.0).toFloat()

/** ক্যানভাস পিক্সেল → লেয়ারের নিজস্ব (কেন্দ্র-মূল, ঘোরানো) স্থানাঙ্ক। */
fun toLocal(l: Layer, W: Float, H: Float, p: Offset): Offset {
    val a = rad(-l.rotation)
    val dx = p.x - l.x * W
    val dy = p.y - l.y * H
    return Offset(dx * cos(a) - dy * sin(a), dx * sin(a) + dy * cos(a))
}

/** লেয়ারের নিজস্ব স্থানাঙ্ক → ক্যানভাস পিক্সেল। */
fun toCanvas(l: Layer, W: Float, H: Float, q: Offset): Offset {
    val a = rad(l.rotation)
    return Offset(l.x * W + q.x * cos(a) - q.y * sin(a), l.y * H + q.x * sin(a) + q.y * cos(a))
}

fun containsPoint(l: Layer, W: Float, H: Float, p: Offset): Boolean {
    val q = toLocal(l, W, H, p)
    return abs(q.x) <= l.w * W / 2f && abs(q.y) <= l.h * H / 2f
}

/** (x,y) বিন্দুতে থাকা দৃশ্যমান লেয়ারগুলোর মধ্যে সবচেয়ে ছোট ক্ষেত্রফলেরটি (ছোট লেয়ার বড়র নিচে ঢাকা পড়ে না)। */
fun topLayerAt(layers: List<Layer>, W: Float, H: Float, p: Offset): Layer? =
    layers.filter {
        it.visible && it.type != com.beatviz.app.model.LayerType.BLUR_EFFECT &&
            it.type != com.beatviz.app.model.LayerType.MOTION_BLUR && containsPoint(it, W, H, p)
    }.minByOrNull { it.w * it.h }

private fun handleLocal(h: Handle, hw: Float, hh: Float): Offset = when (h) {
    Handle.TL -> Offset(-hw, -hh)
    Handle.T -> Offset(0f, -hh)
    Handle.TR -> Offset(hw, -hh)
    Handle.R -> Offset(hw, 0f)
    Handle.BR -> Offset(hw, hh)
    Handle.B -> Offset(0f, hh)
    Handle.BL -> Offset(-hw, hh)
    Handle.L -> Offset(-hw, 0f)
    else -> Offset.Zero
}

/**
 * রোটেশন হ্যান্ডেলের অবস্থান (লেয়ারের নিজস্ব স্থানাঙ্কে)। সাধারণত ওপরে; ক্যানভাসের বাইরে পড়লে নিচে বা ভেতরে।
 */
private fun rotHandleLocal(l: Layer, W: Float, H: Float, hh: Float, off: Float): Offset {
    fun inside(o: Offset): Boolean {
        val c = toCanvas(l, W, H, o)
        return c.x in 0f..W && c.y in 0f..H
    }
    val up = Offset(0f, -hh - off)
    if (inside(up)) return up
    val down = Offset(0f, hh + off)
    if (inside(down)) return down
    return Offset(0f, -hh + off)
}

/** টাচ বিন্দু p কোন হ্যান্ডেলের ওপর (না থাকলে NONE)। [touch] = টাচ ব্যাসার্ধ (px)। */
fun hitHandle(l: Layer, W: Float, H: Float, p: Offset, touch: Float, rotOff: Float): Handle {
    val hw = l.w * W / 2f
    val hh = l.h * H / 2f
    // ছোট লেয়ারে হ্যান্ডেলগুলো একে অপরকে ঢেকে না ফেলে — টাচ এলাকা ছোট করি
    val r = if (min(hw, hh) * 2f < touch * 3f) touch * 0.6f else touch
    val rc = toCanvas(l, W, H, rotHandleLocal(l, W, H, hh, rotOff))
    if ((rc - p).getDistance() <= touch) return Handle.ROTATE
    for (h2 in RESIZE_HANDLES) {
        val c = toCanvas(l, W, H, handleLocal(h2, hw, hh))
        if ((c - p).getDistance() <= r) return h2
    }
    return Handle.NONE
}

// ------------------------------------------------------------------ স্মার্ট গাইড
private class Snap(val shift: Float, val line: Float)

private fun snap(cands: FloatArray, targets: List<Float>, thr: Float): Snap? {
    var best: Snap? = null
    var bd = thr
    for (c in cands) for (t in targets) {
        val d = t - c
        if (abs(d) < bd) { bd = abs(d); best = Snap(d, t) }
    }
    return best
}

/** ঘোরানো লেয়ারের চারপাশের অক্ষ-সমান্তরাল বক্সের অর্ধ-মাপ। */
private fun halfExtents(l: Layer, W: Float, H: Float): Offset {
    val a = rad(l.rotation)
    val hw = l.w * W / 2f
    val hh = l.h * H / 2f
    return Offset(abs(hw * cos(a)) + abs(hh * sin(a)), abs(hw * sin(a)) + abs(hh * cos(a)))
}

/** স্ন্যাপ-টার্গেট: ক্যানভাসের ধার/মাঝ + অন্য লেয়ারগুলোর ধার/মাঝ। */
private fun targets(others: List<Layer>, W: Float, H: Float, horizontal: Boolean): List<Float> {
    val out = ArrayList<Float>()
    val full = if (horizontal) W else H
    out.add(0f); out.add(full / 2f); out.add(full)
    for (o in others) {
        val he = halfExtents(o, W, H)
        if (horizontal) {
            val c = o.x * W
            out.add(c - he.x); out.add(c); out.add(c + he.x)
        } else {
            val c = o.y * H
            out.add(c - he.y); out.add(c); out.add(c + he.y)
        }
    }
    return out
}

/** সরানো: [delta] = টানার শুরু থেকে এখন পর্যন্ত মোট সরণ (px)। */
fun applyMove(start: Layer, delta: Offset, W: Float, H: Float, others: List<Layer>, thr: Float): GizmoResult {
    var cx = start.x * W + delta.x
    var cy = start.y * H + delta.y
    val he = halfExtents(start, W, H)
    val gx = ArrayList<Float>()
    val gy = ArrayList<Float>()
    snap(floatArrayOf(cx - he.x, cx, cx + he.x), targets(others, W, H, true), thr)?.let { cx += it.shift; gx.add(it.line) }
    snap(floatArrayOf(cy - he.y, cy, cy + he.y), targets(others, W, H, false), thr)?.let { cy += it.shift; gy.add(it.line) }
    return GizmoResult(start.copy(x = cx / W, y = cy / H), if (gx.isEmpty() && gy.isEmpty()) null else Guides(gx, gy))
}

/**
 * রিসাইজ: কোণের হ্যান্ডেলে অনুপাত ঠিক রেখে, ধারের হ্যান্ডেলে এক দিকে। বিপরীত ধার/কোণ স্থির থাকে।
 * লেয়ার ঘোরানো না থাকলে নড়া ধার স্মার্ট গাইডে স্ন্যাপ করে।
 */
fun applyResize(start: Layer, h: Handle, p: Offset, W: Float, H: Float, others: List<Layer>, thr: Float): GizmoResult {
    val hw = max(start.w * W / 2f, 1f)
    val hh = max(start.h * H / 2f, 1f)
    val sx = when (h) { Handle.TL, Handle.L, Handle.BL -> -1; Handle.TR, Handle.R, Handle.BR -> 1; else -> 0 }
    val sy = when (h) { Handle.TL, Handle.T, Handle.TR -> -1; Handle.BL, Handle.B, Handle.BR -> 1; else -> 0 }
    val minPx = 12f
    val q = toLocal(start, W, H, p)
    var newW = if (sx != 0) max(minPx, sx * q.x + hw) else 2f * hw
    var newH = if (sy != 0) max(minPx, sy * q.y + hh) else 2f * hh
    val corner = sx != 0 && sy != 0
    if (corner) {
        val s = max(minPx / (2f * hw), max(minPx / (2f * hh), ((newW / (2f * hw)) + (newH / (2f * hh))) / 2f))
        newW = 2f * hw * s
        newH = 2f * hh * s
    }

    var gx: Float? = null
    var gy: Float? = null
    if (abs(start.rotation) < 0.01f) {
        val ax = start.x * W - sx * hw   // স্থির ধারের x
        val ay = start.y * H - sy * hh
        val tx = targets(others, W, H, true)
        val ty = targets(others, W, H, false)
        if (corner) {
            val sn = snap(floatArrayOf(ax + sx * newW), tx, thr)
            if (sn != null) {
                newW = max(minPx, sx * (sn.line - ax))
                val s = newW / (2f * hw)
                newH = 2f * hh * s
                gx = sn.line
            } else {
                val sy2 = snap(floatArrayOf(ay + sy * newH), ty, thr)
                if (sy2 != null) {
                    newH = max(minPx, sy * (sy2.line - ay))
                    val s = newH / (2f * hh)
                    newW = 2f * hw * s
                    gy = sy2.line
                }
            }
        } else {
            if (sx != 0) snap(floatArrayOf(ax + sx * newW), tx, thr)?.let { newW = max(minPx, sx * (it.line - ax)); gx = it.line }
            if (sy != 0) snap(floatArrayOf(ay + sy * newH), ty, thr)?.let { newH = max(minPx, sy * (it.line - ay)); gy = it.line }
        }
    }

    val cl = Offset(
        if (sx != 0) -sx * hw + sx * newW / 2f else 0f,
        if (sy != 0) -sy * hh + sy * newH / 2f else 0f,
    )
    val c = toCanvas(start, W, H, cl)
    val g = if (gx == null && gy == null) null else Guides(listOfNotNull(gx), listOfNotNull(gy))
    return GizmoResult(start.copy(x = c.x / W, y = c.y / H, w = newW / W, h = newH / H), g)
}

/** ঘোরানো: আঙুলের দিকে হ্যান্ডেল মুখ করে; ০/±৪৫/±৯০/±১৩৫/১৮০° এর কাছে স্ন্যাপ করে। */
fun applyRotate(start: Layer, p: Offset, W: Float, H: Float): GizmoResult {
    val ang = atan2(p.y - start.y * H, p.x - start.x * W) * 180f / PI.toFloat() + 90f
    var r = ((ang % 360f) + 360f) % 360f
    if (r > 180f) r -= 360f
    for (t in floatArrayOf(-180f, -135f, -90f, -45f, 0f, 45f, 90f, 135f, 180f)) {
        if (abs(r - t) < 4f) { r = t; break }
    }
    return GizmoResult(start.copy(rotation = r), null)
}

// ------------------------------------------------------------------ আঁকা
private val ACCENT = Color(0xFF00E5FF)
private val GUIDE = Color(0xFFFF2BD6)

/** নির্বাচিত লেয়ারের বক্স + হ্যান্ডেল আঁকে; [guides] থাকলে গোলাপি গাইড লাইনও। */
fun DrawScope.drawGizmo(l: Layer?, guides: Guides?, rotOffDp: Float) {
    val W = size.width
    val H = size.height
    if (l != null) {
        val hw = l.w * W / 2f
        val hh = l.h * H / 2f
        val hr = 5.dp.toPx()
        val rotOff = rotOffDp.dp.toPx()
        val hp = rotHandleLocal(l, W, H, hh, rotOff)
        val edgeY = if (hp.y > hh) hh else -hh
        withTransform({
            translate(l.x * W, l.y * H)
            rotate(l.rotation, Offset.Zero)
        }) {
            drawRect(
                ACCENT, Offset(-hw, -hh), Size(hw * 2f, hh * 2f),
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
            )
            // রোটেশন হ্যান্ডেল ও সংযোগ লাইন
            drawLine(ACCENT, Offset(0f, edgeY), hp, strokeWidth = 1.dp.toPx())
            drawCircle(Color.White, hr * 1.3f, hp)
            drawCircle(ACCENT, hr * 1.3f, hp, style = Stroke(1.5.dp.toPx()))
            // ৮টি রিসাইজ হ্যান্ডেল
            for (h in RESIZE_HANDLES) {
                val c = handleLocal(h, hw, hh)
                val tl = Offset(c.x - hr, c.y - hr)
                drawRect(Color.White, tl, Size(hr * 2f, hr * 2f))
                drawRect(ACCENT, tl, Size(hr * 2f, hr * 2f), style = Stroke(1.5.dp.toPx()))
            }
        }
    }
    if (guides != null) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        for (x in guides.xs) drawLine(GUIDE, Offset(x, 0f), Offset(x, H), strokeWidth = 1.dp.toPx(), pathEffect = dash)
        for (y in guides.ys) drawLine(GUIDE, Offset(0f, y), Offset(W, y), strokeWidth = 1.dp.toPx(), pathEffect = dash)
    }
}

/** UI-তে রোটেশন হ্যান্ডেলের দূরত্ব (dp) — আঁকা ও টাচ-পরীক্ষায় একই মান। */
const val ROTATE_HANDLE_OFFSET_DP = 28f
