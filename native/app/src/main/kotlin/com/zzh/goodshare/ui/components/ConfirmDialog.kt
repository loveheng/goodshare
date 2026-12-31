package com.zzh.goodshare.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Radii
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * 统一确认弹窗（ui-design §6「裸 AlertDialog 只做快速确认」的单一实现）。
 *
 * 全 App 的删除/清空/放弃改动/重置类二次确认都走这里：按钮档位、取消/确认语义、
 * 危险态红字一处收口。[danger] 为 true 时确认钮用 error 配色，且确认通过后
 * heavyImpact 触感（触感映射表：危险动作通过）；非危险确认无触感（取消/关闭一律无触感）。
 */
internal data class ConfirmRequest(
    val title: String,
    val content: String?,
    val confirmText: String,
    val cancelText: String,
    val danger: Boolean,
    val onResult: (Boolean) -> Unit,
)

object ConfirmDialogs {

    internal val current: MutableState<ConfirmRequest?> = mutableStateOf(null)

    /**
     * 挂起直至用户裁决：true = 确认（danger 档已附 heavyImpact）；false = 取消/点外部。
     * 同一时刻仅承载一个请求（后发覆盖先发，先发以取消收场）。
     */
    suspend fun ask(
        title: String,
        content: String? = null,
        confirmText: String = "确认",
        cancelText: String = "取消",
        danger: Boolean = false,
    ): Boolean = suspendCancellableCoroutine { cont ->
        current.value?.onResult?.invoke(false) // 前请求按取消收场，防悬挂
        lateinit var req: ConfirmRequest
        req = ConfirmRequest(title, content, confirmText, cancelText, danger) { r ->
            if (current.value === req) current.value = null
            if (cont.isActive) cont.resume(r)
        }
        current.value = req
        // 调用方协程被取消（页面离组/重建）时回收孤儿请求，防确认弹窗停留且回调失效。
        cont.invokeOnCancellation {
            if (current.value === req) current.value = null
        }
    }
}

/** 根部宿主（MainActivity 挂一次；收集当前请求渲染 AlertDialog）。 */
@Composable
fun ConfirmDialogHost() {
    val req = ConfirmDialogs.current.value ?: return
    val view = LocalView.current
    AlertDialog(
        onDismissRequest = { req.onResult(false) },
        title = { Text(req.title) },
        text = { req.content?.let { Text(it) } },
        confirmButton = {
            if (req.danger) {
                // danger 确认钮：error 配色 + 确认通过 heavyImpact（触感映射表：危险动作通过）
                Button(
                    onClick = {
                        performHaptic(view, HapticTier.HEAVY)
                        req.onResult(true)
                    },
                    shape = RoundedCornerShape(Radii.lg.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(req.confirmText) }
            } else {
                GoodshareFilledButton(onClick = { req.onResult(true) }) { Text(req.confirmText) }
            }
        },
        dismissButton = {
            GoodshareTextButton(onClick = { req.onResult(false) }) { Text(req.cancelText) }
        },
    )
}
