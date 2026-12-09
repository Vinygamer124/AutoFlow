package com.autoflow.app.core

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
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

/**
 * Phát lại kịch bản. Điểm "thông minh":
 *  - Bước cuộn: bỏ qua nếu phần tử của bước kế tiếp đã hiện; thử nhiều kiểu cuộn (action → action theo hướng → vuốt cử chỉ);
 *    cuộn tới cuối không bị tính là lỗi; không bao giờ làm hỏng cả kịch bản.
 *  - Không thấy phần tử: tự cuộn vùng cuộn để tìm (hướng cuộn gần nhất trước, rồi hướng ngược lại).
 */
class Player(private val svc: MacroService) {

    private enum class Scroll { Moved, End, Failed }

    private var lastFwd = true
    private var lastHorizontal = false

    /** Trả về null nếu chạy xong, hoặc thông báo lỗi. */
    suspend fun run(script: Script, opts: PlayOptions, onProgress: (loop: Int, step: Int) -> Unit): String? {
        if (script.steps.isEmpty()) return "Kịch bản trống"
        var loop = 0
        while (opts.repeat == 0 || loop < opts.repeat) {
            loop++
            lastFwd = true; lastHorizontal = false
            for ((i, st) in script.steps.withIndex()) {
                coroutineContext.ensureActive()
                onProgress(loop, i + 1)
                val wait = if (opts.speed <= 0f) 30L else maxOf(30L, (st.delayMs / opts.speed).toLong())
                delay(wait)
                exec(script, i, st, opts.timeoutMs)?.let { return "Bước ${i + 1}: $it" }
            }
        }
        return null
    }

    private suspend fun exec(script: Script, index: Int, st: Step, timeout: Long): String? {
        if (st.type == StepType.BACK) {
            withContext(Dispatchers.Main) { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }
            return null
        }
        when (st.type) {
            StepType.HOME -> {
                withContext(Dispatchers.Main) { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
                delay(450)
                return null
            }
            StepType.RECENTS -> {
                withContext(Dispatchers.Main) { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) }
                delay(450)
                return null
            }
            StepType.OPEN_APP -> {
                val pkg = st.value ?: return "thiếu tên ứng dụng"
                if (!withContext(Dispatchers.Main) { svc.launchApp(pkg) }) return "không mở được $pkg"
                val end = SystemClock.uptimeMillis() + timeout
                while (SystemClock.uptimeMillis() < end) {
                    if (svc.rootsFor(pkg).isNotEmpty()) return null
                    delay(80)
                }
                return "$pkg không hiện ra"
            }
            else -> Unit
        }
        if (st.type == StepType.SCROLL_FORWARD || st.type == StepType.SCROLL_BACKWARD) {
            execScroll(script, index, st)
            return null // cuộn không bao giờ làm dừng kịch bản; bước kế tiếp sẽ tự tìm phần tử nếu cần
        }
        val sel = st.selector ?: return "thiếu thông tin phần tử"
        // Node "mù" (không id/chữ/mô tả) khó nhận diện: chờ ngắn rồi bấm theo toạ độ đã ghi thay vì báo lỗi
        val node = awaitNode(sel, if (sel.weak) minOf(timeout, 1500L) else timeout)
        if (node == null) {
            if (tapRecordedBounds(st, sel)) return null
            return "không thấy \"${sel.title()}\" trên màn hình"
        }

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
            else -> null
        }
    }

    /** Bấm theo toạ độ đã ghi; chỉ dùng cho node "mù". Trả về true nếu đã bấm. */
    private suspend fun tapRecordedBounds(st: Step, sel: Selector): Boolean {
        val b = sel.bounds ?: return false
        if (!sel.weak || (st.type != StepType.CLICK && st.type != StepType.LONG_CLICK)) return false
        return withContext(Dispatchers.Main) {
            svc.tap((b[0] + b[2]) / 2f, (b[1] + b[3]) / 2f, if (st.type == StepType.LONG_CLICK) 650 else 40)
        }
    }

    // ---------------- cuộn ----------------
    private suspend fun execScroll(script: Script, index: Int, st: Step) {
        val sel = st.selector ?: return
        val forward = st.type == StepType.SCROLL_FORWARD
        val horizontal = st.value == "x"
        lastFwd = forward; lastHorizontal = horizontal

        // Nếu phần tử của bước thao tác kế tiếp đã hiện thì khỏi cuộn
        val next = script.steps.drop(index + 1)
            .firstOrNull { it.selector != null && it.type != StepType.SCROLL_FORWARD && it.type != StepType.SCROLL_BACKWARD }
            ?.selector
        if (next != null && next.pkg == sel.pkg && NodeMatcher.find(svc.rootsFor(sel.pkg), next) != null) return

        var r = scrollOnce(sel.pkg, sel, forward, horizontal)
        if (r == Scroll.Failed) { delay(300); r = scrollOnce(sel.pkg, sel, forward, horizontal) }
    }

    private suspend fun scrollOnce(pkg: String, sel: Selector?, forward: Boolean, horizontal: Boolean): Scroll {
        val roots = svc.rootsFor(pkg)
        val target = scrollTarget(roots, sel) ?: return Scroll.Failed
        val before = NodeMatcher.signature(roots)

        var acted = tryActions(target, forward, horizontal)
        if (!acted) acted = swipeNode(target, forward, horizontal)
        if (!acted) return Scroll.Failed

        delay(180)
        val after = NodeMatcher.signature(svc.rootsFor(pkg))
        if (after != before) return Scroll.Moved

        // Action báo thành công nhưng màn hình không đổi -> thử vuốt thật một lần
        if (swipeNode(target, forward, horizontal)) {
            delay(180)
            if (NodeMatcher.signature(svc.rootsFor(pkg)) != before) return Scroll.Moved
        }
        return Scroll.End
    }

    private fun area(n: AccessibilityNodeInfo): Long {
        val r = Rect().also { n.getBoundsInScreen(it) }
        return r.width().toLong() * r.height()
    }

    private fun scrollTarget(roots: List<AccessibilityNodeInfo>, sel: Selector?): AccessibilityNodeInfo? {
        if (sel != null) {
            NodeMatcher.find(roots, sel)?.let { n ->
                generateSequence(n) { it.parent }.firstOrNull { it.isScrollable }?.let { return it }
                NodeMatcher.scrollables(listOf(n)).maxByOrNull { area(it) }?.let { return it }
            }
        }
        return NodeMatcher.scrollables(roots).maxByOrNull { area(it) }
    }

    private fun tryActions(n: AccessibilityNodeInfo, forward: Boolean, horizontal: Boolean): Boolean {
        val supported = n.actionList.map { it.id }.toSet()
        val ids = listOf(
            if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
            when {
                horizontal && forward -> AccessibilityAction.ACTION_SCROLL_RIGHT.id
                horizontal -> AccessibilityAction.ACTION_SCROLL_LEFT.id
                forward -> AccessibilityAction.ACTION_SCROLL_DOWN.id
                else -> AccessibilityAction.ACTION_SCROLL_UP.id
            },
        )
        for (id in ids) if (id in supported && n.performAction(id)) return true
        return false
    }

    private suspend fun swipeNode(n: AccessibilityNodeInfo, forward: Boolean, horizontal: Boolean): Boolean {
        val r = Rect().also { n.getBoundsInScreen(it) }
        val dm = svc.resources.displayMetrics
        if (!r.intersect(0, 0, dm.widthPixels, dm.heightPixels) || r.width() < 40 || r.height() < 40) return false
        val cx = r.exactCenterX()
        val cy = r.exactCenterY()
        val (x1, y1, x2, y2) = if (horizontal) {
            val a = r.left + r.width() * 0.75f
            val b = r.left + r.width() * 0.25f
            if (forward) listOf(a, cy, b, cy) else listOf(b, cy, a, cy)
        } else {
            val a = r.top + r.height() * 0.75f
            val b = r.top + r.height() * 0.25f
            if (forward) listOf(cx, a, cx, b) else listOf(cx, b, cx, a)
        }
        return withContext(Dispatchers.Main) { svc.swipe(x1, y1, x2, y2, 260) }
    }

    // ---------------- tìm node ----------------
    private suspend fun awaitNode(sel: Selector, timeout: Long): AccessibilityNodeInfo? {
        val start = SystemClock.uptimeMillis()
        val end = start + timeout
        val grace = start + 700
        var searched = false
        while (true) {
            NodeMatcher.find(svc.rootsFor(sel.pkg), sel)?.let { return it }
            val now = SystemClock.uptimeMillis()
            if (now > end) return null
            if (!searched && now > grace) {
                searched = true
                searchByScrolling(sel, end)?.let { return it }
                continue
            }
            delay(50)
        }
    }

    /** Chưa thấy phần tử -> cuộn theo hướng gần nhất (tối đa 12 lần), rồi đảo chiều. */
    private suspend fun searchByScrolling(sel: Selector, deadline: Long): AccessibilityNodeInfo? {
        for (forward in listOf(lastFwd, !lastFwd)) {
            var n = 0
            while (n++ < 12 && SystemClock.uptimeMillis() < deadline) {
                coroutineContext.ensureActive()
                val r = scrollOnce(sel.pkg, null, forward, lastHorizontal)
                NodeMatcher.find(svc.rootsFor(sel.pkg), sel)?.let { return it }
                if (r != Scroll.Moved) break
            }
        }
        return null
    }

    // ---------------- bấm ----------------
    private suspend fun clickNode(node: AccessibilityNodeInfo, long: Boolean): Boolean {
        val target = generateSequence(node) { it.parent }
            .firstOrNull { if (long) it.isLongClickable else it.isClickable }
        val act = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        if (target != null && target.performAction(act)) return true
        val r = Rect().also { node.getBoundsInScreen(it) }
        return withContext(Dispatchers.Main) { svc.tap(r.exactCenterX(), r.exactCenterY(), if (long) 650 else 40) }
    }
}
