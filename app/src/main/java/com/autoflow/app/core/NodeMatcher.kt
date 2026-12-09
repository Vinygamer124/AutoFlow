package com.autoflow.app.core

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.autoflow.app.model.Selector
import kotlin.math.hypot

/** Tạo selector từ node lúc ghi và chấm điểm để tìm lại node lúc phát. */
object NodeMatcher {
    private const val THRESHOLD = 5.0

    private fun entry(n: AccessibilityNodeInfo) = "${n.className}|${n.viewIdResourceName ?: ""}"

    fun selectorOf(node: AccessibilityNodeInfo, pkg: String): Selector {
        val idx = ArrayList<Int>()
        val anc = ArrayList<String>()
        var cur = node
        var guard = 0
        while (guard++ < 80) {
            val p = cur.parent ?: break
            var i = -1
            for (k in 0 until p.childCount) if (p.getChild(k) == cur) { i = k; break }
            idx.add(i)
            if (anc.size < 5) anc.add(entry(p))
            cur = p
        }
        val r = Rect().also { node.getBoundsInScreen(it) }
        val text = if (node.isEditable || node.isPassword) null
        else node.text?.toString()?.take(120)?.takeIf { it.isNotBlank() }
        val desc = node.contentDescription?.toString()?.take(120)?.takeIf { it.isNotBlank() }
        return Selector(
            pkg = pkg,
            id = node.viewIdResourceName,
            cls = node.className?.toString(),
            text = text,
            desc = desc,
            label = if (text == null && desc == null) labelOf(node) else null,
            path = idx.reversed().joinToString("/"),
            ancestors = anc,
            bounds = listOf(r.left, r.top, r.right, r.bottom),
        )
    }

    private fun labelOf(node: AccessibilityNodeInfo): String? {
        var budget = 25
        fun walk(n: AccessibilityNodeInfo, depth: Int): String? {
            if (budget-- <= 0 || depth > 4) return null
            n.text?.toString()?.takeIf { it.isNotBlank() }?.let { return it.take(120) }
            n.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { return it.take(120) }
            for (i in 0 until n.childCount) {
                val c = n.getChild(i) ?: continue
                walk(c, depth + 1)?.let { return it }
            }
            return null
        }
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            walk(c, 1)?.let { return it }
        }
        return null
    }

    fun find(roots: List<AccessibilityNodeInfo>, sel: Selector): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0.0
        var visited = 0
        val chain = ArrayList<String>() // phần tử cuối = cha của node đang xét

        fun visit(n: AccessibilityNodeInfo, path: String, depth: Int) {
            if (visited++ > 6000 || depth > 70 || !n.isVisibleToUser) return
            val s = score(n, path, chain, sel)
            if (s > bestScore) { bestScore = s; best = n }
            chain.add(entry(n))
            for (i in 0 until n.childCount) {
                val c = n.getChild(i) ?: continue
                visit(c, if (path.isEmpty()) "$i" else "$path/$i", depth + 1)
            }
            chain.removeAt(chain.size - 1)
        }
        for (r in roots) { chain.clear(); visit(r, "", 0) }
        return if (bestScore >= THRESHOLD) best else null
    }

    private fun score(n: AccessibilityNodeInfo, path: String, chain: List<String>, sel: Selector): Double {
        var s = 0.0
        if (sel.id != null && sel.id == n.viewIdResourceName) s += 5
        if (sel.text != null && sel.text == n.text?.toString()?.take(120)) s += 4
        if (sel.desc != null && sel.desc == n.contentDescription?.toString()?.take(120)) s += 4
        if (sel.label != null && n.isClickable && sel.label == labelOf(n)) s += 3
        if (sel.cls != null && sel.cls == n.className?.toString()) s += 1
        if (sel.path == path) s += 3
        if (s < 3) return s

        if (sel.ancestors.isNotEmpty()) {
            var same = 0
            for ((i, a) in sel.ancestors.withIndex()) {
                if (chain.getOrNull(chain.size - 1 - i) == a) same++
            }
            s += 2.0 * same / sel.ancestors.size
        }
        val b = sel.bounds
        if (b != null) {
            val r = Rect().also { n.getBoundsInScreen(it) }
            val dist = hypot(r.exactCenterX() - (b[0] + b[2]) / 2.0, r.exactCenterY() - (b[1] + b[3]) / 2.0)
            s += 1.0 / (1.0 + dist / 200.0)
        }
        return s
    }

    /** Mọi vùng cuộn đang hiển thị. */
    fun scrollables(roots: List<AccessibilityNodeInfo>): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        var visited = 0
        fun visit(n: AccessibilityNodeInfo, depth: Int) {
            if (visited++ > 6000 || depth > 70 || !n.isVisibleToUser) return
            if (n.isScrollable) out.add(n)
            for (i in 0 until n.childCount) {
                val c = n.getChild(i) ?: continue
                visit(c, depth + 1)
            }
        }
        roots.forEach { visit(it, 0) }
        return out
    }

    /** Hash nội dung đang thấy (chữ + vị trí) để biết màn hình có thật sự dịch chuyển sau khi cuộn không. */
    fun signature(roots: List<AccessibilityNodeInfo>): Int {
        var h = 17
        var visited = 0
        fun visit(n: AccessibilityNodeInfo, depth: Int) {
            if (visited++ > 800 || depth > 70 || !n.isVisibleToUser) return
            val r = Rect().also { n.getBoundsInScreen(it) }
            h = 31 * h + (n.text?.toString()?.hashCode() ?: 0)
            h = 31 * h + (n.contentDescription?.toString()?.hashCode() ?: 0)
            h = 31 * h + r.top * 7 + r.left
            for (i in 0 until n.childCount) {
                val c = n.getChild(i) ?: continue
                visit(c, depth + 1)
            }
        }
        roots.forEach { visit(it, 0) }
        return h
    }
}
