package com.autoflow.app.model

import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.str(k: String): String? = if (has(k) && !isNull(k)) getString(k) else null

enum class StepType { CLICK, LONG_CLICK, SET_TEXT, SCROLL_FORWARD, SCROLL_BACKWARD, BACK, HOME, RECENTS, OPEN_APP }

/** "Dấu vân tay" của một node trong cây giao diện, dùng để tìm lại node lúc phát. */
data class Selector(
    val pkg: String,
    val id: String?,
    val cls: String?,
    val text: String?,
    val desc: String?,
    val label: String?,          // chữ của node con (khi node bấm được không có chữ riêng)
    val path: String,            // đường đi từ gốc cửa sổ: "0/2/1"
    val ancestors: List<String>, // "class|id" từ cha trở lên
    val bounds: List<Int>?,      // l,t,r,b
) {
    /** Node không có id/chữ/mô tả/nhãn -> không nhận diện được bằng nội dung, phải dựa vào toạ độ. */
    val weak: Boolean get() = id == null && text == null && desc == null && label == null

    fun title(): String =
        text ?: desc ?: label ?: id?.substringAfter('/') ?: cls?.substringAfterLast('.') ?: "?"

    fun toJson() = JSONObject().apply {
        put("pkg", pkg)
        id?.let { put("id", it) }
        cls?.let { put("cls", it) }
        text?.let { put("text", it) }
        desc?.let { put("desc", it) }
        label?.let { put("label", it) }
        put("path", path)
        put("ancestors", JSONArray(ancestors))
        bounds?.let { put("bounds", JSONArray(it)) }
    }

    companion object {
        fun fromJson(o: JSONObject) = Selector(
            pkg = o.getString("pkg"),
            id = o.str("id"),
            cls = o.str("cls"),
            text = o.str("text"),
            desc = o.str("desc"),
            label = o.str("label"),
            path = o.optString("path", ""),
            ancestors = o.optJSONArray("ancestors")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(),
            bounds = o.optJSONArray("bounds")?.let { a -> List(a.length()) { a.getInt(it) } },
        )
    }
}

data class Step(
    val type: StepType,
    val selector: Selector?,
    val value: String?,
    val delayMs: Long,
) {
    fun toJson() = JSONObject().apply {
        put("type", type.name)
        put("delay", delayMs)
        value?.let { put("value", it) }
        selector?.let { put("selector", it.toJson()) }
    }

    companion object {
        fun fromJson(o: JSONObject) = Step(
            type = StepType.valueOf(o.getString("type")),
            selector = o.optJSONObject("selector")?.let { Selector.fromJson(it) },
            value = o.str("value"),
            delayMs = o.optLong("delay", 0),
        )
    }
}

data class Script(
    val id: String,
    val name: String,
    val pkg: String,
    val createdAt: Long,
    val steps: List<Step>,
) {
    fun toJson() = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("pkg", pkg)
        put("createdAt", createdAt)
        put("steps", JSONArray(steps.map { it.toJson() }))
    }

    companion object {
        fun fromJson(o: JSONObject): Script {
            val a = o.getJSONArray("steps")
            return Script(
                id = o.getString("id"),
                name = o.getString("name"),
                pkg = o.getString("pkg"),
                createdAt = o.optLong("createdAt"),
                steps = List(a.length()) { Step.fromJson(a.getJSONObject(it)) },
            )
        }
    }
}

/** speed: 1 = đúng nhịp lúc ghi, 2/5 = nhanh hơn, 0 = tối đa. repeat: 0 = lặp vô hạn. */
data class PlayOptions(val speed: Float = 1f, val repeat: Int = 1, val timeoutMs: Long = 6000)
