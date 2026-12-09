package com.autoflow.app.data

import android.content.Context
import com.autoflow.app.model.Script
import org.json.JSONObject
import java.io.File

class ScriptStore(ctx: Context) {
    private val dir = File(ctx.filesDir, "scripts").apply { mkdirs() }

    fun list(): List<Script> =
        dir.listFiles { f -> f.extension == "json" }
            ?.mapNotNull { f -> runCatching { Script.fromJson(JSONObject(f.readText())) }.getOrNull() }
            ?.sortedByDescending { it.createdAt }
            ?: emptyList()

    fun save(s: Script) = File(dir, "${s.id}.json").writeText(s.toJson().toString())

    fun delete(id: String) { File(dir, "$id.json").delete() }
}
