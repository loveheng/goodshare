package com.zzh.goodshare.core.composer

import java.io.File

/** 段身份计数器：文本真相模型下段是持久对象，拆/合/撤销都按 id 定位，不再依赖段在
 *  序列里的下标（note_seg.dart _segSeq 镜像；会话内递增不持久，无跨会话语义）。 */
private var segSeq = 0

internal fun newSegId(): String {
    segSeq += 1
    return "seg_$segSeq"
}

/** 段：文本或行内媒体（作曲器的最小单元）。 */
sealed class NoteSeg

/** 文本段（所见即所得段状态，2026-10-03 速记同源化拍板）：plain = 编辑区唯一文本，
 *  含线级标记（`- `/`# `），行级身份由 deriveLineRuns 派生视图表达；runs（行内样式）
 *  坐标模型。序列化出口后移至保存/落草稿时。媒体插入拆段时整体替换本对象——UI 侧
 *  每帧读 seg.spans 最新值（活闭包随动对位，无陈旧窗口）。
 *  段身份（持久对象，拆/合/撤销按 id 而非下标定位）。 */
class NoteTextSeg(val id: String = newSegId(), text: String = "") : NoteSeg() {
    var spans: QuickNoteSpans = seedTextTruth(text)
}

/** 行内媒体类别：图片 / 录音 / 视频（便签内嵌视频附件态，2026-10-01 拍板）。 */
enum class NoteMediaKind { IMAGE, AUDIO, VIDEO }

/** 媒体段：url 为 `local://<documents 内相对路径>` 相对标记，绝不写绝对路径；
 *  非 final：媒体替换钩子（长按换文件/音频重录）就地改写。label：图=alt、音/视频=label
 *  （空串=默认文案「录音」/「视频」，序列化时回填）。 */
class NoteMediaSeg(var url: String, val kind: NoteMediaKind, var label: String = "") : NoteSeg() {
    /** 本体文件（渲染预览与删除清理共用同一解析口）。 */
    val file: File get() = File(LocalMedia.resolve(url))
}

/** 撤销文字连击合并窗（连续输入合并为一步，毫秒）与快照栈深上限。 */
const val UNDO_COALESCE_MS = 800L
const val UNDO_CAP = 100

/** 草稿行快照：段序列 → 行编码（与 QuickNoteDraft/静态缓存同源；媒体段第 3 位携带
 *  alt/label，空省略）。文本段 `['t', serializeTextTruthSpans(spans)]`；
 *  媒体段 `['i'|'a'|'v', url, label?]`。 */
fun noteSegsToDraftRows(segs: List<NoteSeg>): List<List<String>> = segs.map { s ->
    when (s) {
        is NoteTextSeg -> listOf("t", serializeTextTruthSpans(s.spans))
        is NoteMediaSeg -> when (s.kind) {
            NoteMediaKind.IMAGE -> if (s.label.isEmpty()) listOf("i", s.url) else listOf("i", s.url, s.label)
            NoteMediaKind.AUDIO -> if (s.label.isEmpty()) listOf("a", s.url) else listOf("a", s.url, s.label)
            NoteMediaKind.VIDEO -> if (s.label.isEmpty()) listOf("v", s.url) else listOf("v", s.url, s.label)
        }
    }
}

/** 保存用段模型（note_composer.dart NoteSegment 镜像；序列化出口后移的唯一收口；
 *  媒体说明空值按默认回填）。 */
sealed class NoteSegment

/** 文本段（可多行；待办模式在序列化时逐行转 `- [ ]`）。 */
data class NoteTextSegment(val text: String) : NoteSegment()

/** 图片段（拍照 / 相册选图，已复制进 app 私有目录）。 */
data class NoteImageSegment(val path: String, val alt: String = "") : NoteSegment()

/** 录音段（仅存音频，转写由详情页手动触发——2026-09-28 拍板口径）。 */
data class NoteAudioSegment(val path: String, val label: String = "录音") : NoteSegment()

/** 视频段（便签内嵌视频附件态；mp4/mov 白名单直入库，SSOT：note-video.md §2）。 */
data class NoteVideoSegment(val path: String, val label: String = "视频") : NoteSegment()

/** 段序列 → 保存用 [NoteSegment]（媒体说明空值按默认回填，与 serializeNoteMd 默认口径一致）。 */
fun noteSegsToNoteSegments(segs: List<NoteSeg>): List<NoteSegment> = segs.map { s ->
    when (s) {
        is NoteTextSeg -> NoteTextSegment(serializeTextTruthSpans(s.spans))
        is NoteMediaSeg -> when (s.kind) {
            NoteMediaKind.IMAGE -> NoteImageSegment(s.url, s.label)
            NoteMediaKind.AUDIO -> NoteAudioSegment(s.url, if (s.label.isEmpty()) "录音" else s.label)
            NoteMediaKind.VIDEO -> NoteVideoSegment(s.url, if (s.label.isEmpty()) "视频" else s.label)
        }
    }
}
