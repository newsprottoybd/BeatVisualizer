package com.beatviz.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beatviz.app.MainVM

/**
 * ভিডিও এক্সপোর্টের প্রগ্রেস স্ক্রিন। এক্সপোর্ট চলার সময় এটিই একমাত্র স্ক্রিন (ক্যানভাস আঁকা বন্ধ থাকে,
 * যাতে রেন্ডারারের ভাগাভাগি-করা অবজেক্টে দুই থ্রেডের সংঘর্ষ না হয়); স্ক্রিন জাগিয়ে রাখা হয়।
 */
@Composable
fun ExportScreen(vm: MainVM) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("🎬 ভিডিও তৈরি হচ্ছে…", style = MaterialTheme.typography.titleLarge)
        Text("${(vm.exportProgress * 100).toInt()}%", fontSize = 28.sp)
        LinearProgressIndicator(progress = { vm.exportProgress }, modifier = Modifier.fillMaxWidth())
        Text(
            "\"${vm.working.name}\" — শেষ হলে ভিডিও সরাসরি গ্যালারিতে (Movies/BeatVisualizer) সেভ হবে।\n" +
                "অ্যাপ খোলা রাখুন ও স্ক্রিন বন্ধ করবেন না।",
            fontSize = 13.sp,
        )
        OutlinedButton(onClick = { vm.cancelExport() }) { Text("বাতিল") }
    }
}
