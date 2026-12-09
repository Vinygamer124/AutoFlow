package com.autoflow.app.core

import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import com.autoflow.app.model.Script
import com.autoflow.app.model.Step
import com.autoflow.app.model.StepType
import kotlinx.coroutines.flow.update
import java.util.UUID

class Recorder(
    private val service: MacroService,
    private val name: String,
    private val pkg: String,
    private val launchers: Set<String>,
    private val ignored: Set<String>,
) {
    private val steps = ArrayList<Step>()
    private var lastTime = SystemClock.uptimeMillis()
    private var lastScrollTime = 0L
    private var foreground: String = pkg
    private var lastNavTime = 0L // lần cuối bấm Back/Home/Đa nhiệm trên thanh nổi

    private fun delayNow(): Long {
        val now = SystemClock.uptimeMillis()
        val d = (now - lastTime).coerceIn(0, 15000)
        lastTime = now
        return d
    }

    private fun publish() = MacroState.ui.update { it.copy(sub = "${steps.size} bước") }

    private fun nav(type: StepType) {
        lastNavTime = SystemClock.uptimeMillis()
        steps.add(Step(type, null, null, delayNow()))
        publish()
    }

    fun addBack() = nav(StepType.BACK)
    fun addHome() = nav(StepType.HOME)
    fun addRecents() = nav(StepType.RECENTS)

    /** Phát hiện thoát app / mở app / đa nhiệm bằng cử chỉ hệ thống (vuốt về Home, vuốt đa nhiệm...). */
    fun onWindow(e: AccessibilityEvent) {
        val p = e.packageName?.toString() ?: return
        if (p == service.packageName || p in ignored) return
        val cls = e.className?.toString().orEmpty()
        val now = SystemClock.uptimeMillis()
        val byButton = now - lastNavTime < 1800 // vừa bấm nút trên thanh nổi -> đã ghi rồi

        if (p in launchers) {
            val recents = cls.contains("Recents", ignoreCase = true)
            if (recents) {
                if (!byButton && steps.lastOrNull()?.type != StepType.RECENTS) nav(StepType.RECENTS)
            } else if (foreground != p) {
                if (!byButton && steps.lastOrNull()?.type != StepType.HOME) nav(StepType.HOME)
            }
            foreground = p
        } else if (p != foreground) {
            // Chỉ ghi "mở app" khi app được mở từ màn hình chính / đa nhiệm
            if (foreground in launchers) {
                steps.add(Step(StepType.OPEN_APP, null, p, delayNow()))
                publish()
            }
            foreground = p
        }
    }

    fun onEvent(e: AccessibilityEvent) {
        val ePkg = e.packageName?.toString() ?: return
        if (ePkg == service.packageName) return // bỏ qua popup/thanh điều khiển của chính app
        val src = e.source ?: return

        when (e.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> add(StepType.CLICK, src, ePkg, e)
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> add(StepType.LONG_CLICK, src, ePkg, e)

            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                if (e.isPassword || src.isPassword || !src.isEditable) return // không ghi mật khẩu
                val sel = NodeMatcher.selectorOf(src, ePkg)
                val value = e.text.joinToString("")
                val last = steps.lastOrNull()
                if (last != null && last.type == StepType.SET_TEXT && last.selector?.path == sel.path) {
                    steps[steps.size - 1] = last.copy(value = value) // gộp các lần gõ liên tiếp
                } else {
                    steps.add(Step(StepType.SET_TEXT, sel, value, delayNow()))
                }
                publish()
            }

            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val type = when {
                    e.scrollDeltaY > 0 || e.scrollDeltaX > 0 -> StepType.SCROLL_FORWARD
                    e.scrollDeltaY < 0 || e.scrollDeltaX < 0 -> StepType.SCROLL_BACKWARD
                    else -> return
                }
                val now = SystemClock.uptimeMillis()
                val sel = NodeMatcher.selectorOf(src, ePkg)
                val last = steps.lastOrNull()
                val merge = last != null && last.type == type &&
                    last.selector?.path == sel.path && now - lastScrollTime < 700
                lastScrollTime = now
                if (merge) return // một cú vuốt dài chỉ ghi một bước
                val axis = if (e.scrollDeltaX != 0 && e.scrollDeltaY == 0) "x" else "y"
                steps.add(Step(type, sel, axis, delayNow()))
                publish()
            }
        }
    }

    private fun add(
        type: StepType,
        src: android.view.accessibility.AccessibilityNodeInfo,
        ePkg: String,
        e: AccessibilityEvent,
    ) {
        var sel = NodeMatcher.selectorOf(src, ePkg)
        // Node có thể đã biến mất / chưa kịp có chữ lúc đọc -> lấy chữ ngay trên sự kiện để selector bớt "mù"
        if (sel.text == null && sel.desc == null) {
            val t = e.text.joinToString(" ").trim().take(120).takeIf { it.isNotEmpty() && !src.isEditable }
            val d = e.contentDescription?.toString()?.trim()?.take(120)?.takeIf { it.isNotEmpty() }
            if (t != null || d != null) sel = sel.copy(text = t, desc = d, label = null)
        }
        steps.add(Step(type, sel, null, delayNow()))
        publish()
    }

    fun build() = Script(UUID.randomUUID().toString(), name, pkg, System.currentTimeMillis(), steps.toList())
}
