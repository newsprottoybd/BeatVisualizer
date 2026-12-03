package com.beatviz.app.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap

/**
 * ছবির দৃশ্যমান (অস্বচ্ছ) অংশের বাইরের রেখা (কনট্যুর) বের করে — বর্ডার অ্যানিমেশন যাতে স্বচ্ছ/অদৃশ্য অংশে না গিয়ে
 * শুধু ছবির দৃশ্যমান অংশের সীমানা বরাবর চলে। ছোট গ্রিডে (≈১১২px) হিসাব হয় এবং ফলাফল ক্যাশ হয়, তাই দ্রুত।
 * ফলাফল: কনট্যুরের তালিকা, প্রতিটি [x0,y0,x1,y1,…] — লেয়ার বক্সের ০..১ স্থানাঙ্কে। খালি তালিকা = পুরো ছবিই দৃশ্যমান
 * (তখন সাধারণ আয়ত/বৃত্ত পাথ ব্যবহার হয়)।
 */
object MaskOutline {
    private val cache = HashMap<String, List<FloatArray>>()
    private const val G = 112
    private const val ALPHA_MIN = 40

    fun get(key: String, img: ImageBitmap, layerAspect: Float, fit: Boolean, mirror: Boolean, circle: Boolean): List<FloatArray> {
        val k = "$key|$fit|$mirror|$circle|${(layerAspect * 100).toInt()}"
        cache[k]?.let { return it }
        val r = runCatching { compute(img, layerAspect, fit, mirror, circle) }.getOrDefault(emptyList())
        if (cache.size > 48) cache.clear()
        cache[k] = r
        return r
    }

    private fun compute(img: ImageBitmap, la: Float, fit: Boolean, mirror: Boolean, circle: Boolean): List<FloatArray> {
        val gw: Int
        val gh: Int
        if (la >= 1f) { gw = G; gh = (G / la).toInt().coerceAtLeast(8) } else { gh = G; gw = (G * la).toInt().coerceAtLeast(8) }
        val src = img.asAndroidBitmap()
        val bm = Bitmap.createBitmap(gw, gh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bm)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val ia = src.width.toFloat() / src.height
        var sl = 0; var st = 0; var sr = src.width; var sb = src.height
        var dl = 0f; var dt = 0f; var dr = gw.toFloat(); var db = gh.toFloat()
        if (fit) {
            if (ia > la) { val dh = gw / ia; dt = (gh - dh) / 2f; db = dt + dh } else { val dw = gh * ia; dl = (gw - dw) / 2f; dr = dl + dw }
        } else {
            if (ia > la) { val sw = (src.height * la).toInt(); sl = (src.width - sw) / 2; sr = sl + sw }
            else { val sh = (src.width / la).toInt(); st = (src.height - sh) / 2; sb = st + sh }
        }
        val srcRect = android.graphics.Rect(sl, st, sr, sb)
        val dst = RectF(dl, dt, dr, db)
        if (circle) {
            c.clipPath(android.graphics.Path().apply { addOval(RectF(0f, 0f, gw.toFloat(), gh.toFloat()), android.graphics.Path.Direction.CW) })
        }
        if (mirror) {
            c.save(); c.clipRect(0f, 0f, gw / 2f, gh.toFloat()); c.drawBitmap(src, srcRect, dst, paint); c.restore()
            c.save(); c.clipRect(gw / 2f, 0f, gw.toFloat(), gh.toFloat()); c.scale(-1f, 1f, gw / 2f, 0f)
            c.drawBitmap(src, srcRect, dst, paint); c.restore()
        } else c.drawBitmap(src, srcRect, dst, paint)

        val px = IntArray(gw * gh)
        bm.getPixels(px, 0, gw, 0, 0, gw, gh)
        bm.recycle()
        // ১ পিক্সেল ফাঁকা বর্ডার যোগ (কিনারা ছুঁয়ে থাকা আকারেও বন্ধ কনট্যুর পেতে)
        val pw = gw + 2
        val ph = gh + 2
        val solid = BooleanArray(pw * ph)
        var allSolid = true
        for (y in 0 until gh) for (x in 0 until gw) {
            val s = ((px[y * gw + x] ushr 24) and 0xFF) >= ALPHA_MIN
            solid[(y + 1) * pw + (x + 1)] = s
            if (!s) {
                if (!circle) allSolid = false
                else {
                    val nx = (x + 0.5f - gw / 2f) / (gw / 2f)
                    val ny = (y + 0.5f - gh / 2f) / (gh / 2f)
                    if (nx * nx + ny * ny <= 0.85f) allSolid = false
                }
            }
        }
        if (allSolid) return emptyList()

        // পিক্সেল-কিনারার দিকনির্দেশিত edge → বন্ধ লুপ
        val vw = pw + 1
        val out1 = IntArray(vw * (ph + 1)) { -1 }
        val out2 = IntArray(vw * (ph + 1)) { -1 }
        fun addEdge(ax: Int, ay: Int, bx: Int, by: Int) {
            val a = ay * vw + ax
            val b = by * vw + bx
            if (out1[a] == -1) out1[a] = b else out2[a] = b
        }
        for (y in 0 until ph) for (x in 0 until pw) {
            if (!solid[y * pw + x]) continue
            if (y == 0 || !solid[(y - 1) * pw + x]) addEdge(x, y, x + 1, y)
            if (x == pw - 1 || !solid[y * pw + x + 1]) addEdge(x + 1, y, x + 1, y + 1)
            if (y == ph - 1 || !solid[(y + 1) * pw + x]) addEdge(x + 1, y + 1, x, y + 1)
            if (x == 0 || !solid[y * pw + x - 1]) addEdge(x, y + 1, x, y)
        }
        val loops = ArrayList<FloatArray>()
        for (start in out1.indices) {
            while (out1[start] != -1 || out2[start] != -1) {
                val pts = ArrayList<Int>()
                var cur = start
                do {
                    pts += cur
                    val e = if (out1[cur] != -1) out1[cur].also { out1[cur] = -1 } else if (out2[cur] != -1) out2[cur].also { out2[cur] = -1 } else break
                    cur = e
                } while (cur != start)
                simplify(pts, vw)?.let { loops += smooth(it, vw, gw, gh) }
            }
        }
        return loops
    }

    /** একই দিকে চলা ধাপগুলো মিলিয়ে কোণের বিন্দুগুলো রাখে; খুব ছোট (দাগ) লুপ বাদ। */
    private fun simplify(pts: List<Int>, vw: Int): List<Int>? {
        if (pts.size < 4) return null
        val n = pts.size
        val keep = ArrayList<Int>()
        for (i in 0 until n) {
            val p = pts[(i + n - 1) % n]; val c = pts[i]; val q = pts[(i + 1) % n]
            val d1x = c % vw - p % vw; val d1y = c / vw - p / vw
            val d2x = q % vw - c % vw; val d2y = q / vw - c / vw
            if (d1x != d2x || d1y != d2y) keep += c
        }
        return if (keep.size < 6) null else keep
    }

    /** কোণ গোল করা (Chaikin ×২) এবং ০..১ স্থানাঙ্কে রূপান্তর। */
    private fun smooth(v: List<Int>, vw: Int, gw: Int, gh: Int): FloatArray {
        var xs = FloatArray(v.size) { v[it] % vw - 1f }
        var ys = FloatArray(v.size) { v[it] / vw - 1f }
        repeat(2) {
            val n = xs.size
            val nx = FloatArray(n * 2)
            val ny = FloatArray(n * 2)
            for (i in 0 until n) {
                val j = (i + 1) % n
                nx[2 * i] = 0.75f * xs[i] + 0.25f * xs[j]; ny[2 * i] = 0.75f * ys[i] + 0.25f * ys[j]
                nx[2 * i + 1] = 0.25f * xs[i] + 0.75f * xs[j]; ny[2 * i + 1] = 0.25f * ys[i] + 0.75f * ys[j]
            }
            xs = nx; ys = ny
        }
        val out = FloatArray(xs.size * 2)
        for (i in xs.indices) {
            out[2 * i] = (xs[i] / gw).coerceIn(0f, 1f)
            out[2 * i + 1] = (ys[i] / gh).coerceIn(0f, 1f)
        }
        return out
    }
}
