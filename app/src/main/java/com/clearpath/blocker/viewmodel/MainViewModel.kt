package com.clearpath.blocker.viewmodel

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.clearpath.blocker.BlockerApp
import com.clearpath.blocker.data.DayCounts
import com.clearpath.blocker.data.StateCodec.Backup
import com.clearpath.blocker.engine.DomainCheck
import com.clearpath.blocker.model.AppState
import com.clearpath.blocker.model.LockLength
import com.clearpath.blocker.model.Outcome
import com.clearpath.blocker.model.SiteRule
import com.clearpath.blocker.service.BrowserRegistry
import com.clearpath.blocker.service.Diagnostics
import com.clearpath.blocker.service.Health
import com.clearpath.blocker.service.ServiceHealth
import com.clearpath.blocker.ui.format.Phrases
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Sheet {
    data class Editor(
        val draft: SiteRule,
        val original: SiteRule?,
        val domainInput: String,
        val saved: Boolean = false,
    ) : Sheet {
        val isNew get() = original == null
        val changed: Boolean
            get() = if (original == null) domainInput.isNotBlank() else draft != original || domainInput != original.name
    }
    data object Tools : Sheet
    data object AccessibilityHelp : Sheet
}

class Message(val text: String, val action: String? = null, val onAction: () -> Unit = {})

/** What the phone reports. Refreshed on resume and once a second while the app is visible. */
data class SystemState(
    val health: Health = Health.STARTING,
    val accessibilityOn: Boolean = true,
    val batteryOk: Boolean = true,
    val blindBrowser: String? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = BlockerApp.from(application)
    private val repo = app.rules

    val state: StateFlow<AppState> = repo.state
    val counts: StateFlow<DayCounts> = app.attempts.counts
    val diagnostics: StateFlow<Diagnostics> = ServiceHealth.diagnostics

    private val _system = MutableStateFlow(readSystem())
    val system: StateFlow<SystemState> = _system.asStateFlow()

    private val _sheet = MutableStateFlow<Sheet?>(null)
    val sheet: StateFlow<Sheet?> = _sheet.asStateFlow()

    private val _message = MutableStateFlow<Message?>(null)
    val message: StateFlow<Message?> = _message.asStateFlow()

    init {
        if (repo.recovered) {
            repo.recovered = false
            say("Saved settings were damaged. The three core sites are blocked again.")
        }
    }

    private fun readSystem() = SystemState(
        health = ServiceHealth.current(app),
        accessibilityOn = ServiceHealth.isEnabled(app),
        batteryOk = ServiceHealth.isBatteryUnrestricted(app),
        blindBrowser = ServiceHealth.blindBrowser.value?.let(BrowserRegistry::label),
    )

    fun refresh() {
        repo.tick()
        _system.value = readSystem()
        if (_sheet.value == Sheet.AccessibilityHelp && _system.value.health == Health.OK) _sheet.value = null
    }

    // Messages

    private fun say(text: String, action: String? = null, onAction: () -> Unit = {}) {
        _message.value = Message(text, action, onAction)
    }

    fun clearMessage(message: Message) {
        if (_message.value === message) _message.value = null
    }

    fun runMessageAction(message: Message) {
        clearMessage(message)
        message.onAction()
    }

    fun lockedUntil(): String = "Locked until ${clockIn(state.value.lock?.remainingMs ?: 0)}"

    fun clockIn(millis: Long) = Phrases.clockIn(app, millis)

    fun pausedUntil(): String? =
        state.value.pause?.let { clockIn((it.untilElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0)) }

    // Sites

    /** Returns true when the change was made, so the screen can give the matching haptic. */
    fun toggle(rule: SiteRule): Boolean {
        // Tapping a paused site means "block it again now", not "switch it off".
        if (state.value.pause != null && rule.enabled) {
            resume()
            return true
        }
        return report(repo.setEnabled(rule.id, !rule.enabled))
    }

    private fun report(outcome: Outcome): Boolean {
        when (outcome) {
            Outcome.LOCKED -> say(lockedUntil())
            Outcome.SAVE_FAILED -> say(SAVE_FAILED)
            else -> Unit
        }
        return outcome == Outcome.DONE
    }

    fun openEditor(rule: SiteRule?) {
        _sheet.value = if (rule == null) {
            Sheet.Editor(SiteRule(id = UUID.randomUUID().toString(), name = "", domains = emptySet()), null, "")
        } else {
            Sheet.Editor(rule, rule, rule.name)
        }
    }

    fun openTools() {
        _sheet.value = Sheet.Tools
    }

    fun openAccessibilityHelp() {
        _sheet.value = Sheet.AccessibilityHelp
    }

    fun edit(change: (Sheet.Editor) -> Sheet.Editor) {
        (_sheet.value as? Sheet.Editor)?.let { _sheet.value = change(it) }
    }

    fun closeSheet() {
        val open = _sheet.value
        _sheet.value = null
        if (open is Sheet.Editor && open.changed && !open.saved) say("Changes discarded", "Undo") { _sheet.value = open }
    }

    fun checkDomain(editor: Sheet.Editor): DomainCheck = repo.checkDomain(editor.domainInput, editor.draft.id)

    fun ruleName(id: String) = state.value.rules.firstOrNull { it.id == id }?.name ?: "Another site"

    /** Null when saved, otherwise the reason to show in the editor. */
    fun saveEditor(): String? {
        val editor = _sheet.value as? Sheet.Editor ?: return null
        val rule = if (editor.draft.builtIn) editor.draft else editor.draft.copy(domains = setOf(editor.domainInput))
        return when (repo.save(rule.copy(message = rule.message.trim()))) {
            Outcome.DONE -> {
                // The sheet slides away by itself; mark it clean so closing does not report lost changes.
                _sheet.value = editor.copy(saved = true)
                val name = state.value.rules.firstOrNull { it.id == rule.id }?.name.orEmpty()
                say(if (editor.isNew) "$name added" else "Changes saved")
                null
            }
            Outcome.LOCKED -> lockedUntil()
            Outcome.INVALID -> "Check the website address"
            Outcome.SAVE_FAILED -> SAVE_FAILED
        }
    }

    /** Null when deleted, otherwise the reason to show in the editor. */
    fun delete(rule: SiteRule): String? {
        val (index, deleted) = repo.delete(rule.id)
            ?: return if (state.value.isLocked(rule.id)) lockedUntil() else SAVE_FAILED
        (_sheet.value as? Sheet.Editor)?.let { _sheet.value = it.copy(saved = true) }
        say("${deleted.name} deleted", "Undo") { report(repo.restore(index, deleted)) }
        return null
    }

    // Lock and pause

    fun lockTargets() = repo.lockTargets()
    fun startLock(length: LockLength): Boolean = report(repo.startLock(length))
    fun dismissLockFinished() = repo.dismissLockFinished()

    fun pauseAll(minutes: Int) {
        if (report(repo.pauseAll(minutes * 60_000L))) {
            _sheet.value = null
            say("Paused until ${pausedUntil()}", "Resume") { resume() }
        }
    }

    fun resume() {
        report(repo.resume())
    }

    // Backup

    fun export(uri: Uri) = viewModelScope.launch {
        val text = Backup.encode(state.value.rules)
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
            }.isSuccess
        }
        _sheet.value = null
        say(if (ok) "Backup exported" else "Couldn\u2019t write the file. Choose another folder")
    }

    fun import(uri: Uri) = viewModelScope.launch {
        val text = withContext(Dispatchers.IO) {
            runCatching {
                app.contentResolver.openInputStream(uri)!!.use { input ->
                    val buffer = ByteArray(Backup.MAX_BYTES + 1)
                    var size = 0
                    while (size < buffer.size) {
                        val n = input.read(buffer, size, buffer.size - size)
                        if (n < 0) break
                        size += n
                    }
                    if (size > Backup.MAX_BYTES) "" else String(buffer, 0, size)
                }
            }.getOrNull()
        }
        _sheet.value = null
        when (val result = Backup.decode(text.orEmpty())) {
            is Backup.Result.Ok -> {
                val before = state.value.rules
                if (report(repo.replaceRules(result.rules))) {
                    say("${Phrases.sites(result.rules.size)} imported", "Undo") { report(repo.replaceRules(before)) }
                }
            }
            Backup.Result.NotABackup -> say("This isn\u2019t a Clearpath backup")
            Backup.Result.Damaged -> say("This backup is damaged. Nothing was changed")
        }
    }

    private companion object {
        const val SAVE_FAILED = "Couldn\u2019t save. Check free space and try again"
    }
}
