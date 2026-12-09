package com.autoflow.app.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

enum class Phase { Idle, Armed, Countdown, Recording, Playing }

data class OverlayUi(
    val phase: Phase = Phase.Idle,
    val title: String = "",
    val sub: String = "",
    val countdown: Int = 0,
)

/** Trạng thái dùng chung giữa Activity (Compose) và AccessibilityService. */
object MacroState {
    val serviceConnected = MutableStateFlow(false)
    val ui = MutableStateFlow(OverlayUi())
    val scriptsVersion = MutableStateFlow(0)
}

fun appLabel(ctx: Context, pkg: String): String = runCatching {
    val pm = ctx.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
}.getOrDefault(pkg)
