package com.polemarxos.scanleaf.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.polemarxos.scanleaf.R

@Composable
fun App(vm: AppVM, host: Host) {
    val bar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { for (m in vm.messages) { bar.currentSnackbarData?.dismiss(); bar.showSnackbar(m) } }
    Surface(Modifier.fillMaxSize()) {
        if (vm.locked) { LockScreen(host); return@Surface }
        BackHandler(vm.stack.size > 1) { vm.back() }
        val holder = rememberSaveableStateHolder()
        val s = vm.top
        Box(Modifier.fillMaxSize()) {
            val name = "${vm.stack.lastIndex}/${s::class.simpleName}/${s.docId()}"
            // Every screen starts fresh: otherwise the next one takes over the parts of the last, also half-way through a movement.
            key(name) { holder.SaveableStateProvider(name) {
                when (s) {
                    Screen.Home -> HomeScreen(vm, host)
                    Screen.Camera -> CameraScreen(vm, host)
                    Screen.CardCrop -> CardCropScreen(vm)
                    is Screen.Document -> DocScreen(vm, host, s.doc)
                    is Screen.PageView -> PageScreen(vm, s.doc, s.page)
                    is Screen.Crop -> CropScreen(vm, s.doc, s.page)
                    is Screen.Sign -> SignScreen(vm, s.doc, s.page)
                    is Screen.TextView -> TextScreen(vm, host, s.doc)
                    Screen.Tools -> ToolsScreen(vm)
                    is Screen.Tool -> ToolScreen(vm, host, s.kind)
                    Screen.Settings -> SettingsScreen(vm, host)
                    Screen.Languages -> LanguagesScreen(vm)
                }
            } }
            SnackbarHost(bar, Modifier.align(Alignment.BottomCenter).navPad().padding(bottom = 72.dp))
        }
        vm.progress?.let { ProgressDialog(it) }
        UpdateDialog()
    }
}

@Composable
fun ProgressDialog(p: Progress) = AlertDialog(onDismissRequest = {}, confirmButton = {}, text = {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(p.text)
        val part = p.part
        if (part == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ part }, Modifier.fillMaxWidth())
    }
})

@Composable
fun LockScreen(host: Host) = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    EmptyState(Icons.Default.Lock, stringResource(R.string.locked), stringResource(R.string.locked_text)) { Button(onClick = { host.unlock() }) { Text(stringResource(R.string.unlock)) } }
}
