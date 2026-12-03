package com.beatviz.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beatviz.app.MainVM
import com.beatviz.app.Screen
import com.beatviz.app.render.fmtTime

@Composable
fun PlayerScreen(vm: MainVM) {
    val p = vm.player
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.screen = Screen.HOME }) { Text("← ফিরুন") }
            Text(vm.working.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Button(onClick = { vm.screen = Screen.EDITOR }) { Text("✎ এডিট") }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            TemplateCanvas(vm, vm.working)
        }
        if (vm.features == null) {
            Text(
                if (vm.audioReady && vm.analyzing) "গান চালানো যাবে ▶ — ভিজ্যুয়াল প্রস্তুত হচ্ছে… ${(vm.progress * 100).toInt()}%"
                else if (vm.analyzing) "গান লোড হচ্ছে…"
                else "গান বাছাই করা হয়নি — হোম থেকে গান বাছাই করুন (এখন ডেমো অ্যানিমেশন দেখাচ্ছে)।",
                fontSize = 12.sp,
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(fmtTime(p.positionMs), fontSize = 12.sp)
            Slider(
                value = p.positionMs.toFloat(),
                onValueChange = { p.seekTo(it.toLong()) },
                valueRange = 0f..maxOf(1f, p.durationMs.toFloat()),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text(fmtTime(p.durationMs), fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            OutlinedButton(onClick = { p.seekTo((p.positionMs - 10_000).coerceAtLeast(0)) }) { Text("⏪ ১০স") }
            Button(onClick = { p.toggle() }, modifier = Modifier.padding(horizontal = 12.dp), enabled = vm.audioReady) {
                Text(if (p.playing) "⏸ থামুন" else "▶ চালু")
            }
            OutlinedButton(onClick = { p.seekTo((p.positionMs + 10_000).coerceAtMost(p.durationMs)) }) { Text("১০স ⏩") }
        }
        Button(
            onClick = { vm.exportVideo() },
            enabled = vm.audioReady && !vm.analyzing,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("🎬 ভিডিও ডাউনলোড (গ্যালারিতে)") }
    }
}
