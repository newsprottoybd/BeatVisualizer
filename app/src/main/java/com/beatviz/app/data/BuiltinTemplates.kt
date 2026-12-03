package com.beatviz.app.data

import com.beatviz.app.model.AudioSource.BASS
import com.beatviz.app.model.AudioSource.BEAT
import com.beatviz.app.model.AudioSource.TREBLE
import com.beatviz.app.model.Layer
import com.beatviz.app.model.LayerType
import com.beatviz.app.model.Reaction
import com.beatviz.app.model.Target
import com.beatviz.app.model.Template

object BuiltinTemplates {
    private fun L(
        id: String, type: LayerType, name: String,
        x: Float = 0.5f, y: Float = 0.5f, w: Float = 1f, h: Float = 1f,
        props: Map<String, String> = emptyMap(), opacity: Float = 1f,
        rot: Float = 0f, react: List<Reaction> = emptyList(),
    ) = Layer(id, type, name, true, x, y, w, h, rot, opacity, props, react)

    /** রেফারেন্স ভিডিওর মতো: মিরর ব্যাকগ্রাউন্ড + গ্লো + পার্টিকেল + মিউজিক কার্ড। */
    private val musicCard = Template(
        id = "builtin_music_card", name = "মিউজিক কার্ড", width = 1280, height = 720, builtin = true,
        layers = listOf(
            L("bg", LayerType.IMAGE, "ব্যাকগ্রাউন্ড ছবি",
                props = mapOf("c1" to "#D9A074", "c2" to "#5B3A29", "mirror" to "h"),
                react = listOf(Reaction(BEAT, Target.SCALE, 0.05f))),
            L("flash", LayerType.SHAPE, "বিট ফ্ল্যাশ", opacity = 0f,
                props = mapOf("shape" to "rect", "fill" to "#FFFFFF"),
                react = listOf(Reaction(BEAT, Target.OPACITY, 0.28f))),
            L("streaks", LayerType.LIGHT_STREAKS, "আলোর স্ট্রিক"),
            L("plus", LayerType.PARTICLES, "ভাসমান + চিহ্ন",
                props = mapOf("shape" to "plus", "count" to "14", "seed" to "7")),
            L("cross", LayerType.PARTICLES, "ভাসমান × চিহ্ন",
                props = mapOf("shape" to "x", "count" to "9", "seed" to "21", "size" to "0.024")),
            L("squares", LayerType.PARTICLES, "ভাসমান বর্গ",
                props = mapOf("shape" to "square", "count" to "3", "seed" to "40", "size" to "0.03")),
            L("glow", LayerType.GLOW_EDGES, "সবুজ গ্লো বার",
                props = mapOf("length" to "0.14", "thickness" to "7")),
            L("title", LayerType.TEXT, "টাইটেল", y = 0.17f, w = 0.5f, h = 0.12f,
                props = mapOf("text" to "FAISAL X SLOWED", "color" to "#7CFF2A", "size" to "0.075", "glow" to "16"),
                react = listOf(Reaction(BEAT, Target.SCALE, 0.04f))),
            L("card", LayerType.SHAPE, "কার্ড", y = 0.53f, w = 0.56f, h = 0.27f,
                props = mapOf("fill" to "#0A0A0F", "fillAlpha" to "0.92", "stroke" to "#2A2A33",
                    "strokeWidth" to "1.5", "radius" to "0.15")),
            L("pulse", LayerType.SHAPE, "কার্ড বর্ডার পালস", y = 0.53f, w = 0.56f, h = 0.27f, opacity = 0.15f,
                props = mapOf("fillAlpha" to "0", "stroke" to "#FF1E1E", "strokeWidth" to "4", "radius" to "0.15"),
                react = listOf(Reaction(BEAT, Target.OPACITY, 0.85f))),
            L("label", LayerType.TEXT, "লেবেল", x = 0.345f, y = 0.435f, w = 0.2f, h = 0.05f,
                props = mapOf("text" to "MUSIC STYLES", "color" to "#FF2B2B", "size" to "0.032", "align" to "left")),
            L("subtitle", LayerType.TEXT, "সাবটাইটেল", x = 0.56f, y = 0.435f, w = 0.2f, h = 0.05f,
                props = mapOf("text" to "LOFI & DJ REMIX", "size" to "0.026")),
            L("wave", LayerType.WAVE_BARS, "ওয়েভফর্ম", x = 0.46f, y = 0.53f, w = 0.3f, h = 0.1f,
                props = mapOf("count" to "70", "barWidth" to "0.45")),
            L("elapsed", LayerType.TIME_TEXT, "বর্তমান সময়", x = 0.30f, y = 0.605f, w = 0.07f, h = 0.045f,
                props = mapOf("mode" to "elapsed", "size" to "0.028", "color" to "#CCCCCC")),
            L("remaining", LayerType.TIME_TEXT, "বাকি সময়", x = 0.60f, y = 0.605f, w = 0.07f, h = 0.045f,
                props = mapOf("mode" to "remaining", "size" to "0.028", "color" to "#CCCCCC")),
            L("logo", LayerType.SPINNING_IMAGE, "লোগো", x = 0.715f, y = 0.53f, w = 0.1f, h = 0.18f,
                react = listOf(Reaction(BEAT, Target.SCALE, 0.06f))),
        ),
    )


    /** ভিডিও (KM MUSIC – "Dill Dunya Ha…") থেকে: প্রতিটি ভিজ্যুয়ালাইজার/ইফেক্ট আলাদা লেয়ার। ব্যাকগ্রাউন্ড ছবি ও লোগো নিজের দিতে হবে। */
    private fun lib(e: LibraryEntry, id: String, x: Float = 0.5f, y: Float = 0.5f, w: Float = e.layer.w, h: Float = e.layer.h) =
        e.layer.copy(id = id, x = x, y = y, w = w, h = h)

    private val kmMusic = Template(
        id = "builtin_km_music", name = "KM Music Visualizer (ভিডিওর মতো)", width = 1280, height = 720, builtin = true,
        layers = listOf(
            L("bg", LayerType.IMAGE, "ব্যাকগ্রাউন্ড ছবি (নিজের ছবি দিন)",
                props = mapOf("c1" to "#6B4630", "c2" to "#000000", "fit" to "crop"),
                react = listOf(Reaction(BEAT, Target.SCALE, 0.04f))),
            lib(LayerLibrary.dotGrid(), "dots_top", x = 0.418f, y = 0.049f),
            lib(LayerLibrary.dotGrid(), "dots_left", x = 0.095f, y = 0.345f, w = 0.07f, h = 0.05f)
                .copy(props = LayerLibrary.dotGrid().layer.props + mapOf("cols" to "9", "rows" to "4", "seed" to "31")),
            lib(LayerLibrary.sparklePlus(), "sparkle_plus"),
            lib(LayerLibrary.sparkleX(), "sparkle_x"),
            lib(LayerLibrary.sparkleDiamond(), "sparkle_diamond"),
            lib(LayerLibrary.redSweep(), "red_sweep"),
            lib(LayerLibrary.scanDash(), "scan_dash"),
            L("card", LayerType.SHAPE, "ভয়েস কার্ড", w = 0.539f, h = 0.256f,
                props = mapOf("shape" to "rounded", "fill" to "#000000", "fillAlpha" to "1", "radius" to "0.15")),
            lib(LayerLibrary.cardEdgeLines(), "card_edges", w = 0.539f, h = 0.256f),
            lib(LayerLibrary.beatRipple(), "ripple", x = 0.5f, y = 0.5f, w = 0.2f, h = 0.3556f),
            L("label", LayerType.TEXT, "লেবেল (KM MUSIC)", x = 0.365f, y = 0.405f, w = 0.16f, h = 0.05f,
                props = mapOf("text" to "KM MUSIC", "color" to "#FFFFFF", "size" to "0.03", "align" to "left", "bold" to "false")),
            L("star", LayerType.SHAPE, "তারা", x = 0.436f, y = 0.428f, w = 0.02f, h = 0.0356f,
                props = mapOf("shape" to "star", "fill" to "#FFFFFF", "fillAlpha" to "1"),
                react = listOf(Reaction(BEAT, Target.SCALE, 0.25f))),
            lib(LayerLibrary.voiceWave(), "voice_wave", x = 0.478f, y = 0.514f),
            L("elapsed", LayerType.TIME_TEXT, "বর্তমান সময়", x = 0.377f, y = 0.575f, w = 0.07f, h = 0.045f,
                props = mapOf("mode" to "elapsed", "size" to "0.03", "color" to "#CFCFCF", "bold" to "false")),
            L("remaining", LayerType.TIME_TEXT, "বাকি সময়", x = 0.584f, y = 0.583f, w = 0.07f, h = 0.045f,
                props = mapOf("mode" to "remainingPlain", "size" to "0.03", "color" to "#CFCFCF", "bold" to "false")),
            lib(LayerLibrary.trefoilOrbit(), "trefoil", x = 0.711f, y = 0.5f),
            L("logo", LayerType.TEXT, "লোগো লেখা (KM)", x = 0.711f, y = 0.5f, w = 0.08f, h = 0.08f,
                props = mapOf("text" to "KM", "color" to "#FFFFFF", "size" to "0.05", "bold" to "true"),
                react = listOf(Reaction(BASS, Target.SCALE, 0.08f))),
            L("tagline", LayerType.TEXT, "নিচের লেখা", x = 0.75f, y = 0.905f, w = 0.3f, h = 0.08f,
                props = mapOf("text" to "KM MUSIC ♫", "color" to "#D9A074", "size" to "0.055", "bold" to "true")),
            L("eq", LayerType.VISUALIZER, "নিচের ইকুয়ালাইজার (চাইলে 👁 অন করুন)", x = 0.8f, y = 0.945f, w = 0.38f, h = 0.12f, opacity = 0.55f,
                props = mapOf("shape" to "line", "colorMode" to "solid", "c1" to "#B07A45", "count" to "48",
                    "barWidth" to "0.5", "length" to "1", "thickness" to "0", "freq" to "spread")).copy(visible = false),
            lib(LayerLibrary.beatFlash(), "flash"),
            lib(LayerLibrary.beatZoomBlur(), "zoom_blur"),
        ),
    )

    private val neonCircle = Template(
        id = "builtin_neon_circle", name = "নিয়ন সার্কেল (৯:১৬)", width = 720, height = 1280, builtin = true,
        layers = listOf(
            L("bg", LayerType.IMAGE, "ব্যাকগ্রাউন্ড",
                props = mapOf("c1" to "#1B0B3B", "c2" to "#050510"),
                react = listOf(Reaction(BEAT, Target.SCALE, 0.03f))),
            L("dots", LayerType.PARTICLES, "ধুলোকণা",
                props = mapOf("shape" to "dot", "count" to "40", "size" to "0.012", "color" to "#8E7CFF")),
            L("circle", LayerType.CIRCLE_SPECTRUM, "সার্কুলার স্পেকট্রাম", y = 0.4f, w = 0.9f, h = 0.5f,
                props = mapOf("count" to "90", "inner" to "0.55")),
            L("logo", LayerType.SPINNING_IMAGE, "লোগো", y = 0.4f, w = 0.45f, h = 0.253f,
                props = mapOf("ringColor" to "#00E5FF", "dashed" to "false", "ringWidth" to "5"),
                react = listOf(Reaction(BEAT, Target.SCALE, 0.07f))),
            L("title", LayerType.TEXT, "গানের নাম", y = 0.72f, w = 0.8f, h = 0.06f,
                props = mapOf("text" to "SONG TITLE", "size" to "0.035", "glow" to "14", "color" to "#00E5FF")),
            L("progress", LayerType.PROGRESS_BAR, "প্রোগ্রেস", y = 0.8f, w = 0.8f, h = 0.008f,
                props = mapOf("fill" to "#FF2BD6")),
            L("elapsed", LayerType.TIME_TEXT, "বর্তমান সময়", x = 0.15f, y = 0.83f, w = 0.12f, h = 0.04f,
                props = mapOf("mode" to "elapsed", "size" to "0.02")),
            L("remaining", LayerType.TIME_TEXT, "বাকি সময়", x = 0.85f, y = 0.83f, w = 0.12f, h = 0.04f,
                props = mapOf("mode" to "remaining", "size" to "0.02")),
        ),
    )

    private val classicBars = Template(
        id = "builtin_classic_bars", name = "ক্লাসিক বার", width = 1280, height = 720, builtin = true,
        layers = listOf(
            L("bg", LayerType.IMAGE, "ব্যাকগ্রাউন্ড",
                props = mapOf("c1" to "#0F2027", "c2" to "#2C5364"),
                react = listOf(Reaction(BASS, Target.SCALE, 0.04f))),
            L("streaks", LayerType.LIGHT_STREAKS, "আলোর স্ট্রিক", props = mapOf("count" to "3", "strength" to "0.18")),
            L("title", LayerType.TEXT, "টাইটেল", y = 0.28f, w = 0.8f, h = 0.14f,
                props = mapOf("text" to "MY SONG", "size" to "0.11", "glow" to "10"),
                react = listOf(Reaction(BEAT, Target.SCALE, 0.05f))),
            L("sub", LayerType.TEXT, "সাবটাইটেল", y = 0.4f, w = 0.6f, h = 0.06f,
                props = mapOf("text" to "artist name", "size" to "0.04", "bold" to "false", "color" to "#B0C4CE")),
            L("bars", LayerType.SPECTRUM_BARS, "স্পেকট্রাম বার", y = 0.78f, w = 0.9f, h = 0.35f,
                props = mapOf("count" to "64")),
            L("line", LayerType.WAVE_LINE, "ওয়েভ লাইন", y = 0.55f, w = 0.8f, h = 0.1f,
                props = mapOf("color" to "#FFFFFF", "thickness" to "2")),
            L("particles", LayerType.PARTICLES, "ধুলো", props = mapOf("shape" to "dot", "count" to "25", "size" to "0.01")),
        ),
    )

    private val blank = Template(
        id = "builtin_blank", name = "খালি ক্যানভাস", builtin = true,
        layers = listOf(L("bg", LayerType.IMAGE, "ব্যাকগ্রাউন্ড")),
    )

    /** কোড-ভিত্তিক বিল্ট-ইন টেমপ্লেট (ছবি-ফাইল লাগে না)। */
    val all: List<Template> = listOf(kmMusic, musicCard, neonCircle, classicBars, blank)

    /** ডিফল্ট টেমপ্লেট সবার আগে, তারপর বাকি বিল্ট-ইন। ডিফল্টের ছবি অ্যাপের ফোল্ডারে বসানো হয়। */
    fun load(ctx: android.content.Context): List<Template> = listOf(DefaultTemplate.create(ctx)) + all
}
