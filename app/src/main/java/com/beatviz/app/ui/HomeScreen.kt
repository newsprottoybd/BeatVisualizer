package com.beatviz.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beatviz.app.MainVM
import com.beatviz.app.Screen
import com.beatviz.app.audio.FrameData
import com.beatviz.app.model.Template
import com.beatviz.app.render.fmtTime

@Composable
fun HomeScreen(vm: MainVM) {
    var musicDialog by remember { mutableStateOf(false) }
    val importTpl = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { us: List<Uri> -> if (us.isNotEmpty()) vm.importTemplate(us) }
    var exporting by remember { mutableStateOf<Template?>(null) }
    val exportTpl = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { u: Uri? ->
        val t = exporting
        if (u != null && t != null) vm.exportTemplate(t, u)
        exporting = null
    }
    val demo = remember { FrameData.demo() }

    if (musicDialog) {
        MusicPickerDialog(
            onPick = { uri, name -> musicDialog = false; vm.pickMusic(uri, name) },
            onClose = { musicDialog = false },
        )
    }

    LazyVerticalGrid(
        GridCells.Adaptive(170.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🎵 বিট ভিজ্যুয়ালাইজার", style = MaterialTheme.typography.titleLarge)
                    when {
                        vm.audioReady -> {
                            Text(
                                "✅ ${vm.musicName ?: "গান"} · ${fmtTime(vm.player.durationMs)}" +
                                    if (vm.analyzing) " · ভিজ্যুয়াল প্রস্তুত হচ্ছে ${(vm.progress * 100).toInt()}%" else "",
                                fontSize = 13.sp,
                            )
                            if (vm.analyzing) LinearProgressIndicator(progress = { vm.progress }, modifier = Modifier.fillMaxWidth())
                        }
                        vm.analyzing -> Text("গান লোড হচ্ছে…", fontSize = 13.sp)
                        else -> Text("গান বাছাই করুন — নির্বাচন করলেই চলতে শুরু করবে।", fontSize = 13.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { musicDialog = true }) { Text("গান বাছাই") }
                        OutlinedButton(onClick = { importTpl.launch(arrayOf("*/*")) }) { Text("ফাইল / টেমপ্লেট ইম্পোর্ট") }
                    }
                }
            }
        }
        val def = vm.defaultTemplate
        item(span = { GridItemSpan(maxLineSpan) }) { Text("⭐ ডিফল্ট টেমপ্লেট", style = MaterialTheme.typography.titleMedium) }
        item(key = "default_${def.id}") {
            TemplateCard(
                vm, def, demo, isDefault = true,
                onExport = { exporting = def; exportTpl.launch("${def.name}.bvt") },
            )
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Text("আমার টেমপ্লেট", style = MaterialTheme.typography.titleMedium) }
        if (vm.userTemplates.none { it.id != def.id }) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("এখনো নেই — টেমপ্লেট এডিট করে সেভ করুন, অথবা ZIP/.bvt/PSD/Lottie/SVG/ছবি/ফন্ট ইম্পোর্ট করুন (একসাথে একাধিক ফাইলও চলবে)।", fontSize = 12.sp)
            }
        }
        items(vm.userTemplates.filter { it.id != def.id }, key = { it.id }) { t ->
            TemplateCard(vm, t, demo, onExport = { exporting = t; exportTpl.launch("${t.name}.bvt") }, onDelete = { vm.deleteTemplate(t) })
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Text("রেডিমেড টেমপ্লেট", style = MaterialTheme.typography.titleMedium) }
        items(vm.builtins.filter { it.id != def.id }, key = { it.id }) { t ->
            TemplateCard(vm, t, demo, onExport = { exporting = t; exportTpl.launch("${t.name}.bvt") })
        }
    }
}

@Composable
private fun TemplateCard(
    vm: MainVM, t: Template, demo: FrameData, isDefault: Boolean = false,
    onExport: (() -> Unit)? = null, onDelete: (() -> Unit)? = null,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp)) {
            TemplateCanvas(vm, t, Modifier.fillMaxWidth().clickable { vm.open(t, Screen.PLAYER) }, frame = { demo })
            Text(t.name, Modifier.padding(top = 6.dp), fontSize = 14.sp)
            Row {
                if (!isDefault) {
                    TextButton(onClick = { vm.setDefault(t) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("⭐ ডিফল্ট", fontSize = 12.sp) }
                }
                TextButton(onClick = { vm.open(t, Screen.EDITOR) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("এডিট", fontSize = 12.sp) }
                onExport?.let { TextButton(onClick = it, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("⬇ ডাউনলোড", fontSize = 12.sp) } }
                onDelete?.let { TextButton(onClick = it, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("ডিলিট", fontSize = 12.sp) } }
            }
        }
    }
}
