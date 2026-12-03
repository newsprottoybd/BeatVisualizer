package com.beatviz.app.model

import com.beatviz.app.audio.FrameData
import com.google.gson.Gson

/** প্রতিটি লেয়ারের ধরন। নতুন ধরন যোগ করতে: এখানে + LayerSpecs + Renderer। */
enum class LayerType(val label: String) {
    IMAGE("ছবি / ব্যাকগ্রাউন্ড"),
    SHAPE("শেপ / কার্ড"),
    TEXT("টেক্সট"),
    TIME_TEXT("সময়"),
    PROGRESS_BAR("প্রোগ্রেস বার"),
    WAVE_BARS("ওয়েভ বার"),
    WAVE_LINE("ওয়েভ লাইন"),
    SPECTRUM_BARS("স্পেকট্রাম বার"),
    CIRCLE_SPECTRUM("সার্কুলার স্পেকট্রাম"),
    VISUALIZER("ভিজ্যুয়ালাইজার (রিং/ত্রিভুজ/X/লাইন)"),
    DOT_VIZ("Music Visualizer – Dot"),
    RIPPLE_VIZ("Beat Ripple – ঢেউ রিং"),
    DOT_GRID("Dot Grid – ডট ম্যাট্রিক্স"),
    BEAT_FLASH("Beat Flash – বিটে ফ্ল্যাশ"),
    SCAN_DASH("Scan Dash – চলমান আলোর দাগ"),
    SPINNING_IMAGE("ঘূর্ণায়মান লোগো"),
    PARTICLES("পার্টিকেল"),
    GLOW_EDGES("এজ (Edge)"),
    LIGHT_STREAKS("আলোর রেখা (Light Streak)"),
    BLUR_EFFECT("ব্লার / গ্লো ইফেক্ট"),
    MOTION_BLUR("মোশন ব্লার (বিটে)"),
}

/** মিউজিকের কোন অংশ থেকে সিগন্যাল নেওয়া হবে। */
enum class AudioSource(val label: String) {
    LEVEL("ভলিউম"), BASS("বেস"), MID("মিড"), TREBLE("ট্রেবল"), BEAT("বিট");

    fun value(f: FrameData): Float = when (this) {
        LEVEL -> f.level
        BASS -> f.bass
        MID -> f.mid
        TREBLE -> f.treble
        BEAT -> f.beat
    }
}

/** সিগন্যাল লেয়ারের কোন বৈশিষ্ট্যে প্রভাব ফেলবে। */
enum class Target(val label: String, val min: Float, val max: Float) {
    SCALE("স্কেল (জুম)", -0.5f, 0.5f),
    ROTATION("ঘূর্ণন (ডিগ্রি)", -90f, 90f),
    OPACITY("স্বচ্ছতা", -1f, 1f),
    OFFSET_X("অনুভূমিক সরণ", -0.2f, 0.2f),
    OFFSET_Y("উল্লম্ব সরণ", -0.2f, 0.2f),
}

/** একটি "অডিও রিঅ্যাকশন": source * amount → target এ যোগ হয়। */
data class Reaction(
    val source: AudioSource = AudioSource.BEAT,
    val target: Target = Target.SCALE,
    val amount: Float = 0.05f,
)

/** টাইম-ভিত্তিক অ্যানিমেশনের ধরন (গানের তাল ছাড়াই চলে; যেকোনো লেয়ারে দেওয়া যায়)। */
enum class AnimType(val label: String) {
    NONE("নেই"), PULSE("পালস"), SPIN("ঘূর্ণন"), FLOAT("ভাসা"), SWAY("দোল"),
    WOBBLE("দুলুনি"), BLINK("ব্লিংক"), BOUNCE("লাফ"), ORBIT("চক্কর"),
}

/** speed = প্রতি সেকেন্ডে কত চক্র (ঋণাত্মক = উল্টো দিক), amount = প্রভাবের পরিমাণ ০..১। */
data class LayerAnim(
    val type: AnimType = AnimType.NONE,
    val speed: Float = 1f,
    val amount: Float = 0.5f,
    /** গানের তালে তীব্রতা কতটা বাড়বে (০ = গান নির্ভর নয়)। */
    val boost: Float = 0f,
    val source: AudioSource = AudioSource.BEAT,
)

/** শেপ/ছবির ভেতরের (ফিল/কনটেন্ট) অ্যানিমেশনের ধরন। প্রতিটি শেপ/ছবিতে যত খুশি, যেকোনো মিশ্রণে যোগ করা যায়। */
enum class InnerAnimType(val label: String) {
    SHIMMER("আলোর ঝলক"), COLOR_CYCLE("রং বদল"), BREATHE("শ্বাস (দপদপ)"), RIPPLE("ঢেউ"),
    STRIPES("চলমান ডোরা"), SPIN_GRADIENT("ঘূর্ণায়মান গ্র্যাডিয়েন্ট"), ZOOM("ভেতরে জুম (ছবি)"), PAN("ভেতরে সরণ (ছবি)"),
}

/** শেপ/ছবির বর্ডারের অ্যানিমেশনের ধরন। */
enum class BorderAnimType(val label: String) {
    GLOW_PULSE("গ্লো পালস"), COLOR_CYCLE("রং বদল"), MARCH("চলমান ড্যাশ"), TRAVEL("ঘুরন্ত আলো"),
    THICKNESS("পুরুত্ব পালস"), BLINK("ব্লিংক"),
}

/**
 * ভেতরের বা বর্ডারের একটি অ্যানিমেশন। [type] নাম (InnerAnimType/BorderAnimType-এর name) — তালিকার ধরন অনুযায়ী পড়া হয়।
 * speed = চক্র/সেকেন্ড (ঋণাত্মক = উল্টো), amount = তীব্রতা ০..১, color = অ্যানিমেশনের রং, width = বর্ডার অ্যানিমেশনের পুরুত্ব,
 * boost = গানের (source) তালে তীব্রতা কতটা বাড়বে (০ = গান নির্ভর নয়)।
 */
data class FxAnim(
    val type: String,
    val speed: Float = 0.5f,
    val amount: Float = 0.6f,
    val color: String = "#FFFFFF",
    val width: Float = 4f,
    val source: AudioSource = AudioSource.BEAT,
    val boost: Float = 0f,
)

/**
 * একটি Layer। x,y = কেন্দ্র (ক্যানভাসের ০..১ অনুপাত), w,h = প্রস্থ/উচ্চতার অনুপাত।
 * props = ধরন-নির্দিষ্ট সেটিংস (সব String হিসেবে, JSON-friendly)।
 */
data class Layer(
    val id: String,
    val type: LayerType,
    val name: String,
    val visible: Boolean = true,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val w: Float = 0.5f,
    val h: Float = 0.5f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val props: Map<String, String> = emptyMap(),
    val reactions: List<Reaction> = emptyList(),
    val anim: LayerAnim = LayerAnim(),
    /** শেপ/ছবির ভেতরের অ্যানিমেশনের তালিকা (সংখ্যা ব্যবহারকারী ঠিক করেন; প্রতি লেয়ারে আলাদা)। */
    val innerAnims: List<FxAnim> = emptyList(),
    /** শেপ/ছবির বর্ডার অ্যানিমেশনের তালিকা (সংখ্যা ব্যবহারকারী ঠিক করেন; প্রতি লেয়ারে আলাদা)। */
    val borderAnims: List<FxAnim> = emptyList(),
)

data class Template(
    val id: String,
    val name: String,
    val width: Int = 1280,
    val height: Int = 720,
    val builtin: Boolean = false,
    val layers: List<Layer> = emptyList(),
)

// ---- প্রপার্টি অ্যাক্সেস হেল্পার (ডিফল্ট মান LayerSpecs থেকে আসে) ----
fun Layer.s(key: String): String = props[key] ?: LayerSpecs.default(type, key)
fun Layer.f(key: String): Float = s(key).toFloatOrNull() ?: 0f
fun Layer.b(key: String): Boolean = s(key) == "true"

object TemplateJson {
    private val gson = Gson()
    fun toJson(t: Template): String = gson.toJson(t)
    @Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
    fun fromJson(json: String): Template {
        val t = gson.fromJson(json, Template::class.java)
        // Gson কোনো ফিল্ড না পেলে null দিতে পারে; নিরাপদ করে নিচ্ছি।
        return t.copy(
            layers = (t.layers ?: emptyList()).map {
                it.copy(
                    props = it.props ?: emptyMap(),
                    reactions = it.reactions ?: emptyList(),
                    anim = it.anim ?: LayerAnim(),
                    innerAnims = it.innerAnims ?: emptyList(),
                    borderAnims = it.borderAnims ?: emptyList(),
                )
            }
        )
    }
}
