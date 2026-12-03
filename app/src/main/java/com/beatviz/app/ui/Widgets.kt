package com.beatviz.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beatviz.app.MainVM
import com.beatviz.app.audio.FrameData
import com.beatviz.app.model.Layer
import com.beatviz.app.model.Template
import com.beatviz.app.render.Guides
import com.beatviz.app.render.Handle
import com.beatviz.app.render.ROTATE_HANDLE_OFFSET_DP
import com.beatviz.app.render.applyMove
import com.beatviz.app.render.applyResize
import com.beatviz.app.render.applyRotate
import com.beatviz.app.render.containsPoint
import com.beatviz.app.render.drawGizmo
import com.beatviz.app.render.drawTemplate
import com.beatviz.app.render.hitHandle
import com.beatviz.app.render.topLayerAt
import com.beatviz.app.render.parseColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * টেমপ্লেট প্রিভিউ ক্যানভাস।
 * [frame] draw ফেজে ডাকা হয়, তাই প্লেব্যাকে শুধু redraw হয়, recomposition নয়।
 * [interactive] true হলে: ট্যাপে লেয়ার নির্বাচন; নির্বাচিত লেয়ারে ৮টি রিসাইজ হ্যান্ডেল, ওপরে রোটেশন হ্যান্ডেল,
 * ভেতরে টেনে সরানো, আর সরানো/রিসাইজের সময় স্মার্ট গাইড (ক্যানভাসের ধার/মাঝ ও অন্য লেয়ারের ধার/মাঝে স্ন্যাপ)।
 */
@Composable
fun TemplateCanvas(
    vm: MainVM,
    t: Template,
    modifier: Modifier = Modifier,
    interactive: Boolean = false,
    frame: () -> FrameData = { vm.frame() },
) {
    var sz by remember { mutableStateOf(IntSize(1, 1)) }
    var guides by remember { mutableStateOf<Guides?>(null) }
    var m = modifier
        .aspectRatio(t.width / t.height.toFloat())
        .clip(RoundedCornerShape(6.dp))
        .background(Color.Black)
        .clipToBounds()
        .onSizeChanged { sz = it }
    if (interactive) {
        m = m.pointerInput(Unit) {
            val touch = 22.dp.toPx()
            val rotOff = ROTATE_HANDLE_OFFSET_DP.dp.toPx()
            detectTapGestures { o ->
                val W = sz.width.toFloat()
                val H = sz.height.toFloat()
                val sel = vm.working.layers.firstOrNull { it.id == vm.selectedLayerId }
                // হ্যান্ডেলের ওপর ট্যাপ করলে নির্বাচন বদলায় না
                if (sel != null && hitHandle(sel, W, H, o, touch, rotOff) != Handle.NONE) return@detectTapGestures
                vm.selectedLayerId = topLayerAt(vm.working.layers, W, H, o)?.id
            }
        }.pointerInput(Unit) {
            val touch = 22.dp.toPx()
            val thr = 6.dp.toPx()
            val rotOff = ROTATE_HANDLE_OFFSET_DP.dp.toPx()
            var handle = Handle.NONE
            var start: Layer? = null
            var startPos = Offset.Zero
            detectDragGestures(
                onDragStart = { o ->
                    val W = sz.width.toFloat()
                    val H = sz.height.toFloat()
                    val layers = vm.working.layers
                    var sel = layers.firstOrNull { it.id == vm.selectedLayerId }
                    handle = Handle.NONE
                    if (sel != null) handle = hitHandle(sel, W, H, o, touch, rotOff)
                    if (handle == Handle.NONE) {
                        // হ্যান্ডেলে নয়: নির্বাচিত লেয়ারের ভেতরে হলে সেটাই সরবে, নইলে নিচের লেয়ারটি বেছে নিয়ে সরাব
                        if (sel == null || !containsPoint(sel, W, H, o)) {
                            val hit = topLayerAt(layers, W, H, o)
                            if (hit != null) { vm.selectedLayerId = hit.id; sel = hit }
                        }
                        if (sel != null) handle = Handle.MOVE
                    }
                    start = sel
                    startPos = o
                },
                onDrag = { change, _ ->
                    change.consume()
                    val s0 = start ?: return@detectDragGestures
                    if (handle == Handle.NONE) return@detectDragGestures
                    val W = sz.width.toFloat()
                    val H = sz.height.toFloat()
                    val p = change.position
                    val others = vm.working.layers.filter { it.visible && it.id != s0.id && !(it.w >= 0.98f && it.h >= 0.98f) }
                    val r = when (handle) {
                        Handle.MOVE -> applyMove(s0, p - startPos, W, H, others, thr)
                        Handle.ROTATE -> applyRotate(s0, p, W, H)
                        else -> applyResize(s0, handle, p, W, H, others, thr)
                    }
                    guides = r.guides
                    vm.updateLayer(s0.id) { cur ->
                        cur.copy(x = r.layer.x, y = r.layer.y, w = r.layer.w, h = r.layer.h, rotation = r.layer.rotation)
                    }
                },
                onDragEnd = { guides = null; handle = Handle.NONE; start = null },
                onDragCancel = { guides = null; handle = Handle.NONE; start = null },
            )
        }
    }
    Box(
        m.drawBehind {
            drawTemplate(t, frame(), vm.images)
            if (interactive) {
                drawGizmo(t.layers.firstOrNull { it.id == vm.selectedLayerId }, guides, ROTATE_HANDLE_OFFSET_DP)
            }
        }
    )
}

fun fmt(v: Float): String = if (kotlin.math.abs(v) >= 10f) "%.0f".format(v) else "%.2f".format(v)

/** ধাপের মাপ অনুযায়ী দশমিক ঘর (০.০০৫ → ৩ ঘর, ০.০১ → ২ ঘর, ১ → ০ ঘর)। */
private fun fmtStep(v: Float, step: Float): String {
    var d = 0
    var s = step
    while (d < 4 && kotlin.math.abs(s - Math.round(s)) > 1e-4f) { s *= 10f; d++ }
    return "%.${d}f".format(v)
}

private val STEP_CHOICES = floatArrayOf(0.001f, 0.002f, 0.005f, 0.01f, 0.02f, 0.05f, 0.1f, 0.2f, 0.5f, 1f, 2f, 5f, 10f)

/** রাইডারের পরিসর থেকে স্বয়ংক্রিয় ধাপ: পরিসরের ~১% (সুন্দর সংখ্যায় গোল করা)। */
fun autoStep(min: Float, max: Float): Float {
    // পূর্ণসংখ্যার বড় পরিসর (ডিগ্রি, বার সংখ্যা, পুরুত্ব…) → ১ করে ধাপ
    if (max - min >= 20f && min == Math.round(min).toFloat() && max == Math.round(max).toFloat()) return 1f
    val raw = (max - min) / 100f
    return STEP_CHOICES.firstOrNull { it >= raw - 1e-6f } ?: 10f
}

/** মানকে ধাপের গুণিতকে আটকায় (স্ন্যাপ) ও [min, max]-এ সীমাবদ্ধ করে; ফ্লোট-গোলমাল ছাঁটে। */
fun snapToStep(v: Float, step: Float, min: Float, max: Float): Float {
    val k = Math.round(v / step)
    val snapped = (k * step).coerceIn(min, max)
    return Math.round(snapped * 10000f) / 10000f
}

/** "−" / "+" বোতাম: একবার চাপলে এক ধাপ; চেপে ধরলে ধীরে শুরু করে দ্রুত বাড়ে/কমে। */
@Composable
private fun StepButton(label: String, onStep: () -> Unit) {
    val current by rememberUpdatedState(onStep)
    val scope = rememberCoroutineScope()
    Box(
        Modifier.size(34.dp).clip(CircleShape)
            .border(1.dp, Color(0x66FFFFFF), CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    current()
                    val job = scope.launch {
                        delay(400)
                        while (true) { current(); delay(70) }
                    }
                    tryAwaitRelease()
                    job.cancel()
                })
            },
        contentAlignment = Alignment.Center,
    ) { Text(label, fontSize = 18.sp, color = Color(0xFF00E5FF)) }
}

/**
 * রাইডার + আলাদা "−" ও "+" বোতাম। রাইডার টানলে মান [step]-এর গুণিতকে আটকে যায় (স্ন্যাপ), আর
 * "−"/"+" ঠিক এক ধাপ কমায়/বাড়ায়। [step] না দিলে পরিসরের ~১% স্বয়ংক্রিয়ভাবে ধরা হয়।
 */
@Composable
fun LabeledSlider(label: String, value: Float, min: Float, max: Float, step: Float? = null, onChange: (Float) -> Unit) {
    val st = step ?: autoStep(min, max)
    val cur = value.coerceIn(min, max)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text(fmtStep(value, st), fontSize = 12.sp, color = Color(0xFF00E5FF))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepButton("−") { onChange(snapToStep(cur - st, st, min, max)) }
            Slider(
                cur, { v -> onChange(snapToStep(v, st, min, max)) },
                valueRange = min..max, modifier = Modifier.weight(1f),
            )
            StepButton("+") { onChange(snapToStep(cur + st, st, min, max)) }
        }
    }
}

private val presets = listOf(
    "#FFFFFF", "#000000", "#FF1E1E", "#FF8A00", "#FFD600", "#7CFF2A",
    "#00E5FF", "#2979FF", "#8E7CFF", "#FF2BD6", "#CCCCCC", "#444444",
)

@Composable
fun ColorField(label: String, value: String, onChange: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(parseColor(value)).border(1.dp, Color.Gray, CircleShape))
            OutlinedTextField(
                text,
                { text = it; if (Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$").matches(it)) onChange(it.uppercase()) },
                singleLine = true, modifier = Modifier.weight(1f),
            )
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.forEach { p ->
                Box(Modifier.size(26.dp).clip(CircleShape).background(parseColor(p)).border(1.dp, Color.Gray, CircleShape)
                    .clickable { onChange(p) })
            }
        }
    }
}

@Composable
fun <T> DropdownField(label: String, value: T, options: List<T>, text: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }) { Text("$label: ${text(value)}", fontSize = 12.sp) }
        DropdownMenu(open, { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(text(o)) }, onClick = { onSelect(o); open = false }) }
        }
    }
}
