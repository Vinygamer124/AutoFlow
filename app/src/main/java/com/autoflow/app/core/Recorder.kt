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
) {
    private val steps = ArrayList<Step>()
    private var lastTime = SystemClock.uptimeMillis()
    private var lastScrollTime = 0L

    private fun delayNow(): Long {
        val now = SystemClock.uptimeMillis()
        val d = (now - lastTime).coerceIn(0, 15000)
        lastTime = now
        return d
    }

    private fun publish() = MacroState.ui.update { it.copy(sub = "${steps.size} bước") }

    fun addBack() {
        steps.add(Step(StepType.BACK, null, null, delayNow()))
        publish()
    }

    fun onEvent(e: AccessibilityEvent) {
        val ePkg = e.packageName?.toString() ?: return
        if (ePkg == service.packageName) return // bỏ qua popup/thanh điều khiển của chính app
        val src = e.source ?: return

        when (e.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> add(StepType.CLICK, src, ePkg)
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> add(StepType.LONG_CLICK, src, ePkg)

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

    private fun add(type: StepType, src: android.view.accessibility.AccessibilityNodeInfo, ePkg: String) {
        steps.add(Step(type, NodeMatcher.selectorOf(src, ePkg), null, delayNow()))
        publish()
    }

    fun build() = Script(UUID.randomUUID().toString(), name, pkg, System.currentTimeMillis(), steps.toList())
}
