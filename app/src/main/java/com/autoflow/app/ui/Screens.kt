@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.autoflow.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.autoflow.app.core.MacroService
import com.autoflow.app.core.MacroState
import com.autoflow.app.core.Pending
import com.autoflow.app.core.appLabel
import com.autoflow.app.data.ScriptStore
import com.autoflow.app.model.PlayOptions
import com.autoflow.app.model.Script
import com.autoflow.app.model.Step
import com.autoflow.app.model.StepType
import kotlinx.coroutines.flow.update

@Composable
fun AppRoot(onHide: () -> Unit, onOpenAccessibility: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ScriptStore(ctx) }
    val connected by MacroState.serviceConnected.collectAsState()
    val version by MacroState.scriptsVersion.collectAsState()
    val scripts = remember(version) { store.list() }

    var detailId by remember { mutableStateOf<String?>(null) }
    var showNew by remember { mutableStateOf(false) }
    var playTarget by remember { mutableStateOf<Script?>(null) }
    var deleteTarget by remember { mutableStateOf<Script?>(null) }

    val detail = scripts.firstOrNull { it.id == detailId }
    BackHandler(enabled = detail != null) { detailId = null }

    if (detail != null) {
        DetailScreen(detail, store, onBack = { detailId = null })
    } else {
        Scaffold(
            topBar = { CenterAlignedTopAppBar(title = { Text("AutoFlow") }) },
            floatingActionButton = {
                if (connected) ExtendedFloatingActionButton(
                    onClick = { showNew = true },
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text("Ghi kịch bản") },
                )
            },
        ) { pad ->
            LazyColumn(
                Modifier.padding(pad).fillMaxSize(),
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!connected) item { PermissionCard(onOpenAccessibility) }
                if (connected && scripts.isEmpty()) item {
                    Text(
                        "Chưa có kịch bản. Bấm “Ghi kịch bản”, mở ứng dụng cần tự động hoá, bấm Bắt đầu rồi thao tác như bình thường.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(scripts, key = { it.id }) { s ->
                    ScriptCard(s, onPlay = { playTarget = s }, onOpen = { detailId = s.id }, onDelete = { deleteTarget = s })
                }
            }
        }
    }

    if (showNew) NewScriptDialog(
        onDismiss = { showNew = false },
        onConfirm = { name ->
            showNew = false
            MacroService.instance?.arm(Pending.Record(name))
            onHide()
        },
    )
    playTarget?.let { s ->
        PlayDialog(
            s,
            onDismiss = { playTarget = null },
            onConfirm = { opts ->
                playTarget = null
                MacroService.instance?.arm(Pending.Play(s, opts))
                onHide()
            },
        )
    }
    deleteTarget?.let { s ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Xoá kịch bản?") },
            text = { Text("“${s.name}” sẽ bị xoá vĩnh viễn.") },
            confirmButton = {
                TextButton(onClick = {
                    store.delete(s.id)
                    MacroState.scriptsVersion.update { it + 1 }
                    deleteTarget = null
                }) { Text("Xoá") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Huỷ") } },
        )
    }
}

@Composable
private fun PermissionCard(onOpen: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cần bật Dịch vụ trợ năng", style = MaterialTheme.typography.titleMedium)
            Text(
                "AutoFlow dùng quyền này để đọc cây giao diện và thực hiện thao tác thay bạn. " +
                    "Vào Trợ năng → Ứng dụng đã cài đặt → AutoFlow → Bật.\n" +
                    "Android 13+ (cài ngoài Play Store): Cài đặt → Ứng dụng → AutoFlow → ⋮ → Cho phép cài đặt bị hạn chế.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onOpen) { Text("Mở cài đặt trợ năng") }
        }
    }
}

@Composable
private fun ScriptCard(s: Script, onPlay: () -> Unit, onOpen: () -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    ElevatedCard(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(s.name, style = MaterialTheme.typography.titleMedium)
            Text(
                "${appLabel(ctx, s.pkg)} · ${s.steps.size} bước",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onPlay) {
                    Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Chạy")
                }
                TextButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp)); Text("Xoá")
                }
            }
        }
    }
}

@Composable
private fun NewScriptDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ghi kịch bản mới") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Tên kịch bản") }, singleLine = true)
                Text(
                    "App sẽ thu nhỏ. Mở đúng ứng dụng/trang web cần ghi, bấm Bắt đầu trên thanh nổi, chờ 3-2-1 rồi thao tác. Xong bấm Kết thúc.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(name.trim().ifEmpty { "Kịch bản mới" }) }) { Text("Tiếp tục") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
}

@Composable
private fun PlayDialog(s: Script, onDismiss: () -> Unit, onConfirm: (PlayOptions) -> Unit) {
    val ctx = LocalContext.current
    var speed by remember { mutableFloatStateOf(1f) }
    var repeat by remember { mutableIntStateOf(1) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tốc độ", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("1×" to 1f, "2×" to 2f, "5×" to 5f, "Tối đa" to 0f).forEach { (l, v) ->
                        FilterChip(selected = speed == v, onClick = { speed = v }, label = { Text(l) })
                    }
                }
                Text("Số lần lặp", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("1" to 1, "5" to 5, "20" to 20, "100" to 100, "∞" to 0).forEach { (l, v) ->
                        FilterChip(selected = repeat == v, onClick = { repeat = v }, label = { Text(l) })
                    }
                }
                Text(
                    "Sau khi bấm Sẵn sàng, hãy mở đúng ${appLabel(ctx, s.pkg)} rồi bấm Bắt đầu trên thanh nổi.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { Button(onClick = { onConfirm(PlayOptions(speed, repeat)) }) { Text("Sẵn sàng") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Huỷ") } },
    )
}

@Composable
private fun DetailScreen(script: Script, store: ScriptStore, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(script.name) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Quay lại") }
                },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            itemsIndexed(script.steps) { i, st ->
                ListItem(
                    headlineContent = { Text("${i + 1}. ${describe(st)}") },
                    supportingContent = { Text("chờ ${st.delayMs} ms" + (st.selector?.let { " · ${it.cls?.substringAfterLast('.') ?: ""}" } ?: "")) },
                    trailingContent = {
                        IconButton(onClick = {
                            val steps = script.steps.toMutableList().also { it.removeAt(i) }
                            store.save(script.copy(steps = steps))
                            MacroState.scriptsVersion.update { it + 1 }
                        }) { Icon(Icons.Default.Delete, "Xoá bước") }
                    },
                )
                HorizontalDivider()
            }
        }
    }
}

private fun describe(st: Step): String {
    val target = st.selector?.title() ?: ""
    return when (st.type) {
        StepType.CLICK -> "Bấm “$target”"
        StepType.LONG_CLICK -> "Bấm giữ “$target”"
        StepType.SET_TEXT -> "Nhập “${st.value}” vào $target"
        StepType.SCROLL_FORWARD -> "Cuộn tới ($target)"
        StepType.SCROLL_BACKWARD -> "Cuộn lui ($target)"
        StepType.BACK -> "Quay lại (Back)"
        StepType.HOME -> "Thoát về màn hình chính (Home)"
        StepType.RECENTS -> "Mở đa nhiệm (Recents)"
        StepType.OPEN_APP -> "Mở ứng dụng ${st.value ?: ""}"
    }
}
