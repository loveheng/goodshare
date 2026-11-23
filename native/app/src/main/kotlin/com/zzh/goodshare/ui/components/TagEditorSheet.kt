package com.zzh.goodshare.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.ui.theme.Insets
import com.zzh.goodshare.ui.theme.Radii
import kotlinx.coroutines.launch

// 草稿持久化端口已统一为 wiring.DraftPersistencer（T4.2 落装——save(id, targetId, content)/
// load(id)/delete(id) 同形状；TagEditorDefaults.DRAFT_ID = "tag_editor" 键不变）。
// 生成通道引用：com.zzh.goodshare.wiring.DraftPersistencer

/** 草稿键（全局唯一一份标签草稿；输入框里未回车的半截文字按此键落盘，下次打开预填）。 */
object TagEditorDefaults {
    const val DRAFT_ID = "tag_editor"
}

/**
 * 统一标签编辑 Sheet（动词→容器词汇表：「编辑一组小项」唯一容器；behavior §3.5 逐字对位）。
 *
 * InputChip 删 + 回车/＋ 即加（去重去空）；「保存」回传最终 chip 清单，取消回 null 不动数据。
 * 草稿语义：**保存时输入框里未提交的文字直接收为标签**（「打字 → 保存」必须产出标签——
 * 用户报障根因修订）；半截输入只在**取消**时留作持久化草稿（下次打开预填），不丢字。
 * [onClose]：保存回清单、取消/点外部回 null；宿主据此移除组合。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TagEditorSheet(
    initial: List<String>,
    onClose: (List<String>?) -> Unit,
    modifier: Modifier = Modifier,
    draftStore: com.zzh.goodshare.wiring.DraftPersistencer? = null,
) {
    val tags = remember { mutableStateListOf<String>().apply { addAll(initial) } }
    var text by remember { mutableStateOf(TextFieldValue("")) }
    val scope = rememberCoroutineScope()

    fun persistDraft(explicit: String? = null) {
        val store = draftStore ?: return
        val t = (explicit ?: text.text).trim()
        scope.launch { store.save(TagEditorDefaults.DRAFT_ID, "", t) }
    }

    // 打开时预填上次半截草稿
    LaunchedEffect(Unit) {
        val d = draftStore?.load(TagEditorDefaults.DRAFT_ID)
        if (!d.isNullOrEmpty()) text = text.copy(text = d)
    }

    fun add() {
        val t = text.text.trim()
        if (t.isEmpty() || tags.contains(t)) {
            text = TextFieldValue("")
            persistDraft("") // 清空也回写，避免残留旧草稿
            return
        }
        tags.add(t)
        text = TextFieldValue("")
        persistDraft("") // 已变成正式 chip，草稿清空
    }

    ModalBottomSheet(
        onDismissRequest = { onClose(null) }, // 点外部/返回：无持久化（与 Flutter pop(null) 同语义）
        modifier = modifier,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(start = Insets.lg.dp, end = Insets.lg.dp, top = Insets.md.dp, bottom = Insets.xl.dp),
        ) {
            Text("编辑标签", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(Insets.md.dp))
            if (tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Insets.sm.dp),
                    verticalArrangement = Arrangement.spacedBy(Insets.sm.dp),
                ) {
                    for (t in tags) {
                        InputChip(
                            selected = false,
                            onClick = {},
                            label = { Text(t) },
                            trailingIcon = {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "删除标签 $t",
                                    modifier = Modifier
                                        .width(18.dp)
                                        .height(18.dp)
                                        .clickableNoIndication { tags.remove(t) },
                                )
                            },
                        )
                    }
                }
            } else {
                Text("暂无标签，输入添加", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
            }
            Spacer(Modifier.height(Insets.md.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("输入标签，回车变为标签；不回车则留作草稿") },
                    singleLine = true,
                    shape = RoundedCornerShape(Radii.md.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                )
                Spacer(Modifier.width(Insets.sm.dp))
                GoodshareIconButton(onClick = { add() }) {
                    Icon(Icons.Filled.Add, contentDescription = "加入标签")
                }
            }
            Spacer(Modifier.height(Insets.lg.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                GoodshareTextButton(onClick = {
                    // 取消也保留草稿，不丢字
                    persistDraft()
                    onClose(null)
                }) { Text("取消") }
                Spacer(Modifier.width(Insets.sm.dp))
                GoodshareFilledButton(onClick = {
                    // 未提交的输入直接收为标签（「打字 → 保存」必须产出标签）
                    val pending = text.text.trim()
                    if (pending.isNotEmpty() && !tags.contains(pending)) tags.add(pending)
                    persistDraft("")
                    onClose(tags.toList())
                }) { Text("保存") }
            }
        }
    }
}

private fun Modifier.clickableNoIndication(onClick: () -> Unit): Modifier = this.clickable(
    interactionSource = MutableInteractionSource(),
    indication = null,
    onClick = onClick,
)
