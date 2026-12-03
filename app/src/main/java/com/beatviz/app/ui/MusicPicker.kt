package com.beatviz.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.beatviz.app.data.MusicItem
import com.beatviz.app.data.MusicScanner
import com.beatviz.app.render.fmtTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun audioPermission(): String =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

/**
 * অ্যাপের ভেতরের মিউজিক বাছাই: ডিভাইসের সব গান এখানেই তালিকায় দেখায়; ট্যাপ করলেই গান লোড হয়ে সঙ্গে সঙ্গে চলতে শুরু করে।
 * (ফাইল ম্যানেজারে যেতে হয় না। অনুমতি না দিলে কেবল তখনই বিকল্প হিসেবে সিস্টেম ফাইল বাছাই দেখানো হয়।)
 */
@Composable
fun MusicPickerDialog(onPick: (Uri, String?) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, audioPermission()) == PackageManager.PERMISSION_GRANTED) }
    var denied by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<MusicItem>?>(null) }
    var query by remember { mutableStateOf("") }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        denied = !ok
    }
    // অনুমতি না দিলেই কেবল বিকল্প পথ
    val fallback = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? -> u?.let { onPick(it, null) } }

    LaunchedEffect(Unit) { if (!granted) permLauncher.launch(audioPermission()) }
    LaunchedEffect(granted) {
        if (granted) items = withContext(Dispatchers.IO) { runCatching { MusicScanner.scan(ctx) }.getOrDefault(emptyList()) }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("🎵 গান বাছাই করুন") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    !granted -> {
                        Text(
                            if (denied) "গান দেখানোর অনুমতি দেওয়া হয়নি। অনুমতি দিন, অথবা বিকল্পভাবে ফাইল বাছাই করুন।"
                            else "ডিভাইসের গানের তালিকা দেখাতে অনুমতি লাগবে…",
                            fontSize = 13.sp,
                        )
                        Button(onClick = { permLauncher.launch(audioPermission()) }) { Text("অনুমতি দিন") }
                        if (denied) OutlinedButton(onClick = { fallback.launch(arrayOf("audio/*")) }) { Text("ফাইল থেকে বাছাই (বিকল্প)") }
                    }
                    items == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    items!!.isEmpty() -> Text("ডিভাইসে কোনো গান পাওয়া যায়নি।", fontSize = 13.sp)
                    else -> {
                        OutlinedTextField(
                            query, { query = it }, label = { Text("গান খুঁজুন") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val q = query.trim()
                        val shown = remember(items, q) {
                            if (q.isEmpty()) items!! else items!!.filter {
                                it.title.contains(q, true) || it.artist.contains(q, true) || it.fileName.contains(q, true)
                            }
                        }
                        Text("${shown.size} টি গান", fontSize = 11.sp, color = Color.Gray)
                        LazyColumn(Modifier.heightIn(max = 380.dp)) {
                            items(shown, key = { it.uri.toString() }) { m ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { onPick(m.uri, m.title) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(m.title, fontSize = 14.sp, maxLines = 1)
                                        if (m.artist.isNotEmpty()) Text(m.artist, fontSize = 11.sp, color = Color.Gray, maxLines = 1)
                                    }
                                    Text(fmtTime(m.durationMs), fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(start = 8.dp))
                                }
                                HorizontalDivider(color = Color(0x22FFFFFF))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text("বন্ধ") } },
    )
}
