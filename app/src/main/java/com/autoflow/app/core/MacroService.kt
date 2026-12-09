package com.autoflow.app.core

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.autoflow.app.data.ScriptStore
import com.autoflow.app.model.PlayOptions
import com.autoflow.app.model.Script
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

sealed class Pending(val title: String) {
    class Record(val name: String) : Pending("Ghi: $name")
    class Play(val script: Script, val opts: PlayOptions) : Pending("Chạy: ${script.name}")
}

class MacroService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: MacroService? = null
            private set
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlay: OverlayController? = null
    private lateinit var store: ScriptStore
    private var pending: Pending? = null
    private var recorder: Recorder? = null
    private var job: Job? = null
    private var uiJob: Job? = null

    private val phase get() = MacroState.ui.value.phase

    // ---------- vòng đời ----------
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        store = ScriptStore(this)
        overlay = OverlayController(this, ::onPrimary, ::onSecondary, ::onHomeButton, ::onRecentsButton)
        MacroState.serviceConnected.value = true
        uiJob = scope.launch { MacroState.ui.collect { overlay?.render(it) } }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || phase != Phase.Recording) return
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) recorder?.onWindow(e) else recorder?.onEvent(e)
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        instance = null
        MacroState.serviceConnected.value = false
        job?.cancel(); uiJob?.cancel()
        MacroState.ui.value = OverlayUi()
        overlay?.destroy(); overlay = null
    }

    // ---------- API cho Activity ----------
    /** Hiện thanh điều khiển nổi; người dùng mở đúng app rồi bấm "Bắt đầu" -> đếm 3-2-1. */
    fun arm(p: Pending) {
        job?.cancel()
        recorder = null
        pending = p
        val sub = when (p) {
            is Pending.Record -> "Mở ứng dụng / trang web cần ghi rồi bấm Bắt đầu"
            is Pending.Play -> "Mở đúng ${appLabel(this, p.script.pkg)} rồi bấm Bắt đầu"
        }
        MacroState.ui.value = OverlayUi(Phase.Armed, p.title, sub)
    }

    // ---------- nút trên thanh nổi ----------
    private fun onPrimary() {
        when (phase) {
            Phase.Armed -> startCountdown()
            Phase.Recording -> finishRecording()
            Phase.Playing -> { job?.cancel(); toast("Đã dừng"); idle() }
            else -> Unit
        }
    }

    private fun onSecondary() {
        when (phase) {
            Phase.Armed -> idle()
            Phase.Recording -> { performGlobalAction(GLOBAL_ACTION_BACK); recorder?.addBack() }
            else -> Unit
        }
    }

    private fun onHomeButton() {
        if (phase != Phase.Recording) return
        recorder?.addHome()
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun onRecentsButton() {
        if (phase != Phase.Recording) return
        recorder?.addRecents()
        performGlobalAction(GLOBAL_ACTION_RECENTS)
    }

    /** Các app màn hình chính (launcher) trên máy, để nhận ra "đã thoát app". */
    private fun launcherPackages(): Set<String> {
        val i = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME)
        return packageManager.queryIntentActivities(i, 0).map { it.activityInfo.packageName }.toSet()
    }

    private fun ignoredPackages(): Set<String> {
        val ime = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
        return setOfNotNull("com.android.systemui", "android", ime)
    }

    /** Mở app theo package (dùng khi phát bước OPEN_APP). */
    fun launchApp(pkg: String): Boolean {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching { startActivity(i) }.isSuccess
    }

    private fun idle() {
        pending = null; recorder = null; job = null
        MacroState.ui.value = OverlayUi()
    }

    private fun startCountdown() {
        val p = pending ?: return
        if (p is Pending.Play && rootsFor(p.script.pkg).isEmpty()) {
            toast("Chưa ở đúng ứng dụng: ${appLabel(this, p.script.pkg)}")
            return
        }
        job = scope.launch {
            for (n in 3 downTo 1) {
                MacroState.ui.value = OverlayUi(Phase.Countdown, p.title, "", n)
                delay(1000)
            }
            when (p) {
                is Pending.Record -> beginRecording(p)
                is Pending.Play -> beginPlayback(p)
            }
        }
    }

    private fun beginRecording(p: Pending.Record) {
        recorder = Recorder(this, p.name, currentPkg() ?: "unknown", launcherPackages(), ignoredPackages())
        MacroState.ui.value = OverlayUi(Phase.Recording, "● Đang ghi: ${p.name}", "0 bước")
    }

    private fun finishRecording() {
        val script = recorder?.build()
        if (script == null || script.steps.isEmpty()) {
            toast("Chưa ghi thao tác nào")
        } else {
            store.save(script)
            MacroState.scriptsVersion.update { it + 1 }
            toast("Đã lưu \"${script.name}\" · ${script.steps.size} bước")
        }
        idle()
    }

    private fun beginPlayback(p: Pending.Play) {
        MacroState.ui.value = OverlayUi(Phase.Playing, p.title, "")
        val total = p.script.steps.size
        val of = if (p.opts.repeat == 0) "∞" else p.opts.repeat.toString()
        job = scope.launch(Dispatchers.Default) {
            val err = Player(this@MacroService).run(p.script, p.opts) { loop, i ->
                MacroState.ui.update {
                    if (it.phase == Phase.Playing) it.copy(sub = "Lần $loop/$of · bước $i/$total") else it
                }
            }
            withContext(Dispatchers.Main) { toast(err ?: "Hoàn tất"); idle() }
        }
    }

    // ---------- tiện ích cho Player/Recorder ----------
    fun currentPkg(): String? =
        (rootInActiveWindow ?: windows.firstNotNullOfOrNull { it.root })?.packageName?.toString()

    fun rootsFor(pkg: String): List<AccessibilityNodeInfo> {
        val ws = windows.mapNotNull { it.root }.filter { it.packageName == pkg }
        if (ws.isNotEmpty()) return ws
        return listOfNotNull(rootInActiveWindow).filter { it.packageName == pkg }
    }

    suspend fun tap(x: Float, y: Float, durationMs: Long): Boolean = suspendCancellableCoroutine { c ->
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build()
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { if (c.isActive) c.resume(true) }
            override fun onCancelled(d: GestureDescription?) { if (c.isActive) c.resume(false) }
        }, null)
        if (!ok && c.isActive) c.resume(false)
    }

    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean =
        suspendCancellableCoroutine { c ->
            val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
            val g = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build()
            val ok = dispatchGesture(g, object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { if (c.isActive) c.resume(true) }
                override fun onCancelled(d: GestureDescription?) { if (c.isActive) c.resume(false) }
            }, null)
            if (!ok && c.isActive) c.resume(false)
        }

    private fun toast(m: String) = Toast.makeText(applicationContext, m, Toast.LENGTH_SHORT).show()
}
