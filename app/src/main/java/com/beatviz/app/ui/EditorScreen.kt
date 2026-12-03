package com.beatviz.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import com.beatviz.app.audio.FrameData
import com.beatviz.app.model.AnimType
import com.beatviz.app.render.drawLayerPreview
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beatviz.app.MainVM
import com.beatviz.app.Screen
import com.beatviz.app.data.DefaultTemplate
import com.beatviz.app.model.AudioSource
import com.beatviz.app.model.BorderAnimType
import com.beatviz.app.model.FxAnim
import com.beatviz.app.model.InnerAnimType
import com.beatviz.app.model.KBool
import com.beatviz.app.model.KChoice
import com.beatviz.app.model.KColor
import com.beatviz.app.model.KFont
import com.beatviz.app.model.KImage
import com.beatviz.app.model.KNum
import com.beatviz.app.model.KText
import com.beatviz.app.model.Layer
import com.beatviz.app.model.LayerSpecs
import com.beatviz.app.model.LayerType
import com.beatviz.app.model.Reaction
import com.beatviz.app.model.Target
import com.beatviz.app.model.b
import com.beatviz.app.model.s

@Composable
fun EditorScreen(vm: MainVM) {
    var tab by remember { mutableIntStateOf(0) }
    var saveDialog by remember { mutableStateOf(false) }
    val t = vm.working
    val sel = t.layers.firstOrNull { it.id == vm.selectedLayerId }
    // ডাউনলোড: বর্তমান কাজ (সেভ না করা বদলসহ) .bvt ফাইল হিসেবে ডিভাইসের পছন্দের ফোল্ডারে লেখে
    val download = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u: Uri? ->
        u?.let { vm.exportTemplate(vm.working, it) }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.screen = Screen.PLAYER }) { Text("← ফিরুন") }
            Text(t.name, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.titleSmall)
            OutlinedButton(onClick = { vm.player.toggle() }, enabled = vm.audioReady) {
                Text(if (vm.player.playing) "⏸" else "▶")
            }
            OutlinedButton(
                onClick = { download.launch("${t.name.replace(Regex("[\\\\/:*?\"<>|]"), "_")}.bvt") },
                modifier = Modifier.padding(start = 6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) { Text("⬇ ডাউনলোড", fontSize = 12.sp) }
            OutlinedButton(
                onClick = { vm.exportVideo() },
                enabled = vm.audioReady && !vm.analyzing,
                modifier = Modifier.padding(start = 6.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) { Text("🎬 ভিডিও", fontSize = 12.sp) }
            Button(onClick = { saveDialog = true }, modifier = Modifier.padding(start = 6.dp), contentPadding = PaddingValues(horizontal = 12.dp)) { Text("সেভ") }
        }
        Box(Modifier.weight(0.42f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            TemplateCanvas(vm, t, interactive = true)
        }
        Text("ট্যাপে বাছুন · ভেতরে টেনে সরান · কোণ/ধারের বর্গে রিসাইজ · ওপরের গোল হ্যান্ডেলে ঘোরান", fontSize = 11.sp, color = Color.Gray)
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
            listOf("লেয়ার", "প্রপার্টি", "অ্যানিমেশন", "ক্যানভাস").forEachIndexed { i, n ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(n, fontSize = 13.sp) })
            }
        }
        Box(Modifier.weight(0.58f).fillMaxWidth()) {
            when (tab) {
                0 -> LayersTab(vm) { tab = 2 }
                1 -> if (sel == null) Hint() else PropsTab(vm, sel)
                2 -> if (sel == null) Hint() else AnimTab(vm, sel)
                else -> CanvasTab(vm)
            }
        }
    }

    if (saveDialog) {
        var name by remember { mutableStateOf(t.name) }
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text("টেমপ্লেট সেভ") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("নাম") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.saveWorking(name.ifBlank { "আমার টেমপ্লেট" }); saveDialog = false }) { Text("সেভ") } },
            dismissButton = { TextButton(onClick = { saveDialog = false }) { Text("বাতিল") } },
        )
    }
}

@Composable
private fun Hint() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("আগে একটি লেয়ার নির্বাচন করুন", color = Color.Gray) }
}

// ====================================================================== লেয়ার তালিকা
@Composable
private fun IconBtn(label: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 15.sp, color = color)
    }
}

/** লেয়ারের নামের বদলে তার প্রিভিউ — লেয়ারটি একা, ক্যানভাসে যেমন দেখায় তেমন। */
@Composable
private fun LayerThumb(vm: MainVM, l: Layer, aspect: Float, frame: FrameData, selected: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier
            .alpha(if (l.visible) 1f else 0.35f)
            .clip(shape)
            .background(Color(0xFF14141A))
            .border(if (selected) 1.5.dp else 0.5.dp, if (selected) Color(0xFF00E5FF) else Color(0x44FFFFFF), shape)
            .drawBehind { drawLayerPreview(l, aspect, frame, vm.images) }
    )
}

@Composable
private fun LayersTab(vm: MainVM, onShapeAdded: () -> Unit) {
    val t = vm.working
    val aspect = t.width / t.height.toFloat()
    val demo = remember { FrameData.demo() }
    var shapeDialog by remember { mutableStateOf(false) }
    var libDialog by remember { mutableStateOf(false) }
    var replaceId by remember { mutableStateOf<String?>(null) }
    val addImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? -> u?.let(vm::addImageLayer) }
    val setBg = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? -> u?.let(vm::setBackgroundImage) }
    val replace = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        val id = replaceId
        if (u != null && id != null) { vm.importImageFor(id, "src", u); vm.selectedLayerId = id }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { addImage.launch(arrayOf("image/*")) }) { Text("＋ ছবি", fontSize = 12.sp) }
            OutlinedButton(onClick = { setBg.launch(arrayOf("image/*")) }) { Text("ব্যাকগ্রাউন্ড বদলান", fontSize = 12.sp) }
            OutlinedButton(onClick = { shapeDialog = true }) { Text("＋ শেপ", fontSize = 12.sp) }
            OutlinedButton(onClick = { libDialog = true }) { Text("📚 লাইব্রেরি", fontSize = 12.sp) }
            val selIsViz = t.layers.firstOrNull { it.id == vm.selectedLayerId }
                ?.let { LayerSpecs.isLibraryType(LayerSpecs.migrate(it).type) } == true
            OutlinedButton(
                onClick = { vm.selectedLayerId?.let(vm::saveLayerToLibrary) },
                enabled = selIsViz,
            ) { Text("💾 ইফেক্ট সেভ", fontSize = 12.sp) }
            OutlinedButton(onClick = { vm.addLayer(LayerType.LIGHT_STREAKS) }) { Text("＋ আলোর রেখা", fontSize = 12.sp) }
            OutlinedButton(onClick = { vm.addLayer(LayerType.GLOW_EDGES) }) { Text("＋ এজ", fontSize = 12.sp) }
            val addable = LayerType.entries.filter { it !in LayerSpecs.VISUALIZER_TYPES }
            // সাধারণ লেয়ার ধরনের সাথে ডিফল্ট টেমপ্লেটের "[কপি] ভয়েস কার্ড · VN"-ও — যেকোনো টেমপ্লেটে যোগ করা যায়
            DropdownField("＋ লেয়ার", "", addable.map { it.label } + DefaultTemplate.VOICE_CARD_LABEL, { it }, { label ->
                if (label == DefaultTemplate.VOICE_CARD_LABEL) vm.addVoiceCardLayer()
                else addable.firstOrNull { it.label == label }?.let(vm::addLayer)
            })
        }
        LazyColumn(Modifier.weight(1f)) {
            // ওপরের লেয়ার তালিকার শীর্ষে দেখাই
            items(t.layers.reversed(), key = { it.id }) { l ->
                val selected = l.id == vm.selectedLayerId
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (selected) Color(0x2200E5FF) else Color.Transparent)
                        .clickable { vm.selectedLayerId = l.id }
                        .padding(horizontal = 2.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBtn(if (l.visible) "👁" else "🚫") { vm.updateLayer(l.id) { it.copy(visible = !it.visible) } }
                    LayerThumb(vm, l, aspect, demo, selected, Modifier.weight(1f).height(56.dp))
                    if (LayerSpecs.hasImage(l.type)) {
                        IconBtn("🖼") { replaceId = l.id; replace.launch(arrayOf("image/*")) }
                    }
                    IconBtn("▲") { vm.moveLayer(l.id, +1) }
                    IconBtn("▼") { vm.moveLayer(l.id, -1) }
                    IconBtn("⧉") { vm.duplicateLayer(l.id) }
                    IconBtn("✕", Color(0xFFFF6B6B)) { vm.deleteLayer(l.id) }
                }
            }
        }
    }

    if (libDialog) LibraryDialog(vm) { libDialog = false }

    if (shapeDialog) {
        AlertDialog(
            onDismissRequest = { shapeDialog = false },
            title = { Text("শেপ বাছাই করুন") },
            text = {
                LazyVerticalGrid(GridCells.Fixed(4), Modifier.heightIn(max = 320.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    gridItems(LayerSpecs.SHAPES) { key ->
                        val preview = remember(key) { LayerSpecs.newShapeLayer(key, 100, 100) }
                        Column(
                            Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                vm.addShape(key); shapeDialog = false; onShapeAdded()
                            }.padding(2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.size(54.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF14141A))
                                    .drawBehind { drawLayerPreview(preview, 1f, demo, vm.images) }
                            )
                            Text(LayerSpecs.shapeLabel(key), fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { shapeDialog = false }) { Text("বন্ধ") } },
        )
    }
}

// ====================================================================== লাইব্রেরি (শুধু মিউজিক ভিজ্যুয়ালাইজার ইফেক্ট)
/** লাইব্রেরিতে কেবল ভিজ্যুয়ালাইজার ইফেক্ট; ট্যাপ করলে বর্তমান টেমপ্লেটে যোগ হয়, তারপর সব সেটিং এডিট করা যায়। */
@Composable
private fun LibraryDialog(vm: MainVM, onClose: () -> Unit) {
    val demo = remember { FrameData.demo() }
    val list = vm.libraryEntries
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("📚 ভিজ্যুয়ালাইজার ইফেক্ট") },
        text = {
            LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.heightIn(max = 420.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                gridItems(list, key = { it.id }) { e ->
                    Column(
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable { vm.addFromLibrary(e); onClose() }.padding(2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF14141A))
                                .drawBehind { drawLayerPreview(e.layer, e.aspect, demo, vm.images) }
                        ) {
                            if (!e.builtin) {
                                Box(
                                    Modifier.align(Alignment.TopEnd).size(24.dp).clickable { vm.deleteLibraryEntry(e) },
                                    contentAlignment = Alignment.Center,
                                ) { Text("✕", fontSize = 12.sp, color = Color(0xFFFF6B6B)) }
                            }
                        }
                        Text(e.name, fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text("বন্ধ") } },
    )
}

// ====================================================================== ভিজ্যুয়ালাইজার বাছাই (পুনঃপরিবর্তন)
@Composable
private fun VizPickerDialog(vm: MainVM, onPick: (LayerSpecs.VizPreset) -> Unit, onClose: () -> Unit) {
    val demo = remember { FrameData.demo() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("ভিজ্যুয়ালাইজার বদলান") },
        text = {
            LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.heightIn(max = 420.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                gridItems(LayerSpecs.VIZ_PRESETS, key = { it.key }) { p ->
                    val layer = remember(p.key) { LayerSpecs.newVisualizer(p) }
                    Column(
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable { onPick(p) }.padding(2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF14141A))
                                .drawBehind { drawLayerPreview(layer, 16f / 9f, demo, vm.images) }
                        )
                        Text(p.name, fontSize = 10.sp, maxLines = 1)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text("বন্ধ") } },
    )
}

// ====================================================================== প্রপার্টি
@Composable
private fun PropsTab(vm: MainVM, l: Layer) {
    val pickImage = remember { mutableStateOf("src") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        u?.let { vm.importImageFor(l.id, pickImage.value, it) }
    }
    val fontLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        u?.let { vm.importImageFor(l.id, pickImage.value, it) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(l.name, { n -> vm.updateLayer(l.id) { it.copy(name = n) } }, label = { Text("লেয়ারের নাম") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        Text("অবস্থান ও আকার", style = MaterialTheme.typography.titleSmall)
        // টেমপ্লেটের কিছু লেয়ার ক্যানভাসের বাইরে/অনেক বড় (যেমন আলোর রেখা) — স্লাইডারের সীমা তাদের মান অনুযায়ী বাড়ে
        LabeledSlider("X (অনুভূমিক)", l.x, minOf(-0.2f, l.x), maxOf(1.2f, l.x), step = 0.01f) { v -> vm.updateLayer(l.id) { it.copy(x = v) } }
        LabeledSlider("Y (উল্লম্ব)", l.y, minOf(-0.2f, l.y), maxOf(1.2f, l.y), step = 0.01f) { v -> vm.updateLayer(l.id) { it.copy(y = v) } }
        LabeledSlider("প্রস্থ", l.w, 0.005f, maxOf(1.5f, l.w), step = 0.005f) { v -> vm.updateLayer(l.id) { it.copy(w = v) } }
        LabeledSlider("উচ্চতা", l.h, 0.005f, maxOf(1.5f, l.h), step = 0.005f) { v -> vm.updateLayer(l.id) { it.copy(h = v) } }
        LabeledSlider("ঘূর্ণন", l.rotation, -180f, 180f, step = 1f) { v -> vm.updateLayer(l.id) { it.copy(rotation = v) } }
        LabeledSlider("স্বচ্ছতা", l.opacity, 0f, 1f) { v -> vm.updateLayer(l.id) { it.copy(opacity = v) } }

        if (l.type == LayerType.BLUR_EFFECT || l.type == LayerType.MOTION_BLUR) {
            val srcIds = l.s("sources")
            if (srcIds.isNotEmpty()) {
                val names = srcIds.split(',').map { id -> vm.working.layers.firstOrNull { it.id == id }?.name ?: "—" }
                Text("এই ইফেক্ট শুধু সোর্স লেয়ারগুলোর ওপর কাজ করে (লুকানো থাকলেও): ${names.joinToString(", ")}", fontSize = 11.sp, color = Color.Gray)
            } else {
                Text("এই ইফেক্ট তালিকায় এর নিচের সব লেয়ারের ওপর কাজ করে — ▲▼ দিয়ে জায়গা বদলান।", fontSize = 11.sp, color = Color.Gray)
            }
        } else {
            MaskSection(vm, l)
        }

        if (l.type == LayerType.VISUALIZER) {
            var pick by remember { mutableStateOf(false) }
            Button(onClick = { pick = true }, modifier = Modifier.fillMaxWidth()) { Text("🎛 ভিজ্যুয়ালাইজার বদলান") }
            if (pick) VizPickerDialog(vm, { vm.applyVisualizerPreset(l.id, it); pick = false }) { pick = false }
        }

        Text("${l.type.label} সেটিংস", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        LayerSpecs.specs[l.type].orEmpty().forEach { sp ->
            val cur = l.s(sp.key)
            when (val k = sp.kind) {
                is KColor -> ColorField(sp.label, cur) { vm.setProp(l.id, sp.key, it) }
                is KNum -> {
                    // পূর্ণসংখ্যার মানের সেটিং (বার সংখ্যা, কোণ সংখ্যা…) ১ করে ধাপে চলে; বাকিগুলো স্বয়ংক্রিয় ধাপে
                    val whole = sp.def.toFloatOrNull()?.let { it == Math.round(it).toFloat() } == true &&
                        k.min == Math.round(k.min).toFloat() && k.max == Math.round(k.max).toFloat() && k.max - k.min >= 3f
                    LabeledSlider(sp.label, cur.toFloatOrNull() ?: 0f, k.min, k.max, step = if (whole) 1f else null) { vm.setProp(l.id, sp.key, it.toString()) }
                }
                is KText -> OutlinedTextField(cur, { vm.setProp(l.id, sp.key, it) }, label = { Text(sp.label) }, modifier = Modifier.fillMaxWidth())
                is KBool -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(sp.label, Modifier.weight(1f), fontSize = 13.sp)
                    Switch(cur == "true", { vm.setProp(l.id, sp.key, it.toString()) })
                }
                is KChoice -> Column {
                    Text(sp.label, fontSize = 12.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        k.options.forEach { o ->
                            val txt = if (l.type == LayerType.SHAPE && sp.key == "shape") LayerSpecs.shapeLabel(o) else o
                            FilterChip(cur == o, { vm.setProp(l.id, sp.key, o) }, label = { Text(txt, fontSize = 12.sp) })
                        }
                    }
                }
                is KFont -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(sp.label, Modifier.weight(1f), fontSize = 13.sp)
                    Button(onClick = { pickImage.value = sp.key; fontLauncher.launch(arrayOf("*/*")) }) {
                        Text(if (cur.isEmpty()) "ফন্ট বাছাই" else "ফন্ট বদলান")
                    }
                    if (cur.isNotEmpty()) TextButton(onClick = { vm.setProp(l.id, sp.key, "") }) { Text("ডিফল্ট") }
                }
                is KImage -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(sp.label, Modifier.weight(1f), fontSize = 13.sp)
                    Button(onClick = { pickImage.value = sp.key; launcher.launch(arrayOf("image/*")) }) {
                        Text(if (cur.isEmpty()) "ছবি বাছাই" else "ছবি বদলান")
                    }
                    if (cur.isNotEmpty()) TextButton(onClick = { vm.setProp(l.id, sp.key, "") }) { Text("মুছুন") }
                }
            }
        }
    }
}

/** মাস্ক: অন্য একটি লেয়ারের আকৃতি (স্বচ্ছতা) দিয়ে এই লেয়ার কেটে দেখানো। মাস্ক-লেয়ার লুকানো থাকলেও কাজ করে। */
@Composable
private fun MaskSection(vm: MainVM, l: Layer) {
    val others = vm.working.layers.filter { it.id != l.id && it.type != LayerType.BLUR_EFFECT && it.type != LayerType.MOTION_BLUR }
    val cur = l.s("mask")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("মাস্ক", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        // টেমপ্লেট থেকে আসা মাস্কে একাধিক লেয়ার (কমা-ভাগ) থাকতে পারে — সেটিও তালিকায় ও নামে দেখানো হয়
        val options = listOf("") + others.map { it.id } + (if (cur.isNotEmpty() && others.none { it.id == cur }) listOf(cur) else emptyList())
        DropdownField(
            "মাস্ক-লেয়ার", cur, options,
            { id ->
                if (id.isEmpty()) "নেই"
                else id.split(',').joinToString(" + ") { x -> vm.working.layers.firstOrNull { it.id == x }?.name ?: "—" }
            },
            { id -> vm.setProp(l.id, "mask", id) },
        )
        if (cur.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("উল্টো মাস্ক (মাস্কের বাইরেটুকু দেখাবে)", Modifier.weight(1f), fontSize = 13.sp)
                Switch(l.b("maskInvert"), { vm.setProp(l.id, "maskInvert", it.toString()) })
            }
        }
    }
}

// ====================================================================== অ্যানিমেশন (টাইম-ভিত্তিক + অডিও)
@Composable
private fun AnimTab(vm: MainVM, l: Layer) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (l.type == LayerType.SHAPE || l.type == LayerType.IMAGE) {
            FxSection(vm, l, border = false)
            HorizontalDivider()
            FxSection(vm, l, border = true)
            HorizontalDivider()
        }
        Text(if (l.type == LayerType.SHAPE || l.type == LayerType.IMAGE) "পুরো লেয়ারের অ্যানিমেশন (ভেতর + বর্ডার একসাথে)" else "অ্যানিমেশন — গানের সাথে চলে", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AnimType.entries.forEach { a ->
                FilterChip(
                    l.anim.type == a,
                    { vm.updateLayer(l.id) { c -> c.copy(anim = c.anim.copy(type = a)) } },
                    label = { Text(a.label, fontSize = 12.sp) },
                )
            }
        }
        if (l.anim.type != AnimType.NONE) {
            LabeledSlider("গতি (চক্র/সেকেন্ড; ঋণাত্মক = উল্টো)", l.anim.speed, -4f, 4f) { v ->
                vm.updateLayer(l.id) { c -> c.copy(anim = c.anim.copy(speed = v)) }
            }
            LabeledSlider("মিউজিক সিঙ্ক — গানের তালে তীব্রতা বাড়ে (০ = বন্ধ)", l.anim.boost, 0f, 1f) { v ->
                vm.updateLayer(l.id) { c -> c.copy(anim = c.anim.copy(boost = v)) }
            }
            if (l.anim.boost > 0f) {
                DropdownField("সিগন্যাল", l.anim.source ?: AudioSource.BEAT, AudioSource.entries, { it.label }, { sg ->
                    vm.updateLayer(l.id) { c -> c.copy(anim = c.anim.copy(source = sg)) }
                })
            }
            if (l.anim.type != AnimType.SPIN) {
                LabeledSlider("পরিমাণ", l.anim.amount, 0f, 1f) { v ->
                    vm.updateLayer(l.id) { c -> c.copy(anim = c.anim.copy(amount = v)) }
                }
            }
            if (!vm.audioReady) {
                Text("অ্যানিমেশন শুধু গানের সাথে চলে — আগে গান যোগ করে ▶ চাপুন।", fontSize = 11.sp, color = Color.Gray)
            } else if (!vm.player.playing) {
                Text("গান থামানো থাকলে অ্যানিমেশন স্থির দেখায় — ওপরের ▶ চাপুন।", fontSize = 11.sp, color = Color.Gray)
            }
        }
        HorizontalDivider()
        Text("অডিও রিঅ্যাকশন — গানের তাল অনুযায়ী", style = MaterialTheme.typography.titleSmall)
        ReactionsSection(vm, l)
    }
}

/**
 * শেপ/ছবির ভেতরের অথবা বর্ডারের অ্যানিমেশন তালিকা। কয়টি অ্যানিমেশন থাকবে, প্রতিটি কোন ধরনের, কত গতি/তীব্রতা/রং —
 * সব ব্যবহারকারী ঠিক করেন; প্রতিটি শেপ/ছবির তালিকা সম্পূর্ণ আলাদা।
 */
@Composable
private fun FxSection(vm: MainVM, l: Layer, border: Boolean) {
    val list = if (border) l.borderAnims else l.innerAnims
    val title = if (border) "বর্ডার অ্যানিমেশন" else "ভেতরের অ্যানিমেশন"
    val types: List<String> = if (border) BorderAnimType.entries.map { it.name } else InnerAnimType.entries.map { it.name }
    fun label(n: String): String =
        if (border) runCatching { BorderAnimType.valueOf(n).label }.getOrDefault(n)
        else runCatching { InnerAnimType.valueOf(n).label }.getOrDefault(n)
    fun update(i: Int, f: (FxAnim) -> FxAnim) = if (border) vm.updateBorderAnim(l.id, i, f) else vm.updateInnerAnim(l.id, i, f)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$title (${list.size} টি)", style = MaterialTheme.typography.titleSmall)
        if (list.isEmpty()) Text(if (border) "শুধু ছবি/শেপের দৃশ্যমান অংশের সীমানা বরাবর চলে — স্বচ্ছ অংশে নয়। নিচের বোতামে যোগ করুন।" else "শুধু ছবি/শেপের দৃশ্যমান অংশের ভেতরে চলে — স্বচ্ছ অংশে নয়। নিচের বোতামে যোগ করুন।", fontSize = 11.sp, color = Color.Gray)
        if (!border && l.type == LayerType.SHAPE && l.s("shape") == "ring") {
            Text("রিং-এ ভেতরের অ্যানিমেশন শুধু রিঙের রেখার ওপরেই দেখা যায় (ফাঁকা অংশে নয়)।", fontSize = 11.sp, color = Color.Gray)
        }
        list.forEachIndexed { i, a ->
            Column(Modifier.fillMaxWidth().background(Color(0x22FFFFFF)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}.", fontSize = 13.sp, modifier = Modifier.padding(end = 6.dp))
                    DropdownField("ধরন", a.type, types, { label(it) }, { t -> update(i) { c -> c.copy(type = t) } })
                    TextButton(onClick = { if (border) vm.removeBorderAnim(l.id, i) else vm.removeInnerAnim(l.id, i) }) {
                        Text("✕ মুছুন", color = Color(0xFFFF6B6B))
                    }
                }
                LabeledSlider("গতি (চক্র/সেকেন্ড; ঋণাত্মক = উল্টো)", a.speed, -4f, 4f) { v -> update(i) { c -> c.copy(speed = v) } }
                LabeledSlider("তীব্রতা", a.amount, 0f, 1f) { v -> update(i) { c -> c.copy(amount = v) } }
                if (border) LabeledSlider("বর্ডার পুরুত্ব", a.width, 1f, 30f) { v -> update(i) { c -> c.copy(width = v) } }
                val noColor = !border && a.type == InnerAnimType.COLOR_CYCLE.name || border && a.type == BorderAnimType.COLOR_CYCLE.name ||
                    !border && (a.type == InnerAnimType.ZOOM.name || a.type == InnerAnimType.PAN.name)
                if (!noColor) ColorField("অ্যানিমেশনের রং", a.color) { c -> update(i) { x -> x.copy(color = c) } }
                LabeledSlider("মিউজিক সিঙ্ক — গানের তালে তীব্রতা বাড়ে (০ = বন্ধ)", a.boost, 0f, 1f) { v -> update(i) { c -> c.copy(boost = v) } }
                if (a.boost > 0f) {
                    DropdownField("সিগন্যাল", a.source, AudioSource.entries, { it.label }, { sg -> update(i) { c -> c.copy(source = sg) } })
                }
            }
        }
        Button(onClick = {
            val first = if (border) BorderAnimType.GLOW_PULSE.name else InnerAnimType.SHIMMER.name
            val a = FxAnim(type = first, color = "#FFFFFF", width = 4f, boost = 0.6f)
            if (border) vm.addBorderAnim(l.id, a) else vm.addInnerAnim(l.id, a)
        }) { Text("＋ $title যোগ") }
        if (!vm.audioReady) Text("অ্যানিমেশন গানের সাথে চলে — গান বাছাই করে ▶ চাপলে দেখা যাবে।", fontSize = 11.sp, color = Color.Gray)
    }
}

@Composable
private fun ReactionsSection(vm: MainVM, l: Layer) {
    fun setReactions(f: (List<Reaction>) -> List<Reaction>) = vm.updateLayer(l.id) { it.copy(reactions = f(it.reactions)) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("গানের তাল অনুযায়ী এই লেয়ারে কী ঘটবে — একাধিক রিঅ্যাকশন যোগ করা যায়।", fontSize = 12.sp, color = Color.Gray)
        l.reactions.forEachIndexed { i, r ->
            Column(Modifier.fillMaxWidth().background(Color(0x22FFFFFF)).padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DropdownField("সিগন্যাল", r.source, AudioSource.entries, { it.label }, { s -> setReactions { it.toMutableList().apply { this[i] = r.copy(source = s) } } })
                    TextButton(onClick = { setReactions { it.toMutableList().apply { removeAt(i) } } }) { Text("✕ মুছুন", color = Color(0xFFFF6B6B)) }
                }
                DropdownField("প্রভাব", r.target, Target.entries, { it.label }, { tg ->
                    setReactions { it.toMutableList().apply { this[i] = r.copy(target = tg, amount = r.amount.coerceIn(tg.min, tg.max)) } }
                })
                LabeledSlider("পরিমাণ", r.amount, r.target.min, r.target.max) { v ->
                    setReactions { it.toMutableList().apply { this[i] = r.copy(amount = v) } }
                }
            }
        }
        Button(onClick = { setReactions { it + Reaction() } }) { Text("＋ রিঅ্যাকশন যোগ") }
    }
}

// ====================================================================== ক্যানভাস সাইজ
private class Ratio(val label: String, val w: Int, val h: Int)

private val RATIOS = listOf(
    Ratio("1:1", 1080, 1080), Ratio("4:5", 1080, 1350), Ratio("9:16", 720, 1280),
    Ratio("16:9", 1280, 720), Ratio("4:3", 1280, 960), Ratio("3:4", 960, 1280),
)

@Composable
private fun CanvasTab(vm: MainVM) {
    val t = vm.working
    val cur = t.width / t.height.toFloat()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ক্যানভাস সাইজ (অনুপাত)", style = MaterialTheme.typography.titleSmall)
        RATIOS.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { r ->
                    val on = kotlin.math.abs(cur - r.w / r.h.toFloat()) < 0.01f
                    val col = if (on) Color(0xFF00E5FF) else Color(0x88FFFFFF)
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                            .background(if (on) Color(0x2200E5FF) else Color(0x14FFFFFF))
                            .clickable { vm.setCanvasRatio(r.w, r.h) }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                            val ratio = r.w / r.h.toFloat()
                            val shape = if (ratio >= 1f) Modifier.width(46.dp) else Modifier.height(46.dp)
                            Box(shape.aspectRatio(ratio).border(2.dp, col, RoundedCornerShape(3.dp)))
                        }
                        Text(r.label, fontSize = 13.sp, color = col)
                    }
                }
            }
        }
        Text("বর্তমান: ${t.width}×${t.height}", fontSize = 12.sp, color = Color.Gray)
        Text("সাইজ বদলালে লেয়ারগুলো নতুন ক্যানভাসে খাপ খাইয়ে ছোট/বড় হয়, আকৃতি (গোল, বর্গ) ঠিক থাকে; ফুল-স্ক্রিন ব্যাকগ্রাউন্ড পুরোটাই ঢেকে রাখে।", fontSize = 11.sp, color = Color.Gray)
    }
}
