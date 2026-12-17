package com.zzh.goodshare.core.share

import com.zzh.goodshare.core.action.CollectCommand
import com.zzh.goodshare.core.action.ItemActionHandler
import com.zzh.goodshare.core.model.InboxItem

/**
 * 系统分享入口（lib/share/share_intake.dart 逐字移植；behavior/e4-capture.md §1）：
 * 把系统 SEND/SEND_MULTIPLE 事件归一成 InboxItem 落库。附件会复制到 app 私有目录
 * （documents/shares/），不依赖源 app 的 content URI。
 * 分层约定：文本/链接写 raw_content（经 TextCollector 支持合并模式），附件写
 * raw_file_path（每附件一条）；human_* 由 AI 队列占位管线填充，此处只入原始层并入队。
 *
 * 入库一律经 [ItemActionHandler]（CollectCommand）——与手动添加、MCP add_item 同源，
 * 共享同一套防呆与入队出口（Human-AI 对称性：写必走动作层）。
 *
 * 平台拆分：本文件为纯编排面（JVM 可测）；Android intent 抽取（EXTRA_TEXT/
 * EXTRA_STREAM/ArrayList）、BitmapFactory 尺寸、MediaMetadataRetriever 时长、
 * ContentResolver 持久化与流复制归 :app 装配层（Ports 注入）。
 * payload 形状坑（lessons share_intake）：字段形状以平台实现取证为准，禁字段名想当然。
 */
enum class SharedKind { TEXT, URL, IMAGE, VIDEO, FILE }

/** 系统分享载荷归一件（对应 Dart SharedMediaFile；TEXT 型正文坑位由 :app 归一口负责）。 */
data class SharedPayload(
    val kind: SharedKind,
    val path: String,
    val message: String? = null,
    val mimeType: String? = null,
)

object ShareIntake {

    /** 来源标识：分享入口拿不到来源 App 信息，统一记为「系统分享」便于溯源。 */
    const val SOURCE_APP = "系统分享"

    /**
     * 事件分类：文本进 texts、附件进 files。
     * 插件 1.9.0 Android 侧把分享文本放进 path（`path ?: text`），message 恒为 null——
     * 文本类型必须以 path 为准，message 仅作兜底（实然照录，:app 归一后同形）。
     */
    fun classify(medias: List<SharedPayload>): Pair<List<String>, List<SharedPayload>> {
        val texts = ArrayList<String>()
        val files = ArrayList<SharedPayload>()
        for (m in medias) {
            when (m.kind) {
                SharedKind.TEXT -> {
                    val t = if (!m.message?.trim().isNullOrEmpty()) m.message!!.trim() else m.path.trim()
                    if (t.isNotEmpty()) texts.add(t)
                }
                SharedKind.URL -> if (m.path.trim().isNotEmpty()) texts.add(m.path.trim())
                SharedKind.IMAGE, SharedKind.VIDEO, SharedKind.FILE -> files.add(m)
            }
        }
        return texts to files
    }

    fun typeOfMedia(m: SharedPayload): String = when (m.kind) {
        SharedKind.IMAGE -> InboxItem.TYPE_IMAGE
        SharedKind.VIDEO -> InboxItem.TYPE_VIDEO
        SharedKind.FILE -> InboxItem.TYPE_DOCUMENT
        SharedKind.URL -> InboxItem.TYPE_URL
        SharedKind.TEXT -> InboxItem.TYPE_NOTE
    }

    /** PDF 判定：mimeType 优先（application/pdf），缺失时按扩展名兜底
     *  （部分分享方不填 mimeType）。PDF 恒走持有路径（content-pipeline §6）。 */
    fun isPdf(f: SharedPayload): Boolean {
        val mime = f.mimeType?.lowercase()
        if (mime != null) return mime == "application/pdf"
        return f.path.lowercase().endsWith(".pdf")
    }

    fun baseName(path: String): String {
        val base = path.substringAfterLast('/')
        return if (base.length > 60) "${base.substring(0, 60)}…" else base
    }
}

/** 平台探测端口（:app 装配注入；JVM 测试以假件替身）。 */
interface ShareIntakePorts {
    /** 图片摄入时解码头取宽高比（渲染占位消灭加载抖动）；探测失败为 null 不挡摄入。 */
    fun probeImageAspect(path: String): Double?

    /** 音视频摄入时探测一次时长（渲染秒显进度条）；探测失败为 null 不挡摄入。 */
    fun probeMediaDurationMs(path: String, type: String): Long?

    /** content:// 尝试持久化读权限（takePersistableUriPermission）；失败/无需 = false/true 语义见实现。 */
    fun persistUri(uri: String): Boolean

    /** 附件落盘（MediaPaths.copyToAppDir 对位）；源失效返回 null。 */
    fun copyToAppDir(path: String): String?
}

/**
 * 分享摄入处理主体（Dart ShareIntake._handle 对位；事件流可能重放 → busy 门防重复入库）。
 */
class ShareIntakeProcessor(
    private val handler: ItemActionHandler,
    private val collector: TextCollector,
    private val ports: ShareIntakePorts,
    private val referenceMode: Boolean = true,
) {
    @Volatile
    private var busy = false

    /** 引用模式（content-pipeline §6/§7）：默认 true——分享摄入不复制原件（仅视频），
     *  直接引用源 URI 并标记 attachState=ref；图片/音频/PDF 分型直存恒复制 owned。 */
    fun handle(medias: List<SharedPayload>) {
        if (busy) return // 事件流可能重放，防重复入库
        busy = true
        try {
            val (texts, files) = ShareIntake.classify(medias)

            for (f in files) {
                val t = ShareIntake.typeOfMedia(f)
                // 尺寸前置（rich-text-component §6.1 V1）/时长预存（rich-text-media §3）：
                // 探测失败为 null 不挡摄入。
                val aspect = if (t == InboxItem.TYPE_IMAGE) ports.probeImageAspect(f.path) else null
                val durationMs = if (t == InboxItem.TYPE_AUDIO || t == InboxItem.TYPE_VIDEO) {
                    ports.probeMediaDurationMs(f.path, t)
                } else {
                    null
                }
                if (referenceMode && t == InboxItem.TYPE_VIDEO && !ShareIntake.isPdf(f)) {
                    // 引用模式：不复制，直接引用源 URI，标记 ref——app 不占用户存储。
                    // 摄入时即刻尝试持久化读权限：授权成功 URI 跨重启可达，失败保持 ref
                    // 语义——失效时由迁移清单页转 owned 兜底。
                    ports.persistUri(f.path)
                    handler.execute(
                        CollectCommand(
                            itemType = t,
                            sourceApp = ShareIntake.SOURCE_APP,
                            humanTitle = ShareIntake.baseName(f.path),
                            rawFilePath = f.path,
                            attachState = InboxItem.ATTACH_REF,
                            aspectRatio = aspect,
                            mediaDurationMs = durationMs,
                        ),
                    )
                } else {
                    // 复制路径：图片/音频（分型直存恒走）+ PDF（恒走）+ 引用模式关闭时全部附件。
                    // 复制失败（如临时 URI 已被回收）：引用模式下**不静默丢弃**——按拍板
                    // （附件引用模式 2026-10-02「失败源走迁移清单页兜底即可」）收 ref，由
                    // 迁移清单页列出（源恢复可达可转 owned，不可达显示失效组），收集事实
                    // 不丢失；PDF「一律持有」拍板（content-pipeline §6）的源失效场景同由本
                    // 兜底承接。引用模式关闭 = 用户显式拒绝 ref 态，维持丢弃（实然照录）。
                    val saved = ports.copyToAppDir(f.path)
                    if (saved == null) {
                        if (referenceMode) {
                            ports.persistUri(f.path)
                            handler.execute(
                                CollectCommand(
                                    itemType = t,
                                    sourceApp = ShareIntake.SOURCE_APP,
                                    humanTitle = ShareIntake.baseName(f.path),
                                    rawFilePath = f.path,
                                    attachState = InboxItem.ATTACH_REF,
                                    aspectRatio = aspect,
                                    mediaDurationMs = durationMs,
                                ),
                            )
                        }
                        continue
                    }
                    handler.execute(
                        CollectCommand(
                            itemType = t,
                            sourceApp = ShareIntake.SOURCE_APP,
                            humanTitle = ShareIntake.baseName(f.path),
                            rawFilePath = saved,
                            aspectRatio = aspect,
                            mediaDurationMs = durationMs,
                        ),
                    )
                }
            }

            for (t in texts) {
                // 文本走 TextCollector：分散/合并模式与入队在其内统一处理
                collector.collectText(t, sourceApp = ShareIntake.SOURCE_APP)
            }
        } catch (_: Exception) {
            // Dart debugPrint('[ShareIntake] handle error') 对位——后台静默落库不崩
            // （:core 无日志面；实然照录：分享摄入异常无用户可见 Toast）
        } finally {
            busy = false
        }
    }
}
