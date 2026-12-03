package com.beatviz.app.data

import android.content.Context
import android.graphics.BitmapFactory
import com.beatviz.app.model.AudioSource.BEAT
import com.beatviz.app.model.AnimType
import com.beatviz.app.model.Layer
import com.beatviz.app.model.LayerAnim
import com.beatviz.app.model.LayerType
import com.beatviz.app.model.Reaction
import com.beatviz.app.model.Target
import com.beatviz.app.model.Template
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * অ্যাপের ডিফল্ট টেমপ্লেট — "ভয়েস নোট কার্ড" (visualizer_961.viz-এর scene.json)।
 *
 * ছবিগুলো `assets/default/` ফোল্ডারে APK-র ভেতরে থাকে; প্রথমবার চালুর সময় অ্যাপের নিজস্ব
 * ফোল্ডারে (`files/assets/default/`) কপি হয়, কারণ রেন্ডারার ছবি ফাইল-পাথ থেকে পড়ে।
 *
 * প্রতিটি লেয়ার আলাদা, তাই এডিটরের "লেয়ার" ট্যাবে প্রত্যেকটি আলাদাভাবে নির্বাচন/প্রিভিউ/এডিট করা যায়,
 * এবং [LayerLibrary]-তে প্রত্যেকটি আলাদা এন্ট্রি হিসেবে থাকে — যেকোনো টেমপ্লেটে আবার ব্যবহার করা যায়।
 */
object DefaultTemplate {
    const val ID = "builtin_voice_note"

    private val ASSETS = listOf("bg.jpg", "vn.png", "logo.jpg")

    /** assets/default ফোল্ডারের ফাইল → files/assets/default (না থাকলে বা মাপ আলাদা হলে কপি করে)। */
    private fun install(ctx: Context): File {
        val dir = File(ctx.filesDir, "assets/default").apply { mkdirs() }
        for (name in ASSETS) {
            val out = File(dir, name)
            runCatching {
                ctx.assets.open("default/$name").use { input ->
                    val bytes = input.readBytes()
                    if (!out.exists() || out.length() != bytes.size.toLong()) out.writeBytes(bytes)
                }
            }
        }
        return dir
    }

    /**
     * ডিফল্ট টেমপ্লেট = `assets/default/voice_card.viz`-এর scene.json থেকে [VizConverter] দিয়ে হুবহু রূপান্তর
     * (সব কম্পোজিশন/লেয়ার/মাস্ক/টিন্ট/ইফেক্ট)। ফাইল ইম্পোর্টের সময়ও একই কনভার্টার চলে, তাই দুটো একই।
     * কোনো কারণে ব্যর্থ হলে আগের হাতে-বানানো টেমপ্লেটে ফিরে যায়।
     */
    @Volatile private var cached: Template? = null

    fun create(ctx: Context): Template {
        cached?.let { return it }
        val t = runCatching { fromViz(ctx) }.getOrNull() ?: createLegacy(ctx)
        cached = t
        return t
    }

    /** "＋ লেয়ার" মেনুতে দেখানো নাম। */
    const val VOICE_CARD_LABEL = "[কপি] ভয়েস কার্ড · VN"

    /**
     * ডিফল্ট টেমপ্লেটের "[কপি] ভয়েস কার্ড · vn" লেয়ারটি হুবহু (একই ছবি, আকার, কালার-কি, রঙের গুণ ও অন্য প্রপার্টি)
     * নতুন আইডিসহ ফেরত দেয়, যাতে যেকোনো টেমপ্লেটে বসানো যায়। মূল লেয়ারটি ডিফল্ট টেমপ্লেটে লুকানো ও সহায়ক-মাস্কে বাঁধা;
     * সেই মাস্ক অন্য টেমপ্লেটে নেই (থাকলেও লেয়ার অদৃশ্য হয়ে যেত), তাই মাস্ক ছাড়া ও দৃশ্যমান করে দেওয়া হয়।
     * ফেরত দেওয়া লেয়ারের আঁকা-অনুপাত = ডিফল্ট টেমপ্লেটের (১২৮০×৭২০)।
     */
    fun voiceCardLayer(ctx: Context): Layer? {
        val layers = create(ctx).layers
        val src = layers.firstOrNull { it.id.endsWith("c2e2/c4e0") && it.name.startsWith("[কপি]") }
            ?: layers.firstOrNull { it.type == LayerType.IMAGE && it.name.contains("ভয়েস কার্ড") }
            ?: return null
        return src.copy(
            id = java.util.UUID.randomUUID().toString(),
            name = VOICE_CARD_LABEL,
            visible = true,
            props = src.props - "mask" - "maskInvert",
        )
    }

    private fun fromViz(ctx: Context): Template {
        val dir = File(ctx.filesDir, "assets/default").apply { mkdirs() }
        val zipBytes = ctx.assets.open("default/voice_card.viz").use { it.readBytes() }
        val files = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
            var e = zip.nextEntry
            while (e != null) {
                if (!e.isDirectory) files[File(e.name).name] = zip.readBytes()
                e = zip.nextEntry
            }
        }
        val scene = VizConverter.findScene(files) ?: error("scene.json নেই")
        val sink = VizAssetSink { name, bytes ->
            val out = File(dir, name)
            if (!out.exists() || out.length() != bytes.size.toLong()) out.writeBytes(bytes)
            out.absolutePath
        }
        val dims: (ByteArray) -> Pair<Int, Int>? = { bytes ->
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
        }
        return VizConverter.convert(
            sceneJson = String(files.getValue(scene), Charsets.UTF_8), files = files, sink = sink, dims = dims,
            id = ID, name = "ভয়েস নোট কার্ড (ডিফল্ট)", builtin = true,
        ).template
    }

    private fun createLegacy(ctx: Context): Template {
        val dir = install(ctx)
        fun path(n: String) = File(dir, n).absolutePath

        fun L(
            id: String, type: LayerType, name: String,
            x: Float = 0.5f, y: Float = 0.5f, w: Float = 1f, h: Float = 1f,
            props: Map<String, String> = emptyMap(), react: List<Reaction> = emptyList(),
            opacity: Float = 1f, anim: LayerAnim = LayerAnim(),
        ) = Layer(
            id = id, type = type, name = name, visible = true,
            x = x, y = y, w = w, h = h, rotation = 0f, opacity = opacity,
            props = props, reactions = react, anim = anim,
        )

        // টেক্সটের সাধারণ সেটিংস: সব টেক্সট কার্ডের ভেতরে, মাঝ-সারিবদ্ধ
        fun textProps(vararg extra: Pair<String, String>) =
            mapOf("align" to "center", "bold" to "false") + extra

        return Template(
            id = ID, name = "ভয়েস নোট কার্ড (ডিফল্ট)", width = 1280, height = 720, builtin = true,
            layers = listOf(
                // ১. ব্যাকগ্রাউন্ড — মিরর করা ছবি, বিটে সামান্য জুম
                L(
                    "dv_bg", LayerType.IMAGE, "ব্যাকগ্রাউন্ড ছবি",
                    props = mapOf("src" to path("bg.jpg"), "fit" to "crop"),
                    react = listOf(Reaction(BEAT, Target.SCALE, 0.03f)),
                ),
                // ২–৩. ঘূর্ণায়মান আলোর রেখা — কার্ডের আকৃতি দিয়ে মাস্ক করা (Avee-র মতোই কার্ডের পেছনে)
                L(
                    "dv_edge1", LayerType.SHAPE, "লাল আলোর রেখা",
                    w = 0.008f, h = 1.6f,
                    props = mapOf("shape" to "rect", "fill" to "#FF0000", "fillAlpha" to "1", "mask" to "dv_card"),
                    anim = LayerAnim(AnimType.SPIN, 0.06f, 0.5f),
                ),
                L(
                    "dv_edge2", LayerType.SHAPE, "সায়ান আলোর রেখা (বিটে)",
                    w = 0.008f, h = 1.6f, opacity = 0f,
                    props = mapOf("shape" to "rect", "fill" to "#00FFEE", "fillAlpha" to "1", "mask" to "dv_card"),
                    react = listOf(Reaction(BEAT, Target.OPACITY, 0.9f)),
                    anim = LayerAnim(AnimType.SPIN, -0.06f, 0.5f),
                ),
                // ৪. কার্ডের ডান প্রান্তের গোল লোগো — কার্ডের কালো মাইক-বৃত্ত স্বচ্ছ হওয়ায় নিচ থেকে দেখা যায়
                L(
                    "dv_logo", LayerType.SPINNING_IMAGE, "গোল লোগো",
                    x = 0.7f, y = 0.505f, w = 0.0925f, h = 0.164f,
                    props = mapOf(
                        "src" to path("logo.jpg"), "ringWidth" to "0", "gap" to "0",
                        "dashed" to "false", "speed" to "0",
                    ),
                    react = listOf(Reaction(BEAT, Target.SCALE, 0.05f)),
                ),
                // ৫. ভয়েস-নোট কার্ডের ছবি (পজ আইকন + মাইক সহ); কালার-কি: কালো রং স্বচ্ছ
                L(
                    "dv_card", LayerType.IMAGE, "ভয়েস কার্ড",
                    w = 0.6f, h = 0.6f,
                    props = mapOf(
                        "src" to path("vn.png"), "fit" to "fit",
                        "keyOn" to "true", "keyColor" to "#000000", "keyTol" to "0.06",
                    ),
                ),
                // ৬. কার্ডের ভেতরের ওয়েভ — লাল থেকে নীল গ্র্যাডিয়েন্ট
                L(
                    "dv_bars", LayerType.SPECTRUM_BARS, "ওয়েভ বার",
                    x = 0.47f, y = 0.515f, w = 0.33f, h = 0.1f,
                    props = mapOf(
                        "c1" to "#FF1700", "c2" to "#1E00FF", "count" to "44",
                        "barWidth" to "0.6", "gain" to "1", "round" to "true",
                    ),
                ),
                // ৭–৮. ওপরের সারি: নাম + নম্বর
                L(
                    "dv_nick", LayerType.TEXT, "নাম",
                    x = 0.30f, y = 0.45f, w = 0.18f, h = 0.05f,
                    props = textProps("text" to "~Rizz? ", "color" to "#00DDFF", "size" to "0.030", "bold" to "true"),
                ),
                L(
                    "dv_number", LayerType.TEXT, "নম্বর",
                    x = 0.55f, y = 0.44f, w = 0.2f, h = 0.05f,
                    props = textProps("text" to "03098769102", "color" to "#1EFF00", "size" to "0.027"),
                ),
                // ৯–১০. নিচের সারি: বর্তমান সময় + মোট সময়
                L(
                    "dv_elapsed", LayerType.TIME_TEXT, "বর্তমান সময়",
                    x = 0.38f, y = 0.595f, w = 0.07f, h = 0.045f,
                    props = textProps("mode" to "elapsed", "color" to "#BCBCBC", "size" to "0.027"),
                ),
                L(
                    "dv_total", LayerType.TIME_TEXT, "মোট সময়",
                    x = 0.58f, y = 0.60f, w = 0.07f, h = 0.045f,
                    props = textProps("mode" to "total", "color" to "#BCBCBC", "size" to "0.027"),
                ),
                // ১১. ব্লার/গ্লো ইফেক্ট — নিচের সবকিছুর নরম আলো, শুধু ওপর-নিচের ধারে
                L(
                    "dv_glow", LayerType.BLUR_EFFECT, "ব্লার / গ্লো (ধারে)",
                    props = mapOf("mode" to "add", "area" to "edges", "radius" to "8", "strength" to "0.6", "edgeSize" to "0.25"),
                ),
                // ১২. মোশন ব্লার — বিটে জুম-ট্রেইল
                L(
                    "dv_motion", LayerType.MOTION_BLUR, "মোশন ব্লার (বিটে)",
                    props = mapOf("source" to "BEAT", "dir" to "zoom", "amount" to "0.8", "samples" to "6"),
                ),
            ),
        )
    }
}
