package com.beatviz.app

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.beatviz.app.ui.EditorScreen
import com.beatviz.app.ui.ExportScreen
import com.beatviz.app.ui.HomeScreen
import com.beatviz.app.ui.PlayerScreen

class MainActivity : ComponentActivity() {
    private val vm: MainVM by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.systemBarsPadding(), color = MaterialTheme.colorScheme.background) { App(vm) }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        vm.player.pause()
    }
}

@Composable
private fun App(vm: MainVM) {
    val ctx = LocalContext.current

    // প্লেব্যাক অবস্থান প্রতি ফ্রেমে হালনাগাদ
    LaunchedEffect(Unit) {
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            vm.player.tick()
            vm.tickDemo()
        }
    }
    LaunchedEffect(vm.message) {
        vm.message?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); vm.message = null }
    }
    BackHandler(vm.exporting) { vm.cancelExport() }
    BackHandler(!vm.exporting && vm.screen != Screen.HOME) {
        vm.screen = if (vm.screen == Screen.EDITOR) Screen.PLAYER else Screen.HOME
    }
    if (vm.exporting) { ExportScreen(vm); return }
    when (vm.screen) {
        Screen.HOME -> HomeScreen(vm)
        Screen.PLAYER -> PlayerScreen(vm)
        Screen.EDITOR -> EditorScreen(vm)
    }
}
