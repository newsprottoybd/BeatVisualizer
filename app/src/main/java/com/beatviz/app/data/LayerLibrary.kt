package com.beatviz.app.data

import android.content.Context
import com.beatviz.app.model.Layer
import com.beatviz.app.model.LayerAnim
import com.beatviz.app.model.LayerSpecs
import com.beatviz.app.model.LayerType
import com.google.gson.Gson
import java.io.File

/**
 * লেয়ার লাইব্রেরির একটি এন্ট্রি = একটি সম্পূর্ণ লেয়ার (ধরন, অবস্থান, আকার, প্রপার্টি, ছবি, অ্যানিমেশন, অডিও রিঅ্যাকশন)।
 * [aspect] = যে ক্যানভাসে লেয়ারটি বানানো হয়েছিল তার প্রস্থ/উচ্চতা; অন্য অনুপাতের টেমপ্লেটে বসানোর সময়
 * আকার ঠিক রাখতে এটি লাগে।
 */
data class LibraryEntry(
    val id: String,
    val name: String,
    val aspect: Float,
    val layer: Layer,
    val group: String = "",
    val builtin: Boolean = false,
)

object LibraryJson {
    private val gson = Gson()
    fun toJson(e: LibraryEntry): String = gson.toJson(e)

    @Suppress("USELESS_ELVIS", "UNNECESSARY_SAFE_CALL")
    fun fromJson(json: String): LibraryEntry {
        val e = gson.fromJson(json, LibraryEntry::class.java)
        val l = e.layer
        return e.copy(
            group = e.group ?: "",
            layer = l.copy(
                props = l.props ?: emptyMap(),
                reactions = l.reactions ?: emptyList(),
                anim = l.anim ?: LayerAnim(),
                innerAnims = l.innerAnims ?: emptyList(),
                borderAnims = l.borderAnims ?: emptyList(),
            ),
        )
    }
}

/**
 * ব্যবহারকারীর সেভ করা লেয়ার (files/layers/<id>.json)। ছবি/ফন্ট প্রপার্টিতে অ্যাপের ফোল্ডারের পাথ থাকে —
 * অ্যাপ সেগুলো কখনো মোছে না, তাই লেয়ার যেকোনো টেমপ্লেটে বসালেও ছবি ঠিক থাকে।
 */
class LayerLibrary(ctx: Context) {
    private val dir = File(ctx.filesDir, "layers").apply { mkdirs() }

    fun loadUser(): List<LibraryEntry> =
        (dir.listFiles { f -> f.extension == "json" } ?: emptyArray())
            .sortedBy { it.lastModified() }
            .mapNotNull { runCatching { LibraryJson.fromJson(it.readText()) }.getOrNull() }
            // লাইব্রেরিতে শুধু মিউজিক ভিজ্যুয়ালাইজার ইফেক্ট — আগে সেভ হওয়া ছবি/শেপ/লেখা ইত্যাদি দেখানো হয় না
            .filter { LayerSpecs.isLibraryType(LayerSpecs.migrate(it.layer).type) }

    fun save(e: LibraryEntry) {
        File(dir, "${e.id}.json").writeText(LibraryJson.toJson(e.copy(builtin = false)))
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
    }

    companion object {
        /** লাইব্রেরির একমাত্র গ্রুপ। */
        const val VIZ_GROUP = "ভিজ্যুয়ালাইজার"

        /** "Music Visualizer – Dot" — লাইব্রেরির প্রথম এন্ট্রি; যেকোনো টেমপ্লেটে ট্যাপ করলে পুরো ক্যানভাস জুড়ে বসে। */
        const val DOT_NAME = "Music Visualizer – Dot"

        fun dotVisualizer(): LibraryEntry = LibraryEntry(
            id = "builtin:viz:dot", name = DOT_NAME, aspect = 16f / 9f,
            layer = LayerSpecs.newLayer(LayerType.DOT_VIZ).copy(id = "viz_dot", name = DOT_NAME),
            group = VIZ_GROUP, builtin = true,
        )

        const val RING_RGB_NAME = "Music Visualizer – Ring (RGB Split)"

        /**
         * "Music Visualizer – Ring (RGB Split)" — visualizer_4_1_.viz থেকে। মূল ফাইলে: ৬৪টি সাদা গোল-মাথা বার বৃত্তের পথে
         * (Bars, ShapePath = Circle, RoundBars, barWidth ০.৯) ধীরে ঘোরে (TotalTimeWhenPlaying ০.০২৫ ≈ ৯°/সে), ওপরে Blur (Add) গ্লো,
         * আর RgbSplitEffect: লাল/সবুজ/নীল চ্যানেল বিটে (BeatCamShake) ছিটকে আলাদা হয়।
         * অ্যাপে সবই একটি VISUALIZER লেয়ার: রিং + গ্লো + RGB স্প্লিট (প্রপার্টি "rgb*"); সব সেটিং, অ্যানিমেশন, রিঅ্যাকশন, মাস্ক এডিটযোগ্য।
         */
        fun ringRgbVisualizer(): LibraryEntry = LibraryEntry(
            id = "builtin:viz:ring_rgb", name = RING_RGB_NAME, aspect = 16f / 9f,
            layer = LayerSpecs.newLayer(LayerType.VISUALIZER).copy(
                id = "viz_ring_rgb", name = RING_RGB_NAME, w = 0.5f, h = 0.5f,
                props = mapOf(
                    "shape" to "ring", "colorMode" to "solid", "c1" to "#FFFFFF",
                    "count" to "64", "inner" to "0.8", "length" to "0.35", "barWidth" to "0.9",
                    "bars" to "solid", "sector" to "full", "thickness" to "0", "gain" to "1.2",
                    "spin" to "9", "pulse" to "0.05", "glow" to "10",
                    "rgb" to "0.02", "rgbBase" to "0.003", "rgbSource" to "BEAT", "rgbAngle" to "0", "rgbShake" to "1",
                ),
            ),
            group = VIZ_GROUP, builtin = true,
        )

        const val RING_SIDES_NAME = "Music Visualizer – Ring (Sides Glow)"
        const val CENTER_BARS_NAME = "Music Visualizer – Center Bars (Mirror)"

        /**
         * "Music Visualizer – Ring (Sides Glow)" — visualizer_13.viz-এর কম্পোজিশন ১: দুটি Bars (ShapePath = Circle, gap ০.৫৮৫,
         * ঘূর্ণন ২৭০°/৯০°, mirror, barWidth ১) = ডানে ও বাঁয়ে ১৫°–১৬৫° (১৫০°) করে দুটি চাপ, ওপর-নিচে ফাঁক; বার বৃত্তের পথের
         * ভেতরে-বাইরে দুদিকে, গায়ে গায়ে লাগানো; রং #FFCF8B; ওপরে BlurEffect (Add) = কমলা (#FF4500) গ্লো।
         * মাপ: পথের ব্যাসার্ধ ≈ ক্যানভাসের উচ্চতার ০.৩ (scale ০.৬)।
         */
        fun ringSidesVisualizer(): LibraryEntry = LibraryEntry(
            id = "builtin:viz:ring_sides", name = RING_SIDES_NAME, aspect = 16f / 9f,
            layer = LayerSpecs.newLayer(LayerType.VISUALIZER).copy(
                id = "viz_ring_sides", name = RING_SIDES_NAME, w = 0.7f, h = 0.7f,
                props = mapOf(
                    "shape" to "ring", "colorMode" to "solid", "c1" to "#FFCF8B",
                    "count" to "220", "inner" to "0.857", "length" to "0.22", "barWidth" to "2",
                    "bars" to "solid", "cap" to "flat", "sector" to "sidesWide", "mirror" to "true", "mirrorAlpha" to "1",
                    "thickness" to "0", "gain" to "1.1", "pulse" to "0", "spin" to "0",
                    "glow" to "18", "glowCustom" to "true", "glowColor" to "#FF4500",
                ),
            ),
            group = VIZ_GROUP, builtin = true,
        )

        /**
         * "Music Visualizer – Center Bars (Mirror)" — visualizer_13.viz-এর কম্পোজিশন ০-এর দুটি Bars (HorizontalLine, বাঁ ও ডান অর্ধেক,
         * ডানটি flipInput): পুরো প্রস্থ জুড়ে ২০০ বার, ক্যানভাসের মাঝের রেখা থেকে ওপরে পূর্ণ রঙে, নিচে ~৪৮% স্বচ্ছ প্রতিফলন (Segment2,
         * barHeightMultiplier −১); বেস দুই কিনারায়, ট্রেবল মাঝখানে; সমতল মাথা, barWidth ০.৫; সাদা → প্রায় স্বচ্ছ সাদা গ্র্যাডিয়েন্ট।
         */
        fun centerBarsVisualizer(): LibraryEntry = LibraryEntry(
            id = "builtin:viz:center_bars", name = CENTER_BARS_NAME, aspect = 16f / 9f,
            layer = LayerSpecs.newLayer(LayerType.VISUALIZER).copy(
                id = "viz_center_bars", name = CENTER_BARS_NAME, w = 1f, h = 0.6f,
                props = mapOf(
                    "shape" to "line", "colorMode" to "gradient", "c1" to "#FFFFFF", "c2" to "#22FFFFFF",
                    "count" to "200", "barWidth" to "0.5", "length" to "0.45", "bars" to "solid", "cap" to "flat",
                    "mirror" to "true", "mirrorAlpha" to "0.48", "freq" to "center", "flip" to "true",
                    "thickness" to "0", "gain" to "1", "glow" to "0",
                ),
            ),
            group = VIZ_GROUP, builtin = true,
        )


        // ------------------------------------------------------------------ ভিডিও (KM MUSIC – "Dill Dunya Ha…") থেকে নেওয়া ভিজ্যুয়ালাইজার সেট
        // প্রতিটি আলাদা এন্ট্রি = আলাদা লেয়ার: যেকোনো টেমপ্লেটে আলাদাভাবে যোগ করা যায়, সব সেটিং/অ্যানিমেশন/রিঅ্যাকশন/মাস্ক এডিটযোগ্য।
        private fun vid(key: String, name: String, type: LayerType, w: Float, h: Float, props: Map<String, String>, opacity: Float = 1f): LibraryEntry =
            LibraryEntry(
                id = "builtin:vid:$key", name = name, aspect = 16f / 9f,
                layer = LayerSpecs.newLayer(type).copy(id = "vid_$key", name = name, w = w, h = h, opacity = opacity, props = props),
                group = VIZ_GROUP, builtin = true,
            )

        /** কার্ডের মাঝের ওয়েভফর্ম: মাঝ থেকে দুদিকে সূচালো (spike) বার, বেস মাঝখানে, শান্ত সময়ে পাতলা বেসলাইন। */
        fun voiceWave(): LibraryEntry = vid(
            "voice_wave", "Voice Wave (Mirror Spike)", LayerType.VISUALIZER, 0.325f, 0.15f,
            mapOf(
                "shape" to "line", "colorMode" to "solid", "c1" to "#FFFFFF", "count" to "56", "barWidth" to "1.25",
                "length" to "0.5", "bars" to "spike", "cap" to "flat", "mirror" to "true", "mirrorAlpha" to "1",
                "freq" to "center", "thickness" to "2", "gain" to "1.25", "glow" to "0",
            ),
        )

        /** লোগোর চারপাশে ঘোরা ৬টি ত্রিপাপড়ি (trefoil) চিহ্ন; বেসে ভেতর-বাইরে নড়ে। */
        fun trefoilOrbit(): LibraryEntry = vid(
            "trefoil_orbit", "Trefoil Orbit Ring", LayerType.VISUALIZER, 0.12f, 0.2133f,
            mapOf(
                "shape" to "ring", "colorMode" to "solid", "c1" to "#FFFFFF", "count" to "6", "inner" to "0.72",
                "length" to "0.2", "bars" to "trefoil", "markerSize" to "0.14", "markerSpin" to "0",
                "sector" to "full", "thickness" to "0", "gain" to "1", "spin" to "40", "pulse" to "0.06",
            ),
        )

        /** বিটে কেন্দ্র থেকে ছড়িয়ে মিলিয়ে যাওয়া ধূসর/সাদা রিং। */
        fun beatRipple(): LibraryEntry = vid(
            "beat_ripple", "Beat Ripple Ring", LayerType.RIPPLE_VIZ, 0.25f, 0.4444f,
            mapOf("color" to "#E6E6E6", "rings" to "2", "minR" to "0.1", "maxR" to "1", "thickness" to "2", "source" to "BASS"),
        )

        /** ওপরের/পাশের ডট ম্যাট্রিক্স প্যাটার্ন। */
        fun dotGrid(): LibraryEntry = vid(
            "dot_grid", "Dot Grid Matrix", LayerType.DOT_GRID, 0.227f, 0.097f,
            mapOf("color" to "#FFFFFF", "cols" to "28", "rows" to "6", "dotSize" to "0.3", "mode" to "twinkle", "opacityMin" to "0.1"),
        )

        /** বিটে পুরো ফ্রেম জুড়ে সাদাটে ঝলক। */
        fun beatFlash(): LibraryEntry = vid(
            "beat_flash", "Beat Flash", LayerType.BEAT_FLASH, 1f, 1f,
            mapOf("color" to "#FFFFFF", "strength" to "0.55", "threshold" to "0.55", "power" to "1.5", "source" to "BEAT"),
        )

        /** ওপর-নিচের কিনারায় ছোটা সবুজ দাগ (ওপরে একদিকে, নিচে উল্টো দিকে)। */
        fun scanDash(): LibraryEntry = vid(
            "scan_dash", "Scan Dash (Green)", LayerType.SCAN_DASH, 1f, 1f,
            mapOf("color" to "#7CFF2A", "edges" to "both", "count" to "2", "length" to "0.12", "thickness" to "5", "inset" to "0.02"),
        )

        /** কোণাকুণি লাল আলোর সুইপ (বেসে উজ্জ্বল হয়)। */
        fun redSweep(): LibraryEntry = vid(
            "red_sweep", "Red Light Sweep", LayerType.LIGHT_STREAKS, 1f, 1f,
            mapOf("color" to "#FF1A1A", "count" to "1", "width" to "0.35", "speed" to "0.12", "angle" to "38", "strength" to "1", "softness" to "0.05", "source" to "BASS"),
        )

        fun sparklePlus(): LibraryEntry = vid(
            "sparkle_plus", "Sparkle + (Plus)", LayerType.PARTICLES, 1f, 1f,
            mapOf("shape" to "plus", "color" to "#FFFFFF", "count" to "6", "size" to "0.022", "speed" to "0.1", "seed" to "11", "beatPulse" to "0.6"),
        )

        fun sparkleX(): LibraryEntry = vid(
            "sparkle_x", "Sparkle × (Cross)", LayerType.PARTICLES, 1f, 1f,
            mapOf("shape" to "x", "color" to "#FFFFFF", "count" to "5", "size" to "0.02", "speed" to "0.1", "seed" to "23", "beatPulse" to "0.6"),
        )

        fun sparkleDiamond(): LibraryEntry = vid(
            "sparkle_diamond", "Sparkle ◇ (Diamond Outline)", LayerType.PARTICLES, 1f, 1f,
            mapOf("shape" to "square", "color" to "#FFFFFF", "count" to "3", "size" to "0.05", "speed" to "0.08", "seed" to "40", "beatPulse" to "0.3"),
        )

        /** কার্ডের ওপর-নিচ কিনারার লাল রেখা (বিটে জ্বলে)। */
        fun cardEdgeLines(): LibraryEntry = vid(
            "card_edge_red", "Card Edge Lines (Red)", LayerType.GLOW_EDGES, 0.54f, 0.256f,
            mapOf("color" to "#FF1E1E", "edges" to "both", "thickness" to "3", "length" to "0.35", "source" to "BEAT"),
        )

        fun beatZoomBlur(): LibraryEntry = vid(
            "beat_zoom_blur", "Beat Zoom Blur", LayerType.MOTION_BLUR, 1f, 1f,
            mapOf("source" to "BEAT", "dir" to "zoom", "amount" to "0.8", "samples" to "6"),
        )

        fun glowBlur(): LibraryEntry = vid(
            "glow_blur", "Glow Blur (Edges)", LayerType.BLUR_EFFECT, 1f, 1f,
            mapOf("mode" to "add", "area" to "edges", "radius" to "8", "strength" to "0.6"),
        )

        /** ভিডিও থেকে নেওয়া সবগুলো (লাইব্রেরির শুরুতে দেখায়)। */
        fun videoSet(): List<LibraryEntry> = listOf(
            voiceWave(), trefoilOrbit(), beatRipple(), dotGrid(), beatFlash(), scanDash(), redSweep(),
            sparklePlus(), sparkleX(), sparkleDiamond(), cardEdgeLines(), beatZoomBlur(), glowBlur(),
        )

        /** Dot + Ring (RGB Split) + Ring (Sides Glow) + Center Bars + ১৭টি ভিজ্যুয়ালাইজার ইফেক্ট — প্রতিটি আলাদা বিল্ট-ইন এন্ট্রি (ট্যাপ করলে লেয়ার যোগ হয়, সব সেটিং এডিটযোগ্য)। */
        fun visualizers(): List<LibraryEntry> =
            videoSet() + listOf(dotVisualizer(), ringRgbVisualizer(), ringSidesVisualizer(), centerBarsVisualizer()) + LayerSpecs.VIZ_PRESETS.map { p ->
            LibraryEntry(
                id = "builtin:viz:${p.key}", name = p.name, aspect = 16f / 9f,
                layer = LayerSpecs.newVisualizer(p).copy(id = "viz_${p.key}"), group = VIZ_GROUP, builtin = true,
            )
        }
    }
}
