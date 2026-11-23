package com.zzh.goodshare.ui.media

import com.zzh.goodshare.core.ai.AsrCue
import java.io.File

/** 块字幕文件重算（SubtitleStore.saveBlock 对位；拍板 18③）：cue 序列 → SRT/VTT
 *  双文件写盘。文件名 = itemId.blockFileStem(blockKey).{srt,vtt}（与 loadCues
 *  读回同源）。一处编辑三处生效：页面双视图/播放器字幕轨/导出文件同源。 */
internal object SubtitleSave {
    private fun fmtStamp(sec: Double, sep: String): String {
        val total = if (sec < 0) 0.0 else sec
        val h = (total / 3600).toInt()
        val m = ((total / 60).toInt()) % 60
        val s = total.toInt() % 60
        val ms = ((total - total.toInt()) * 1000).toInt()
        return "%02d:%02d:%02d%s%03d".format(h, m, s, sep, ms)
    }

    private fun toSrt(cues: List<AsrCue>): String = cues.mapIndexed { i, c ->
        val dur = if (c.duration > 0) c.duration else 4.0
        "${i + 1}\n${fmtStamp(c.start, ",")} --> ${fmtStamp(c.start + dur, ",")}\n${c.text}\n"
    }.joinToString("\n")

    private fun toVtt(cues: List<AsrCue>): String =
        "WEBVTT\n\n" + cues.map { c ->
            val dur = if (c.duration > 0) c.duration else 4.0
            "${fmtStamp(c.start, ".")} --> ${fmtStamp(c.start + dur, ".")}\n${c.text}\n"
        }.joinToString("\n")

    /** 重算 SRT/VTT 双文件。 */
    fun saveBlock(itemId: String, blockKey: String, cues: List<AsrCue>) {
        val stem = SubtitleStore.blockFileStem(blockKey)
        val d = SubtitleStore.dir()
        File(d, "$itemId.$stem.srt").writeText(toSrt(cues))
        File(d, "$itemId.$stem.vtt").writeText(toVtt(cues))
    }
}
