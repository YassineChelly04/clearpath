package com.clearpath.blocker

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.clearpath.blocker.ui.AccessibilityHelpSheet
import com.clearpath.blocker.ui.EditorSheet
import com.clearpath.blocker.ui.HomeActions
import com.clearpath.blocker.ui.HomeScreen
import com.clearpath.blocker.ui.ToolsSheet
import com.clearpath.blocker.ui.theme.ClearpathTheme
import com.clearpath.blocker.viewmodel.MainViewModel
import com.clearpath.blocker.viewmodel.Sheet
import com.clearpath.blocker.viewmodel.homeStatus
import java.time.LocalDate
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ClearpathTheme { Root(vm, ::openAccessibility, ::openAppInfo) }
        }
    }

    private fun openAccessibility() = open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    private fun openAppInfo() =
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    private fun open(intent: Intent) {
        runCatching { startActivity(intent) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }
}

@Composable
private fun Root(vm: MainViewModel, openAccessibility: () -> Unit, openAppInfo: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val counts by vm.counts.collectAsStateWithLifecycle()
    val system by vm.system.collectAsStateWithLifecycle()
    val sheet by vm.sheet.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val diagnostics by vm.diagnostics.collectAsStateWithLifecycle()

    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.refresh()
                delay(1000)
            }
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.export(uri)
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.import(uri)
    }
    val today = LocalDate.now()
    val pausedUntil = vm.pausedUntil()
    val actions = remember(vm) {
        HomeActions(
            toggle = vm::toggle,
            edit = vm::openEditor,
            tools = vm::openTools,
            turnOnAccessibility = vm::openAccessibilityHelp,
            openBattery = openAppInfo,
            resume = vm::resume,
            lock = vm::startLock,
            dismissLockFinished = { vm.dismissLockFinished() },
            lockTargetNames = { vm.lockTargets().map { it.name } },
            clockIn = vm::clockIn,
            messageAction = vm::runMessageAction,
            messageDone = vm::clearMessage,
        )
    }
    HomeScreen(
        state = state,
        status = homeStatus(state, system.health, counts.total(today), pausedUntil, system.blindBrowser),
        system = system,
        tries = { counts.on(today, it) },
        pausedUntil = pausedUntil,
        message = message,
        actions = actions,
    )
    when (val s = sheet) {
        is Sheet.Editor -> EditorSheet(
            editor = s,
            lockedUntil = if (state.isLocked(s.draft.id)) vm.lockedUntil() else null,
            check = vm::checkDomain,
            ruleName = vm::ruleName,
            onEdit = vm::edit,
            onSave = vm::saveEditor,
            onDelete = { s.original?.let(vm::delete) },
            onClose = vm::closeSheet,
        )
        Sheet.Tools -> ToolsSheet(
            diagnostics = diagnostics,
            lockedUntil = if (state.lock != null) vm.lockedUntil() else null,
            onPause = vm::pauseAll,
            onExport = { exporter.launch("clearpath-backup.json") },
            onImport = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            onClose = vm::closeSheet,
        )
        Sheet.AccessibilityHelp -> AccessibilityHelpSheet(openAccessibility, openAppInfo, vm::closeSheet)
        null -> Unit
    }
}
