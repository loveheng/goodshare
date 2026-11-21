package com.zzh.goodshare.core.ai

/** Sherpa-ONNX 离线 ASR 三档模型目录（2026-09-28 用户拍板：三档全接、按需下载；
 *  lib/ai/asr_model.dart 逐字移植）。模型源用 hf-mirror 镜像（直连 huggingface.co 超时）；
 *  体积取 int8 量化文件。 */
data class AsrModelFile(val remote: String, val size: Long)

data class AsrModel(
    /** 持久化标识（设置/缓存目录用）。 */
    val id: String,
    /** 展示名。 */
    val name: String,
    /** 档位描述（设置页 subtitle）。 */
    val desc: String,
    /** hf-mirror 仓库路径（{base}/resolve/main/{file}）。 */
    val repo: String,
    /** 必需文件：本地文件名 → 远端相对路径（大小用于下载前提示）。 */
    val files: Map<String, AsrModelFile>,
    /** 模型族：paraformer / sensevoice / whisper（决定 recognizer 构造）。 */
    val modelType: String?,
) {
    val totalBytes: Long get() = files.values.fold(0L) { s, f -> s + f.size }

    fun urlFor(file: String): String = "$ASR_MODEL_BASE/$repo/resolve/main/${files[file]!!.remote}"
}

/** hf-mirror 基础地址（换自有 CDN 时只改这里；路径为 {base}/{owner}/{repo}/resolve/main/{file}）。 */
const val ASR_MODEL_BASE = "https://hf-mirror.com"

/** 三档目录。体积为 int8 实测值（2026-09-28 hf-mirror API 核实，Dart 侧原值照录）。 */
val ASR_MODELS = listOf(
    AsrModel(
        id = "paraformer-zh",
        name = "基础 · 中文",
        desc = "Paraformer-zh（2023-03-28），中文识别快而省（约 213MB）",
        repo = "csukuangfj/sherpa-onnx-paraformer-zh-2023-03-28",
        modelType = "paraformer",
        files = mapOf(
            "model.int8.onnx" to AsrModelFile("model.int8.onnx", 223385835),
            "tokens.txt" to AsrModelFile("tokens.txt", 75756),
        ),
    ),
    AsrModel(
        id = "sensevoice",
        name = "全能 · 多语种",
        desc = "SenseVoice small，中/英/日/韩/粤 + 情感事件（约 228MB）",
        repo = "csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17",
        modelType = "sensevoice",
        files = mapOf(
            "model.int8.onnx" to AsrModelFile("model.int8.onnx", 239233841),
            "tokens.txt" to AsrModelFile("tokens.txt", 315894),
        ),
    ),
    AsrModel(
        id = "whisper-small",
        name = "全球 · Whisper",
        desc = "Whisper small，多语种通用（约 360MB）",
        repo = "csukuangfj/sherpa-onnx-whisper-small",
        modelType = "whisper",
        files = mapOf(
            "small-encoder.int8.onnx" to AsrModelFile("small-encoder.int8.onnx", 112442483),
            "small-decoder.int8.onnx" to AsrModelFile("small-decoder.int8.onnx", 262226114),
            "small-tokens.txt" to AsrModelFile("small-tokens.txt", 816730),
        ),
    ),
)

fun asrModelById(id: String?): AsrModel? {
    if (id == null) return null
    return ASR_MODELS.firstOrNull { m -> m.id == id }
}
