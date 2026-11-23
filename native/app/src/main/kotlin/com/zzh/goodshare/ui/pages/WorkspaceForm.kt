package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zzh.goodshare.ui.components.GoodshareFilledButton
import com.zzh.goodshare.ui.components.GoodshareIconButton
import com.zzh.goodshare.ui.components.KnotIllustration
import com.zzh.goodshare.ui.components.ToastKind
import com.zzh.goodshare.ui.components.ToastManager
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii

/** 创建/重命名表单双语义状态（behavior/e4-workspace.md §5）。 */
internal sealed interface WorkspaceFormState {
    data object Create : WorkspaceFormState
    data class Rename(val workspaceId: String, val initialName: String) : WorkspaceFormState
}

/**
 * 创建/重命名整页仪式（mymind「Create new space」参照，2026-10-01 拍板；behavior §5 逐字）：
 * 绳结插画 96 → 衬线标题 → 定位语（仅新建）→ 大号描边名称框（autofocus 居中）→
 * 承诺门主按钮（52 高，名称空 = 实色禁用）；右上角 X 关闭（关闭语义例外口径）。
 * 本页只产名称，写路径在调用方走命令。全屏 Dialog 承载（X/返回键同效关闭）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkspaceForm(state: WorkspaceFormState, onSubmit: (String) -> Unit, onClose: () -> Unit) {
    val isRename = state is WorkspaceFormState.Rename
    val title = if (isRename) "重命名工作区" else "新建工作区"
    val cta = if (isRename) "保存" else "创建"
    var name by rememberSaveable { mutableStateOf(if (isRename) (state as WorkspaceFormState.Rename).initialName else "") }

    fun submit() {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            ToastManager.show("先给工作区起个名字", ToastKind.ERROR)
            return
        }
        onSubmit(trimmed)
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("") },
                    actions = {
                        GoodshareIconButton(onClick = onClose) {
                            Icon(Icons.Outlined.Close, contentDescription = "关闭")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            },
        ) { padding ->
            Box(
                Modifier
                    .padding(padding)
                    .imePadding()
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .widthIn(max = 360.dp)
                        .padding(horizontal = Insets.lg.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    KnotIllustration(height = 96.dp)
                    Spacer(Modifier.height(Insets.lg.dp))
                    Text(
                        title,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif),
                    )
                    if (!isRename) {
                        Spacer(Modifier.height(Insets.md.dp))
                        Text(
                            // 短—长节奏（两句各占一行居中；层级靠行长对比）
                            "聚合点滴记录与热爱。\n不止是为了归档过去，更是为了启发未来。",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = (MaterialTheme.typography.bodyMedium.fontSize.value * 1.6f).sp,
                            ),
                        )
                    }
                    Spacer(Modifier.height(Insets.xxl.dp))
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
                        placeholder = { Text("工作区名称") },
                        shape = RoundedCornerShape(Radii.lg.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                    )
                    Spacer(Modifier.height(Insets.xl.dp))
                    GoodshareFilledButton(
                        onClick = { submit() },
                        enabled = name.trim().isNotEmpty(), // 承诺门：名称空 = 不可点
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text(cta) }
                    Spacer(Modifier.height(Insets.xxl.dp))
                }
            }
        }
    }
}
