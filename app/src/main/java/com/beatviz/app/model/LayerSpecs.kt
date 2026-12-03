package com.beatviz.app.model

import java.util.UUID
import kotlin.math.min

sealed interface Kind
data object KColor : Kind
data object KText : Kind
data object KImage : Kind
data object KFont : Kind
data object KBool : Kind
data class KNum(val min: Float, val max: Float) : Kind
data class KChoice(val options: List<String>) : Kind

data class PropSpec(val key: String, val label: String, val kind: Kind, val def: String)

/**
 * প্রতিটি Layer ধরনের সম্পাদনযোগ্য প্রপার্টির তালিকা। এডিটর UI এই তালিকা থেকেই
 * স্বয়ংক্রিয়ভাবে কন্ট্রোল (স্লাইডার, কালার, ছবি বাছাই...) বানায়।
 */
object LayerSpecs {
    private fun color(k: String, l: String, d: String) = PropSpec(k, l, KColor, d)
    private fun num(k: String, l: String, min: Float, max: Float, d: String) = PropSpec(k, l, KNum(min, max), d)
    private fun bool(k: String, l: String, d: Boolean) = PropSpec(k, l, KBool, d.toString())
    private fun choice(k: String, l: String, d: String, vararg o: String) = PropSpec(k, l, KChoice(o.toList()), d)

    /** ক্যানভাসে যোগ করার মতো সব শেপ (Renderer.shapePath-এর সাথে মিল রাখতে হবে)। */
    val SHAPES = listOf(
        "rect", "rounded", "circle", "ring", "triangle", "diamond",
        "pentagon", "hexagon", "star", "heart", "arrow", "cross",
    )

    private val shapeLabels = mapOf(
        "rect" to "আয়ত", "rounded" to "গোল কোণ", "circle" to "বৃত্ত", "ring" to "রিং",
        "triangle" to "ত্রিভুজ", "diamond" to "ডায়মন্ড", "pentagon" to "পঞ্চভুজ", "hexagon" to "ষড়ভুজ",
        "star" to "তারা", "heart" to "হার্ট", "arrow" to "তীর", "cross" to "যোগ",
    )

    fun shapeLabel(key: String): String = shapeLabels[key] ?: key

    private val textCommon = listOf(
        color("color", "রং", "#FFFFFF"),
        num("size", "আকার", 0.01f, 0.3f, "0.05"),
        bool("bold", "বোল্ড", true),
        choice("align", "অ্যালাইনমেন্ট", "center", "left", "center", "right"),
        num("glow", "গ্লো", 0f, 40f, "0"),
        num("spacing", "অক্ষরের ফাঁক", 0f, 0.5f, "0"),
        PropSpec("font", "ফন্ট (TTF/OTF)", KFont, ""),
    )

    /** প্রতিটি (ইফেক্ট ছাড়া) লেয়ারে থাকা মিশ্রণ-মোড: নিচের ছবির সাথে কীভাবে মিশবে (Avee-র blendMode)। */
    private val blendSpec = choice("blend", "মিশ্রণ মোড (ব্লেন্ড)", "normal", "normal", "add", "screen", "multiply", "overlay", "softlight", "hardlight", "lighten", "darken", "dodge", "burn", "difference", "exclusion")

    /**
     * RGB স্প্লিট (ক্রোম্যাটিক অ্যাবারেশন): লেয়ারটি লাল/সবুজ/নীল চ্যানেলে ভাগ হয়ে সামান্য সরে যায়, গানের তালে (বিটে) বেশি ছিটকে আলাদা হয়।
     * "rgb" (বিটে) ও "rgbBase" (সব সময়) দুটোই ০ হলে বন্ধ। আঁকার কোড: Renderer.drawRgbSplit।
     * মানগুলো মিউজিক ভিজ্যুয়ালাইজার লেয়ারের (VISUALIZER, DOT_VIZ) সেটিংসের শেষে যুক্ত হয়।
     */
    private val rgbSpecs = listOf(
        num("rgb", "RGB স্প্লিট — গানের তালে (০ = বন্ধ)", 0f, 0.08f, "0"),
        num("rgbBase", "RGB স্প্লিট — সব সময়ের ফাঁক", 0f, 0.03f, "0"),
        choice("rgbSource", "RGB স্প্লিট কোন সাউন্ডে", "BEAT", "BEAT", "BASS", "LEVEL", "MID", "TREBLE"),
        num("rgbAngle", "স্প্লিটের দিক (ডিগ্রি)", 0f, 360f, "0"),
        num("rgbShake", "দিকের এলোমেলো কাঁপুনি (বিটে)", 0f, 1f, "1"),
    )

    private val baseSpecs: Map<LayerType, List<PropSpec>> = mapOf(
        LayerType.IMAGE to listOf(
            PropSpec("src", "ছবি", KImage, ""),
            color("c1", "গ্র্যাডিয়েন্ট উপরে (ছবি না থাকলে)", "#2B1B3D"),
            color("c2", "গ্র্যাডিয়েন্ট নিচে", "#0D0716"),
            choice("fit", "ফিট", "crop", "crop", "fit"),
            choice("mirror", "মিরর", "none", "none", "h"),
            color("tint", "টিন্ট রং", "#000000"),
            num("tintAlpha", "টিন্ট পরিমাণ", 0f, 1f, "0"),
            bool("keyOn", "কালার কি (একটি রং স্বচ্ছ করুন)", false),
            color("keyColor", "কি রং", "#000000"),
            num("keyTol", "কি সহনশীলতা", 0f, 0.5f, "0.06"),
            color("mul", "রঙের গুণ (ছবিকে এই রঙে মাল্টিপ্লাই — সাদা = অপরিবর্তিত)", "#FFFFFF"),
            choice("clip", "আকৃতি কাটা", "none", "none", "circle"),
            color("stroke", "বর্ডার রং", "#FFFFFF"),
            num("strokeWidth", "বর্ডার পুরুত্ব", 0f, 30f, "0"),
        ),
        LayerType.SHAPE to listOf(
            choice("shape", "শেপ", "rounded", *SHAPES.toTypedArray()),
            color("fill", "ফিল রং", "#00E5FF"),
            num("fillAlpha", "ফিল স্বচ্ছতা", 0f, 1f, "1"),
            color("stroke", "বর্ডার রং", "#FFFFFF"),
            num("strokeWidth", "বর্ডার পুরুত্ব", 0f, 30f, "0"),
            num("radius", "কোণ গোলাকার (রাউন্ডেড শেপে)", 0f, 1f, "0.2"),
            num("points", "তারার কোণ সংখ্যা", 3f, 12f, "5"),
        ),
        LayerType.TEXT to listOf(PropSpec("text", "লেখা", KText, "টেক্সট")) + textCommon,
        LayerType.TIME_TEXT to listOf(choice("mode", "ধরন (remainingPlain = বাকি সময় মাইনাস ছাড়া)", "elapsed", "elapsed", "remaining", "remainingPlain", "total")) + textCommon,
        LayerType.PROGRESS_BAR to listOf(
            color("track", "ট্র্যাক রং", "#33FFFFFF"),
            color("fill", "ফিল রং", "#FF2B2B"),
            bool("round", "গোলাকার প্রান্ত", true),
        ),
        LayerType.WAVE_BARS to listOf(
            color("color", "রং", "#FFFFFF"),
            num("count", "বার সংখ্যা", 8f, 160f, "64"),
            num("barWidth", "বারের প্রস্থ", 0.1f, 1f, "0.5"),
            num("gain", "সংবেদনশীলতা", 0.2f, 3f, "1"),
            bool("mirror", "মাঝ থেকে দুদিকে", true),
            bool("round", "গোলাকার", true),
            bool("idleDot", "নীরবে বিন্দু", true),
        ),
        LayerType.WAVE_LINE to listOf(
            color("color", "রং", "#00E5FF"),
            num("thickness", "পুরুত্ব", 1f, 20f, "3"),
            num("gain", "সংবেদনশীলতা", 0.2f, 3f, "1"),
            bool("fillArea", "নিচে ভরাট", false),
        ),
        LayerType.SPECTRUM_BARS to listOf(
            color("c1", "রং ১ (বাঁয়ে)", "#00E5FF"),
            color("c2", "রং ২ (ডানে)", "#FF2BD6"),
            num("count", "বার সংখ্যা", 8f, 256f, "48"),
            num("barWidth", "বারের প্রস্থ", 0.1f, 1f, "0.7"),
            num("gain", "সংবেদনশীলতা", 0.2f, 3f, "1"),
            bool("round", "গোলাকার", true),
            bool("flip", "উল্টো ক্রম (বেস ডানে)", false),
        ),
        LayerType.CIRCLE_SPECTRUM to listOf(
            color("c1", "রং ১", "#00E5FF"),
            color("c2", "রং ২", "#FF2BD6"),
            num("count", "বার সংখ্যা", 16f, 180f, "72"),
            num("inner", "ভেতরের ব্যাসার্ধ", 0.1f, 0.95f, "0.5"),
            num("barWidth", "বারের প্রস্থ", 0.2f, 1f, "0.5"),
            num("gain", "সংবেদনশীলতা", 0.2f, 3f, "1"),
            num("spin", "ঘূর্ণন গতি", -90f, 90f, "10"),
            bool("mirror", "বাঁ-ডান প্রতিসম", true),
        ),
        // সার্বজনীন ভিজ্যুয়ালাইজার: আকৃতি + রঙ + বার + আউটলাইন সবই আলাদাভাবে এডিটযোগ্য (১৭টি প্রিসেট নিচে VIZ_PRESETS)
        LayerType.VISUALIZER to listOf(
            choice("shape", "আকৃতি", "ring", "ring", "triangle", "x", "line", "wave"),
            choice("colorMode", "রঙের ধরন", "gradient", "solid", "gradient", "rainbow"),
            color("c1", "রং ১", "#00E5FF"),
            color("c2", "রং ২", "#FF2BD6"),
            num("count", "বার সংখ্যা", 8f, 220f, "72"),
            num("gain", "সংবেদনশীলতা", 0.2f, 3f, "1"),
            num("length", "বারের দৈর্ঘ্য (০ = বার নেই)", 0f, 1f, "0.3"),
            num("barWidth", "বারের প্রস্থ (রিংয়ে ২ = বার গায়ে গায়ে লাগে)", 0.1f, 2f, "0.5"),
            choice("bars", "বারের ধরন (spike = সূচালো, trefoil/star/diamond = মার্কার)", "solid", "solid", "dots", "ticks", "spike", "trefoil", "star", "diamond"),
            num("markerSize", "মার্কারের আকার (trefoil/star/diamond)", 0.01f, 0.4f, "0.1"),
            num("markerSpin", "মার্কার নিজে ঘোরা (ডিগ্রি/সেকেন্ড)", -360f, 360f, "0"),
            choice("cap", "বারের মাথা", "round", "round", "flat"),
            bool("mirror", "বার দুদিকে", false),
            num("mirrorAlpha", "উল্টো দিকের বারের স্বচ্ছতা (প্রতিফলন; ১ = সমান)", 0f, 1f, "1"),
            num("inner", "আকারের ব্যাসার্ধ (রিং/ত্রিভুজ/X)", 0.1f, 1f, "0.6"),
            num("thickness", "আউটলাইন/বেসলাইন পুরুত্ব (০ = নেই)", 0f, 30f, "5"),
            num("rings", "আউটলাইনের কপি সংখ্যা", 1f, 4f, "1"),
            choice("sector", "বার কোথায় (রিং/ত্রিভুজ)", "full", "full", "top", "topbottom", "sides", "right", "left", "wings", "sidesWide"),
            num("spin", "ঘূর্ণন গতি", -90f, 90f, "0"),
            num("rough", "এবড়োখেবড়ো ভাব", 0f, 1f, "0"),
            num("pulse", "বেসে ফুলে ওঠা", 0f, 0.6f, "0.1"),
            num("glow", "গ্লো", 0f, 40f, "0"),
            bool("glowCustom", "গ্লোর আলাদা রং (বন্ধ = বারের রং)", false),
            color("glowColor", "গ্লোর রং", "#FF4500"),
            choice("freq", "ফ্রিকোয়েন্সি সাজানো (লাইন)", "spread", "spread", "center"),
            num("lines", "লাইন সংখ্যা (১ বা ২)", 1f, 2f, "1"),
            num("tilt", "বার হেলানো (লাইন, ডিগ্রি)", -60f, 60f, "0"),
            bool("core", "মাঝে সাদা কোর (লাইন)", false),
            bool("flip", "উল্টো ক্রম (লাইন: বেস ডানে)", false),
        ) + rgbSpecs,
        // Music Visualizer – Dot: ব্যাকগ্রাউন্ড জুড়ে ছোট গোল ডট বামদিক থেকে ডানে ছুটে আসে; গতি বেসের তালে বাড়ে-কমে।
        // ডিফল্ট মানগুলো রেফারেন্স ভিডিও মেপে নেওয়া (ব্যাস ৩.৫–১০px/১০৮০, ডটপ্রতি ±৪২° কোণ, গতি ≈ ০.০২৫ + ১.৪৭×বেস^২.৩ প্রস্থ/সেকেন্ড)
        LayerType.DOT_VIZ to listOf(
            color("color", "ডটের রং", "#EEF8D2"),
            num("count", "ডটের সংখ্যা", 5f, 300f, "90"),
            num("sizeMin", "সবচেয়ে ছোট ডট (ছোট দিকের অনুপাত)", 0.001f, 0.03f, "0.0035"),
            num("sizeMax", "সবচেয়ে বড় ডট (ছোট দিকের অনুপাত)", 0.001f, 0.04f, "0.0095"),
            num("opacityMin", "সবচেয়ে ফিকে ডটের স্বচ্ছতা", 0.05f, 1f, "0.5"),
            num("soft", "কিনারার নরমভাব", 0f, 1f, "0.3"),
            choice("direction", "ছোটার দিক", "right", "right", "left", "down", "up"),
            num("speed", "গতির গুণক (১ = ভিডিওর মতো)", 0f, 4f, "1"),
            num("idle", "নীরবে ধীর গতি (প্রস্থ/সেকেন্ড)", 0f, 0.3f, "0.025"),
            num("power", "বেসে সাড়ার তীক্ষ্ণতা (বেশি = শুধু জোরালো বিটে ছোটে)", 1f, 4f, "2.3"),
            choice("source", "কোন সাউন্ডে সাড়া", "BASS", "BASS", "LEVEL", "MID", "TREBLE", "BEAT"),
            num("lead", "সিঙ্ক অফসেট (ms; + = গানের আগে সাড়া)", -300f, 400f, "100"),
            num("spread", "ডটের কোণের ছড়ানো (ডিগ্রি)", 0f, 80f, "42"),
            num("edgeFade", "দুই প্রান্তে মিলিয়ে যাওয়া", 0f, 0.2f, "0.03"),
            num("twinkle", "মিটমিট", 0f, 1f, "0.1"),
            num("beatPulse", "বিটে ডট বড় হওয়া", 0f, 2f, "0"),
            num("seed", "র‍্যান্ডম সিড", 0f, 100f, "7"),
        ) + rgbSpecs,
        // Beat Ripple: বিটের তালে কেন্দ্র থেকে বেরিয়ে বড় হতে হতে মিলিয়ে যাওয়া রিং (ভিডিওর কার্ডের ধূসর বৃত্ত)
        LayerType.RIPPLE_VIZ to listOf(
            color("color", "রিংয়ের রং", "#FFFFFF"),
            num("rings", "একসাথে কয়টি রিং", 1f, 6f, "2"),
            num("minR", "শুরুর ব্যাসার্ধ (লেয়ারের অনুপাত)", 0f, 1f, "0.12"),
            num("maxR", "শেষ ব্যাসার্ধ (লেয়ারের অনুপাত)", 0.1f, 1f, "1"),
            num("thickness", "রিংয়ের পুরুত্ব", 1f, 20f, "2"),
            num("fade", "মিলিয়ে যাওয়ার তীক্ষ্ণতা", 0.2f, 4f, "1.2"),
            num("glow", "গ্লো", 0f, 40f, "0"),
            choice("source", "কোন সাউন্ডে সাড়া", "BASS", "BASS", "LEVEL", "MID", "TREBLE", "BEAT"),
            num("speed", "সাউন্ডে ছড়ানোর গতি", 0f, 4f, "1"),
            num("idle", "নীরবে ধীর গতি (চক্র/সেকেন্ড)", 0f, 1f, "0.12"),
            num("power", "সাড়ার তীক্ষ্ণতা (বেশি = শুধু জোরালো বিটে)", 1f, 4f, "2"),
            num("lead", "সিঙ্ক অফসেট (ms)", -300f, 400f, "0"),
            num("minAlpha", "নীরবে সর্বনিম্ন উজ্জ্বলতা", 0f, 1f, "0.25"),
        ) + rgbSpecs,
        // Dot Grid: সারি-কলামে সাজানো ডট ম্যাট্রিক্স (ভিডিওর ওপরের/পাশের ডট প্যাটার্ন)
        LayerType.DOT_GRID to listOf(
            color("color", "ডটের রং", "#FFFFFF"),
            num("cols", "কলাম", 2f, 80f, "24"),
            num("rows", "সারি", 1f, 40f, "5"),
            num("dotSize", "ডটের আকার (ঘরের অনুপাত)", 0.1f, 1f, "0.35"),
            choice("dotShape", "ডটের আকৃতি", "dot", "dot", "square"),
            choice("mode", "অ্যানিমেশন", "twinkle", "twinkle", "sweep", "pulse", "static"),
            num("speed", "গতি", 0f, 4f, "1"),
            num("opacityMin", "সবচেয়ে ফিকে ডটের স্বচ্ছতা", 0f, 1f, "0.15"),
            choice("source", "কোন সাউন্ডে সাড়া", "BEAT", "BEAT", "LEVEL", "BASS", "MID", "TREBLE"),
            num("gain", "সাউন্ডে উজ্জ্বল হওয়া", 0f, 3f, "0.6"),
            num("seed", "র‍্যান্ডম সিড", 0f, 100f, "7"),
        ) + rgbSpecs,
        // Beat Flash: জোরালো বিটে পুরো লেয়ার জুড়ে রঙের ঝলক (ভিডিওর ধূসর/সাদা ফ্ল্যাশ)
        LayerType.BEAT_FLASH to listOf(
            color("color", "ফ্ল্যাশের রং", "#FFFFFF"),
            num("strength", "সর্বোচ্চ উজ্জ্বলতা", 0f, 1f, "0.5"),
            num("threshold", "কত জোরালো বিটে জ্বলবে (০ = সব বিটে)", 0f, 0.95f, "0.45"),
            num("power", "ঝলকের তীক্ষ্ণতা", 0.5f, 4f, "1.5"),
            choice("source", "কোন সাউন্ডে সাড়া", "BEAT", "BEAT", "BASS", "LEVEL", "MID", "TREBLE"),
            num("gain", "সংবেদনশীলতা", 0.2f, 3f, "1"),
        ),
        // Scan Dash: কিনারা বরাবর ছোটা উজ্জ্বল দাগ (ভিডিওর সবুজ লাইন); গতি গানের তালে বাড়ে
        LayerType.SCAN_DASH to listOf(
            color("color", "রং", "#7CFF2A"),
            choice("edges", "কোথায়", "both", "top", "bottom", "both"),
            num("count", "প্রতি কিনারায় দাগ", 1f, 6f, "1"),
            num("length", "দাগের দৈর্ঘ্য (প্রস্থের অনুপাত)", 0.02f, 0.6f, "0.1"),
            num("thickness", "পুরুত্ব", 1f, 30f, "5"),
            num("inset", "কিনারা থেকে দূরত্ব (উচ্চতার অনুপাত)", 0f, 0.2f, "0.02"),
            bool("alternate", "ওপর-নিচ উল্টো দিকে ছোটে", true),
            bool("reverse", "দিক উল্টো (ডান থেকে বামে)", false),
            choice("source", "কোন সাউন্ডে সাড়া", "BASS", "BASS", "LEVEL", "MID", "TREBLE", "BEAT"),
            num("speed", "সাউন্ডে ছোটার গতি", 0f, 4f, "1"),
            num("idle", "নীরবে ধীর গতি (প্রস্থ/সেকেন্ড)", 0f, 1f, "0.06"),
            num("power", "সাড়ার তীক্ষ্ণতা", 1f, 4f, "1.6"),
            num("lead", "সিঙ্ক অফসেট (ms)", -300f, 400f, "0"),
            num("gain", "উজ্জ্বলতায় সাড়া", 0f, 3f, "1"),
        ),
        LayerType.SPINNING_IMAGE to listOf(
            PropSpec("src", "লোগো ছবি", KImage, ""),
            color("ringColor", "রিং রং", "#FF1744"),
            num("ringWidth", "রিং পুরুত্ব", 0f, 20f, "4"),
            bool("dashed", "ডটেড রিং", true),
            num("speed", "ঘূর্ণন গতি", -180f, 180f, "40"),
            num("gap", "রিং-ছবি ফাঁক", 0f, 0.2f, "0.06"),
            bool("spinImage", "ছবিও ঘুরবে", false),
            PropSpec("fbText", "ছবি না থাকলে অক্ষর", KText, "M"),
            color("fbBg", "অক্ষরের ব্যাকগ্রাউন্ড", "#1A1A1F"),
            color("fbColor", "অক্ষরের রং", "#FFFFFF"),
        ),
        LayerType.PARTICLES to listOf(
            choice("shape", "আকৃতি", "plus", "plus", "x", "square", "dot", "line"),
            color("color", "রং", "#FFFFFF"),
            num("count", "সংখ্যা", 1f, 120f, "18"),
            num("size", "আকার", 0.005f, 0.06f, "0.02"),
            num("speed", "গতি", 0f, 1f, "0.15"),
            num("seed", "র‍্যান্ডম সিড", 0f, 100f, "7"),
            bool("twinkle", "মিটমিট", true),
            num("beatPulse", "বিটে বড় হওয়া", 0f, 2f, "0.5"),
        ),
        LayerType.GLOW_EDGES to listOf(
            color("color", "রং", "#7CFF2A"),
            choice("edges", "কোথায়", "both", "top", "bottom", "both"),
            num("thickness", "পুরুত্ব", 1f, 30f, "6"),
            num("length", "দৈর্ঘ্য", 0.05f, 1f, "0.2"),
            choice("source", "কোন সাউন্ডে সাড়া", "LEVEL", "LEVEL", "BASS", "MID", "TREBLE", "BEAT"),
            num("gain", "সাউন্ডে সাড়া (সংবেদনশীলতা)", 0f, 3f, "1"),
        ),
        LayerType.LIGHT_STREAKS to listOf(
            color("color", "রং", "#FFFFFF"),
            num("count", "সংখ্যা", 1f, 6f, "2"),
            num("width", "প্রস্থ", 0.02f, 0.5f, "0.12"),
            num("speed", "গতি (চক্র/সেকেন্ড; ঋণাত্মক = ডান থেকে বামে, উল্টো দিক)", -1f, 1f, "0.15"),
            num("angle", "কোণ", -60f, 60f, "20"),
            num("strength", "উজ্জ্বলতা", 0f, 1f, "0.25"),
            num("softness", "দুই পাশ মিলিয়ে যাওয়া (০ = পুরো স্পষ্ট, ১ = সম্পূর্ণ নরম)", 0f, 1f, "1"),
            bool("pivotCustom", "Pivot Point নিজে ঠিক করব (বন্ধ = প্রতিটি রেখার নিজের কেন্দ্র)", false),
            num("pivotX", "Pivot Point X (০ = বাঁ, ১ = ডান)", 0f, 1f, "0.5"),
            num("pivotY", "Pivot Point Y (০ = উপর, ১ = নিচ)", 0f, 1f, "0.5"),
            choice("source", "কোন সাউন্ডে সাড়া", "TREBLE", "LEVEL", "BASS", "MID", "TREBLE", "BEAT"),
            num("sync", "মিউজিক সিঙ্ক (উজ্জ্বলতা ও প্রস্থ)", 0f, 2f, "1"),
        ),
        // ইফেক্ট লেয়ার: তালিকায় এর নিচের সব লেয়ারের ওপর কাজ করে (নিজে আলাদা ছবি আঁকে না)
        LayerType.BLUR_EFFECT to listOf(
            choice("mode", "মিশ্রণ", "add", "add", "normal"),
            choice("area", "কোথায়", "edges", "full", "edges"),
            num("radius", "ব্লারের মাত্রা", 1f, 30f, "8"),
            num("strength", "তীব্রতা", 0f, 1f, "0.6"),
            num("edgeSize", "ধারের প্রস্থ (শুধু ধারে হলে)", 0.05f, 0.5f, "0.25"),
            color("tint", "ইফেক্টের রং (সাদা = অপরিবর্তিত)", "#FFFFFF"),
        ),
        LayerType.MOTION_BLUR to listOf(
            choice("source", "সিগন্যাল", "BEAT", "LEVEL", "BASS", "MID", "TREBLE", "BEAT"),
            choice("dir", "দিক", "zoom", "zoom", "horizontal", "vertical"),
            num("amount", "পরিমাণ", 0f, 2f, "0.8"),
            num("samples", "ট্রেইলের সংখ্যা", 2f, 10f, "6"),
        ),
    )

    val specs: Map<LayerType, List<PropSpec>> = baseSpecs.mapValues { (t, list) ->
        if (t == LayerType.BLUR_EFFECT || t == LayerType.MOTION_BLUR) list else list + blendSpec
    }

    fun default(type: LayerType, key: String): String =
        specs[type]?.firstOrNull { it.key == key }?.def ?: ""

    fun hasImage(type: LayerType): Boolean = specs[type].orEmpty().any { it.kind is KImage }


    // ------------------------------------------------------------------ ১৭টি ভিজ্যুয়ালাইজার প্রিসেট
    /** একটি প্রিসেট: [key]/[name] + লেয়ারের মাপ + প্রপার্টি। ছবির গ্রিডের ক্রমে (বাঁ→ডান, ওপর→নিচ)। */
    class VizPreset(val key: String, val name: String, val w: Float, val h: Float, val props: Map<String, String>)

    private fun vp(key: String, name: String, w: Float, h: Float, vararg p: Pair<String, String>) =
        VizPreset(key, name, w, h, mapOf(*p))

    val VIZ_PRESETS: List<VizPreset> = listOf(
        // ১ম সারি
        vp("rainbow_blob", "রেইনবো ব্লব", 0.4f, 0.4f,
            "shape" to "ring", "colorMode" to "rainbow", "count" to "48", "inner" to "0.55", "length" to "0.4",
            "barWidth" to "0.95", "thickness" to "0", "pulse" to "0.1"),
        vp("base_wave", "সাদা বেস ওয়েভ", 0.7f, 0.2f,
            "shape" to "line", "colorMode" to "solid", "c1" to "#FFFFFF", "count" to "110", "barWidth" to "0.3",
            "length" to "0.95", "thickness" to "2", "freq" to "spread"),
        vp("blue_bars", "নীল বার", 0.7f, 0.25f,
            "shape" to "line", "colorMode" to "gradient", "c1" to "#1565FF", "c2" to "#4FC3FF", "count" to "64",
            "barWidth" to "0.6", "length" to "1", "thickness" to "0", "freq" to "spread"),
        vp("dual_lines", "ডুয়াল লাইন", 0.7f, 0.3f,
            "shape" to "line", "colorMode" to "solid", "c1" to "#FFFFFF", "count" to "50", "barWidth" to "0.35",
            "length" to "0.8", "thickness" to "4", "lines" to "2", "freq" to "spread"),
        vp("ring_dots", "রিং + কণা", 0.45f, 0.45f,
            "shape" to "ring", "colorMode" to "solid", "c1" to "#FFFFFF", "count" to "46", "inner" to "0.62",
            "length" to "0.55", "bars" to "dots", "sector" to "right", "thickness" to "5", "barWidth" to "0.6"),
        // ২য় সারি
        vp("olive_ring", "অলিভ-কমলা রিং (ওপর-নিচ)", 0.45f, 0.45f,
            "shape" to "ring", "colorMode" to "gradient", "c1" to "#7C8B1E", "c2" to "#FF8A1E", "count" to "70",
            "inner" to "0.62", "length" to "0.42", "sector" to "topbottom", "thickness" to "5", "barWidth" to "0.4"),
        vp("blue_ring", "নীল রিং (ওপর-নিচ)", 0.45f, 0.45f,
            "shape" to "ring", "colorMode" to "gradient", "c1" to "#2962FF", "c2" to "#00E5FF", "count" to "70",
            "inner" to "0.62", "length" to "0.45", "sector" to "topbottom", "thickness" to "5", "barWidth" to "0.35"),
        vp("triangle_bars", "ত্রিভুজ + বার", 0.45f, 0.45f,
            "shape" to "triangle", "colorMode" to "gradient", "c1" to "#CFF5DA", "c2" to "#5FD08C", "count" to "42",
            "inner" to "0.6", "length" to "0.3", "sector" to "full", "thickness" to "5", "barWidth" to "0.35"),
        vp("heat_bars", "হিট বার (লাল→হলুদ)", 0.5f, 0.2f,
            "shape" to "line", "colorMode" to "gradient", "c1" to "#FFE600", "c2" to "#FF1744", "count" to "56",
            "barWidth" to "0.7", "length" to "0.9", "mirror" to "true", "thickness" to "0", "freq" to "center"),
        vp("wings_ring", "উইংস রিং", 0.5f, 0.5f,
            "shape" to "ring", "colorMode" to "solid", "c1" to "#E8E8E8", "count" to "100", "inner" to "0.5",
            "length" to "0.7", "sector" to "wings", "thickness" to "4", "rings" to "2", "barWidth" to "0.25"),
        // ৩য় সারি
        vp("magenta_ring", "ম্যাজেন্টা-সায়ান রিং", 0.45f, 0.45f,
            "shape" to "ring", "colorMode" to "gradient", "c1" to "#00E5FF", "c2" to "#FF2BD6", "count" to "60",
            "inner" to "0.62", "length" to "0.35", "sector" to "right", "thickness" to "7", "barWidth" to "0.4"),
        vp("x_shape", "X (এবড়োখেবড়ো)", 0.4f, 0.4f,
            "shape" to "x", "colorMode" to "solid", "c1" to "#FFFFFF", "count" to "40", "inner" to "0.85",
            "length" to "0", "thickness" to "9", "rings" to "2", "rough" to "0.7", "pulse" to "0.12"),
        vp("double_ring", "ডাবল রিং", 0.4f, 0.4f,
            "shape" to "ring", "colorMode" to "solid", "c1" to "#EDEDED", "count" to "40", "inner" to "0.85",
            "length" to "0", "thickness" to "8", "rings" to "2", "pulse" to "0.15"),
        vp("golden_wings", "সোনালি ডানা", 0.75f, 0.35f,
            "shape" to "line", "colorMode" to "solid", "c1" to "#E8B96A", "count" to "70", "barWidth" to "0.55",
            "length" to "1", "mirror" to "true", "thickness" to "0", "tilt" to "32", "core" to "true",
            "freq" to "center"),
        // ৪র্থ সারি
        vp("pink_triangles", "গোলাপি ত্রিভুজ", 0.45f, 0.45f,
            "shape" to "triangle", "colorMode" to "gradient", "c1" to "#FF4FD8", "c2" to "#FF9AF0", "count" to "30",
            "inner" to "0.75", "length" to "0", "thickness" to "3", "rings" to "4", "rough" to "0.35",
            "pulse" to "0.2", "glow" to "6"),
        vp("dotted_ring", "ডটেড রিং", 0.45f, 0.45f,
            "shape" to "ring", "colorMode" to "solid", "c1" to "#FFFFFF", "count" to "64", "inner" to "0.72",
            "length" to "0.35", "bars" to "ticks", "sector" to "right", "thickness" to "3", "barWidth" to "0.35"),
        vp("purple_ring", "পার্পল রিং", 0.45f, 0.45f,
            "shape" to "ring", "colorMode" to "gradient", "c1" to "#D500F9", "c2" to "#3D5AFE", "count" to "72",
            "inner" to "0.62", "length" to "0.45", "sector" to "top", "thickness" to "6", "barWidth" to "0.4"),
    )

    /** প্রিসেট থেকে নতুন VISUALIZER লেয়ার (সব প্রপার্টি পরে এডিট করা যায়)। */
    fun newVisualizer(p: VizPreset): Layer =
        newLayer(LayerType.VISUALIZER).copy(name = p.name, w = p.w, h = p.h, props = p.props)


    // ------------------------------------------------------------------ একই এডিটিং সিস্টেম
    /** আগের আলাদা ভিজ্যুয়ালাইজার ধরনগুলো (পুরোনো টেমপ্লেটে থাকতে পারে) — এডিটরে খুললে নতুন VISUALIZER-এ রূপান্তরিত হয়। */
    val LEGACY_VIZ = setOf(LayerType.WAVE_BARS, LayerType.WAVE_LINE, LayerType.SPECTRUM_BARS, LayerType.CIRCLE_SPECTRUM)

    /** "＋ লেয়ার" মেনু থেকে বাদ — ভিজ্যুয়ালাইজার শুধু লাইব্রেরি থেকে যোগ হয়। */
    val VISUALIZER_TYPES = LEGACY_VIZ + LayerType.VISUALIZER + LayerType.DOT_VIZ + LayerType.RIPPLE_VIZ +
        LayerType.DOT_GRID + LayerType.BEAT_FLASH + LayerType.SCAN_DASH

    /** লাইব্রেরিতে রাখা যায় এমন (মিউজিক ভিজ্যুয়ালাইজার) ধরন। */
    fun isLibraryType(t: LayerType): Boolean = t in VISUALIZER_TYPES || t in LIBRARY_EFFECTS

    /** "＋ লেয়ার" মেনুতেও আছে, আবার লাইব্রেরিতেও রাখা যায় এমন ইফেক্ট ধরন (পার্টিকেল, এজ, আলোর রেখা, ব্লার)। */
    val LIBRARY_EFFECTS = setOf(
        LayerType.PARTICLES, LayerType.GLOW_EDGES, LayerType.LIGHT_STREAKS, LayerType.BLUR_EFFECT, LayerType.MOTION_BLUR,
    )

    /** পুরোনো ধরনের ভিজ্যুয়ালাইজার লেয়ারকে (আইডি, অবস্থান, অ্যানিমেশন, রিঅ্যাকশন অক্ষত রেখে) VISUALIZER-এ বদলায়। */
    fun migrate(l: Layer): Layer {
        if (l.type !in LEGACY_VIZ) return l
        val keep = l.props.filterKeys { it == "blend" || it == "mask" || it == "maskInvert" }
        val p: Map<String, String> = when (l.type) {
            LayerType.CIRCLE_SPECTRUM -> mapOf(
                "shape" to "ring", "colorMode" to "gradient", "c1" to l.s("c1"), "c2" to l.s("c2"),
                "count" to l.s("count"), "inner" to l.s("inner"),
                "length" to (1f - l.f("inner")).coerceIn(0f, 1f).toString(),
                "barWidth" to (l.f("barWidth") * 2f).coerceIn(0.1f, 1f).toString(),
                "gain" to l.s("gain"), "spin" to l.s("spin"), "thickness" to "0", "pulse" to "0", "sector" to "full",
            )
            LayerType.SPECTRUM_BARS -> {
                val flip = l.b("flip")
                mapOf(
                    "shape" to "line", "colorMode" to "gradient",
                    "c1" to if (flip) l.s("c2") else l.s("c1"), "c2" to if (flip) l.s("c1") else l.s("c2"),
                    "count" to l.s("count"), "barWidth" to l.s("barWidth"), "gain" to l.s("gain"),
                    "length" to "1", "thickness" to "0", "freq" to "spread", "flip" to flip.toString(),
                )
            }
            LayerType.WAVE_BARS -> {
                val mirror = l.b("mirror")
                mapOf(
                    "shape" to "line", "colorMode" to "solid", "c1" to l.s("color"),
                    "count" to l.s("count"), "barWidth" to l.s("barWidth"), "gain" to l.s("gain"),
                    "length" to (if (mirror) "0.5" else "1"), "mirror" to mirror.toString(),
                    "thickness" to "0", "freq" to "center",
                )
            }
            else -> mapOf( // WAVE_LINE
                "shape" to "wave", "colorMode" to "solid", "c1" to l.s("color"),
                "thickness" to l.s("thickness"), "gain" to l.s("gain"),
            )
        }
        return l.copy(type = LayerType.VISUALIZER, props = keep + p)
    }

    fun migrate(t: Template): Template = t.copy(layers = t.layers.map { migrate(it) })

    /** বিদ্যমান লেয়ারে অন্য প্রিসেট বসায় — অবস্থান, ঘূর্ণন, স্বচ্ছতা, অ্যানিমেশন, রিঅ্যাকশন, মাস্ক ঠিক থাকে। */
    fun applyPreset(l: Layer, p: VizPreset): Layer {
        val keep = l.props.filterKeys { it == "blend" || it == "mask" || it == "maskInvert" || it.startsWith("rgb") }
        return l.copy(type = LayerType.VISUALIZER, name = p.name, w = p.w, h = p.h, props = keep + p.props)
    }

    /** ক্যানভাসের ছোট দিকের ৩০% মাপের বর্গাকার (পিক্সেলে) শেপ লেয়ার। */
    fun newShapeLayer(shape: String, canvasW: Int, canvasH: Int): Layer {
        val side = 0.3f * min(canvasW, canvasH)
        return Layer(
            id = UUID.randomUUID().toString(), type = LayerType.SHAPE, name = shapeLabel(shape),
            w = side / canvasW, h = side / canvasH,
            props = mapOf("shape" to shape, "fill" to "#00E5FF", "fillAlpha" to "1"),
        )
    }

    /** নতুন লেয়ার যোগ করার সময় সঠিক ডিফল্ট আকারসহ লেয়ার। */
    fun newLayer(type: LayerType): Layer {
        val (w, h) = when (type) {
            LayerType.IMAGE, LayerType.PARTICLES, LayerType.GLOW_EDGES, LayerType.LIGHT_STREAKS,
            LayerType.BLUR_EFFECT, LayerType.MOTION_BLUR, LayerType.BEAT_FLASH, LayerType.SCAN_DASH -> 1f to 1f
            LayerType.RIPPLE_VIZ -> 0.5f to 0.5f
            LayerType.DOT_GRID -> 0.4f to 0.2f
            LayerType.SHAPE -> 0.5f to 0.25f
            LayerType.TEXT, LayerType.TIME_TEXT -> 0.4f to 0.08f
            LayerType.PROGRESS_BAR -> 0.6f to 0.015f
            LayerType.WAVE_BARS, LayerType.WAVE_LINE -> 0.5f to 0.12f
            LayerType.SPECTRUM_BARS -> 0.8f to 0.3f
            LayerType.CIRCLE_SPECTRUM -> 0.5f to 0.5f
            LayerType.VISUALIZER -> 0.5f to 0.5f
            LayerType.DOT_VIZ -> 1f to 1f
            LayerType.SPINNING_IMAGE -> 0.2f to 0.2f
        }
        return Layer(
            id = UUID.randomUUID().toString(), type = type, name = type.label,
            w = w, h = h,
        )
    }
}
