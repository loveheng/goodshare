package com.zzh.goodshare.ui.media

import com.zzh.goodshare.core.ai.SubtitleFile
import com.zzh.goodshare.core.ai.translationLangOf
import com.zzh.goodshare.wiring.MediaPaths
import java.io.File

/** 字幕文件存取平台面（lib/ai/subtitle.dart SubtitleStore 对位；:core 已落数据面）：
 *  documents/subtitles/{itemId}.srt|.vtt（与附件 documents/shares、标注
 *  documents/annotations 同层的 app 私有目录）。译文文件 = separate 模式产物
 *  `{itemId}.{lang}.srt|.vtt`——此前只落盘 UI 不展示等于用户拿不到，翻译产出
 *  必须可见才有用（behavior/e4-detail-types.md §5）。 */
internal object SubtitleStore {

    /** 块级字幕文件名 stem：blockKey 相对路径转写（`/`→`_`，去 `local://` 前缀）。 */
    fun blockFileStem(blockKey: String): String {
        val rel = if (blockKey.startsWith("local://")) blockKey.substring("local://".length) else blockKey
        return rel.replace(Regex("[/\\\\]"), "_")
    }

    fun dir(): File = File(MediaPaths.base(), "subtitles").apply { mkdirs() }

    fun fileFor(itemId: String, ext: String): File = File(dir(), "$itemId.$ext")

    /** 该条目是否已有字幕产物（导出入口显隐依据）。 */
    fun exists(itemId: String): Boolean = fileFor(itemId, "srt").exists()

    /** 该条目全部字幕文件（主文件 + 各语言译文文件）。 */
    fun listFiles(itemId: String): List<SubtitleFile> {
        val d = dir()
        val out = mutableListOf<SubtitleFile>()
        for (ext in listOf("srt", "vtt")) {
            val main = File(d, "$itemId.$ext")
            if (main.exists()) out.add(SubtitleFile(path = main.path, ext = ext))
        }
        d.listFiles()?.forEach { e ->
            if (!e.isFile) return@forEach
            val lang = translationLangOf(itemId, e.name) ?: return@forEach
            out.add(SubtitleFile(path = e.path, ext = e.extension, lang = lang))
        }
        return out
    }

    /** 读字幕产物 cues（块字幕装载用：解析 srt/vtt → :core parseSrtVtt）。 */
    fun loadCues(blockKey: String, itemId: String): List<com.zzh.goodshare.core.ai.AsrCue> {
        val stem = blockFileStem(blockKey)
        val f = File(dir(), "$itemId.$stem.srt")
        val content = f.takeIf { it.exists() }?.readText() ?: return emptyList()
        return com.zzh.goodshare.core.ai.parseSrtVtt(content)
    }
}
