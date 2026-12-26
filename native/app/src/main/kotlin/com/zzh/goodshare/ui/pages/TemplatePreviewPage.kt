package com.zzh.goodshare.ui.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zzh.goodshare.core.data.listTemplates
import com.zzh.goodshare.core.data.listWorkspaces
import com.zzh.goodshare.core.model.Template
import com.zzh.goodshare.core.model.Workspace
import com.zzh.goodshare.mcp.AppGraph
import com.zzh.goodshare.ui.components.EmptyStateView
import com.zzh.goodshare.ui.components.GoodshareIconButton
import com.zzh.goodshare.ui.components.LoadingView
import com.zzh.goodshare.ui.components.richtext.RichTextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 模板库——人类只读预览页（ai-template ADR：模板管理权归 AI、人类仅消费）。
 * 按工作区分组展示全部模板；工作区已删除的孤儿模板落入「其他」组兜底；
 * body_md 只读渲染（RichTextView 同源），无任何编辑入口。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TemplatePreviewPage(onExit: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var templates by remember { mutableStateOf<List<Template>>(emptyList()) }
    var workspaces by remember { mutableStateOf<List<Workspace>>(emptyList()) }
    var expandedId by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()
    fun reload() {
        scope.launch(Dispatchers.IO) {
            try {
                templates = AppGraph.repo.listTemplates()
                workspaces = AppGraph.repo.listWorkspaces()
            } catch (e: Exception) {
                android.util.Log.w("TemplatePreview", "[DEGRADE] template_load_failed", e)
            } finally {
                loading = false
            }
        }
    }
    // 首帧 + 外部写入（MCP/AI 管线改模板）+ resume 兜底重读
    RepoReloadEffect { reload() }

    val wsNameById = remember(workspaces) { workspaces.associate { it.id to it.name } }
    // 按工作区分组（保持 updated_at 倒序）；孤儿模板（工作区已删）兜底进「其他」组
    val groups = remember(templates, wsNameById) {
        val known = templates.groupBy { it.workspaceId }
            .mapKeys { (id, _) -> if (wsNameById.containsKey(id)) id else "" }
        linkedMapOf<String?, List<Template>>().apply {
            known.forEach { (id, ts) -> put(id, ts) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GoodshareIconButton(onClick = onExit) {
                            Icon(Icons.Outlined.Close, contentDescription = "关闭")
                        }
                        Text("模板库")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                "由 AI 管理的内容生产模板（只读预览）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            when {
                loading -> androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) { LoadingView() }
                templates.isEmpty() -> androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                    EmptyStateView("暂无模板", modifier = Modifier.align(Alignment.Center))
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    groups.forEach { (wsId, ts) ->
                        val label = wsId?.let { wsNameById[it] } ?: "其他"
                        item("header:$label") {
                            Text(
                                label.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
                            )
                        }
                        items(ts, key = { it.id }) { t ->
                            TemplateTile(
                                template = t,
                                expanded = expandedId == t.id,
                                onToggle = { expandedId = if (expandedId == t.id) null else t.id },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 模板卡：名称 + origin 徽标 + 描述一行；点击展开渲染完整 body_md（只读）。 */
@Composable
private fun TemplateTile(template: Template, expanded: Boolean, onToggle: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable(onClick = onToggle),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    template.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (template.origin == "ai") "AI 托管" else template.origin,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = if (expanded) "收起" else "展开",
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
            if (!template.description.isNullOrEmpty() && template.description!!.trim().isNotEmpty()) {
                Text(
                    template.description!!.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                RichTextView(
                    markdown = template.bodyMd,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    shrinkWrap = true,
                )
            }
        }
    }
}
