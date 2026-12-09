package com.autoflow.app.core

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.autoflow.app.model.PlayOptions
import com.autoflow.app.model.Script
import com.autoflow.app.model.Selector
import com.autoflow.app.model.Step
import com.autoflow.app.model.StepType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Phát lại kịch bản: với mỗi bước, tìm node theo selector rồi thực hiện hành động trực tiếp trên node. */
class Player(private val svc: MacroService) {

    /** Trả về null nếu chạy xong, hoặc thông báo lỗi. */
    suspend fun run(script: Script, opts: PlayOptions, onProgress: (loop: Int, step: Int) -> Unit): String? {
        if (script.steps.isEmpty()) return "Kịch bản trống"
        var loop = 0
        while (opts.repeat == 0 || loop < opts.repeat) {
            loop++
            for ((i, st) in script.steps.withIndex()) {
                coroutineContext.ensureActive()
                onProgress(loop, i + 1)
                val wait = if (opts.speed <= 0f) 30L else maxOf(30L, (st.delayMs / opts.speed).toLong())
                delay(wait)
                exec(st, opts.timeoutMs)?.let { return "Bước ${i + 1}: $it" }
            }
        }
        return null
    }

    private suspend fun exec(st: Step, timeout: Long): String? {
        if (st.type == StepType.BACK) {
            withContext(Dispatchers.Main) { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }
            return null
        }
        val sel = st.selector ?: return "thiếu thông tin phần tử"
        val node = awaitNode(sel, timeout) ?: return "không thấy \"${sel.title()}\" trên màn hình"

        return when (st.type) {
            StepType.CLICK -> if (clickNode(node, false)) null else "bấm thất bại"
            StepType.LONG_CLICK -> if (clickNode(node, true)) null else "bấm giữ thất bại"
            StepType.SET_TEXT -> {
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, st.value ?: "")
                }
                if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) null else "không nhập được chữ"
            }
            StepType.SCROLL_FORWARD, StepType.SCROLL_BACKWARD -> {
                val fwd = st.type == StepType.SCROLL_FORWARD
                val target = generateSequence(node) { it.parent }.firstOrNull { it.isScrollable } ?: node
                val act = if (fwd) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (target.performAction(act)) null else "không cuộn được"
            }
            StepType.BACK -> null
        }
    }

    private suspend fun awaitNode(sel: Selector, timeout: Long): AccessibilityNodeInfo? {
        val end = SystemClock.uptimeMillis() + timeout
        while (true) {
            NodeMatcher.find(svc.rootsFor(sel.pkg), sel)?.let { return it }
            if (SystemClock.uptimeMillis() > end) return null
            delay(50)
        }
    }

    private suspend fun clickNode(node: AccessibilityNodeInfo, long: Boolean): Boolean {
        val target = generateSequence(node) { it.parent }
            .firstOrNull { if (long) it.isLongClickable else it.isClickable }
        val act = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        if (target != null && target.performAction(act)) return true
        // Dự phòng: chạm bằng cử chỉ vào giữa node
        val r = Rect().also { node.getBoundsInScreen(it) }
        return withContext(Dispatchers.Main) { svc.tap(r.exactCenterX(), r.exactCenterY(), if (long) 650 else 40) }
    }
}
