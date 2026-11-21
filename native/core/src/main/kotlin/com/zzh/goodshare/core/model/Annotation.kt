package com.zzh.goodshare.core.model

import java.security.SecureRandom

/** 归一化坐标点（相对原图宽高 [0,1]；lib/models/annotation.dart 逐字移植）。
 *  与屏幕/显示尺寸解耦——原图替换或换分辨率屏标记恒定对齐。 */
data class NormPoint(val x: Double, val y: Double) {
    fun toJson(): Map<String, Any?> = linkedMapOf("x" to x, "y" to y)

    companion object {
        /** Dart _toDouble：非 num 一律 0（不含 null 兜底分叉）。 */
        fun fromJson(j: Map<String, Any?>): NormPoint {
            fun toDouble(v: Any?): Double = (v as? Number)?.toDouble() ?: 0.0
            return NormPoint(toDouble(j["x"]), toDouble(j["y"]))
        }
    }
}

/** 标注类型（image-markup.md）。常量名刻意小写=JSON 契约字段直用 .name（免一层映射，
 *  Dart 枚举名即 wire 值 'rect'/'arrow'/'free'/'text'/'number'）。 */
enum class AnnotationType {
    rect, arrow, free, text, number;

    companion object {
        /** fromName（AnnotationTypeX.fromName 逐字）：'stroke'=笔迹留位与 'free' 同一几何模型，
         *  读侧两名字归一、写侧维持 'free' 旧口径；未知值回落 rect。 */
        fun fromName(s: String?): AnnotationType = when (s) {
            "rect" -> rect
            "arrow" -> arrow
            "stroke", "free" -> free
            "text" -> text
            "number" -> number
            else -> rect
        }
    }
}

/** 单条标注。坐标全部归一化。展示级隐私遮挡（filled）非数据级销毁——被遮像素仍在原图。 */
class Annotation(
    id: String? = null,
    val type: AnnotationType,
    val points: List<NormPoint>,
    val color: String = "#FF3B30",
    val strokeW: Double = 0.004,
    val text: String? = null,
    val fontSize: Double = 0.03,
    val filled: Boolean = false,
    z: Int? = null,
    createdAt: Long? = null,
) {
    val id: String = id ?: newId()
    val z: Int = z ?: 0
    val createdAt: Long = createdAt ?: System.currentTimeMillis()

    /** toJson：条件键逐字（text 非空才落键；filled 仅 true 落键）。 */
    fun toJson(): Map<String, Any?> {
        val m = linkedMapOf<String, Any?>()
        m["id"] = id
        m["type"] = type.name
        m["points"] = points.map { it.toJson() }
        m["color"] = color
        m["strokeW"] = strokeW
        if (text != null) m["text"] = text
        m["fontSize"] = fontSize
        if (filled) m["filled"] = true
        m["z"] = z
        m["createdAt"] = createdAt
        return m
    }

    fun copyWith(
        type: AnnotationType? = null,
        points: List<NormPoint>? = null,
        color: String? = null,
        strokeW: Double? = null,
        text: String? = null,
        fontSize: Double? = null,
        filled: Boolean? = null,
        z: Int? = null,
    ) = Annotation(
        id = id,
        type = type ?: this.type,
        points = points ?: this.points,
        color = color ?: this.color,
        strokeW = strokeW ?: this.strokeW,
        text = text ?: this.text,
        fontSize = fontSize ?: this.fontSize,
        filled = filled ?: this.filled,
        z = z ?: this.z,
        createdAt = createdAt,
    )

    companion object {
        private val rnd = SecureRandom()

        private fun newId(): String {
            val b = ByteArray(16)
            rnd.nextBytes(b)
            b[6] = ((b[6].toInt() and 0x0f) or 0x40).toByte()
            b[8] = ((b[8].toInt() and 0x3f) or 0x80).toByte()
            val h = b.joinToString("") { "%02x".format(it) }
            return "${h.substring(0, 8)}-${h.substring(8, 12)}-${h.substring(12, 16)}-" +
                "${h.substring(16, 20)}-${h.substring(20)}"
        }

        /** Dart _toDouble：num→double，否则 null。 */
        private fun toDouble(v: Any?): Double? = (v as? Number)?.toDouble()

        fun fromJson(j: Map<String, Any?>): Annotation = Annotation(
            id = j["id"] as? String,
            type = AnnotationType.fromName(j["type"] as? String),
            points = ((j["points"] as? List<*>) ?: emptyList<Any>()).mapNotNull { e ->
                if (e is Map<*, *>)
                    NormPoint.fromJson(e.entries.associate { it.key.toString() to it.value })
                else null
            },
            color = j["color"] as? String ?: "#FF3B30",
            strokeW = toDouble(j["strokeW"]) ?: 0.004,
            text = j["text"] as? String,
            fontSize = toDouble(j["fontSize"]) ?: 0.03,
            filled = j["filled"] == true,
            z = (j["z"] as? Number)?.toInt() ?: 0,
            createdAt = (j["createdAt"] as? Number)?.toLong() ?: 0L,
        )
    }
}
