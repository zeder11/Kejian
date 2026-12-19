package com.zeder11.kejian.sit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

private val nameKeys = listOf("kcmc", "课程名称")
private val timeKeys = listOf("kssj", "考试时间")
private val examKeys = listOf("ksmc", "ksfs", "ksxzmc", "ks_id", "ksid", "ksbm_id", "kch", "kch_id",
    "jxb_id", "cdmc", "zwh", "考试名称", "考试地点", "座位号")
private val separateTimeKeys = listOf("ksrq", "kskssj", "ksjssj", "考试日期", "开始时间", "结束时间")
private val spaces = Regex("""[\s\u00a0\u200b\u3000\ufeff]""")
private val placeholder = Regex("""(?:[-—_*＊·.]+|null|(?:&nbsp;)+)""", RegexOption.IGNORE_CASE)
private val dateText = Regex("""\d{4}[-年/.]\d{1,2}""")
private val clockText = Regex("""\d{1,2}[:：]\d{2}""")
// Match the whole notice. An unknown string, malformed date or partial range still needs review.
private val withheld = Regex(
    """(?:(?:本场|该场|本次|该)?考试(?:时间|安排|信息|查询)?|时间|考场|查询)?[：:]?""" +
        """(?:尚未|还未|还没|暂未|未|暂无|暂不|暂时未|暂时不|不|待)""" +
        """(?:定|确定|安排|公布|发布|开放|开启|公示|出|录入|通知|显示|可查|到(?:达)?(?:查询|开放|公布|开放查询)时间)""" +
        """(?:考试时间|考试安排|查询|开放|公布|发布|查询时间|开放时间|公布时间|开放查询时间|时间)?""" +
        """(?:[，,。]?(?:请稍后查询|请耐心等待|请等待通知|请等待|请关注通知))?"""
)
private val otherPending = setOf("暂无", "另行通知", "待通知", "时间另行通知", "考试时间另行通知",
    "待教务通知", "无", "未开放查询权限", "未放开不可查", "暂不可查询", "暂无法查询", "未到查询开放时间",
    "暂未确定考试时间", "未排考", "暂未排考", "暂未安排考试", "请等待通知", "见后续通知")

private fun JsonElement?.hasContent() = when (this) {
    null, JsonNull -> false
    is JsonPrimitive -> content.isNotBlank()
    else -> true
}

private fun JsonObject.field(keys: List<String>): JsonElement? {
    val values = keys.mapNotNull { get(it) }
    return values.firstOrNull { it.hasContent() } ?: values.firstOrNull()
}

/** Opt-in, per response. Never interpolate the values into diagnostics, exceptions or data-class dumps. */
class LocalExamTimes internal constructor() {
    private val samples = linkedSetOf<String>()
    internal val hasSamples get() = samples.isNotEmpty()
    internal fun forDisplay(): List<String> = samples.toList()
    override fun toString() = "[本机考试时间已隐藏]"

    internal fun capture(row: JsonObject) {
        if (samples.size >= 5) return
        val field = row.field(timeKeys) as? JsonPrimitive ?: return
        if (!field.isString) return
        val text = field.content.trim()
        if (text.isEmpty() || text.length > 256 || unsafe.containsMatchIn(text)) return
        samples.add(text)
    }

    private companion object {
        // Reject payloads, links, account-like text and control characters instead of rendering them.
        val unsafe = Regex(
            """https?[:/]|://|www\.|@|[<>{}\p{Cc}\p{Cf}]|\d{9,}|[a-z0-9_-]{24,}|学号|姓名|密码|口令|令牌|账号|身份证|token|cookie|ticket|password|authorization""",
            RegexOption.IGNORE_CASE
        )
    }
}

private fun JsonElement?.fieldType(time: Boolean = false): String = when (this) {
    null -> "缺失"
    JsonNull -> "空值"
    is JsonObject -> "对象"
    is JsonArray -> "数组"
    is JsonPrimitive -> when {
        !isString -> if (booleanOrNull != null) "布尔" else "数字"
        content.isBlank() -> "空文本"
        time && dateText.containsMatchIn(content) -> "日期类文本"
        time && clockText.containsMatchIn(content) -> "时刻类文本"
        else -> "文本"
    }
}

internal fun JsonObject.hasPendingExamTime(): Boolean {
    val time = field(timeKeys)
    if (time != null && time !is JsonNull && (time !is JsonPrimitive || !time.isString)) return false
    val text = (time as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        .replace(spaces, "").trim('(', ')', '（', '）', '【', '】', '!', '！', '。')
    if (text in otherPending || withheld.matches(text)) return true
    if (text.isNotEmpty() && !placeholder.matches(text)) return false
    // Empty combined time plus an unfamiliar separate date/time must not hide a real exam.
    if (field(separateTimeKeys).hasContent()) return false
    return time != null || examKeys.any { key ->
        val v = get(key)
        v is JsonPrimitive && v !is JsonNull && v.content.isNotBlank()
    }
}

/** Per-response counts only. Neither arbitrary key names nor values enter the report. */
internal class ExamRowDiagnostics {
    private val counts = linkedMapOf<String, Int>()

    fun add(item: JsonElement, pending: Boolean = false) {
        val reason = if (pending) "待公布" else "未识别"
        val fields = if (item is JsonObject) {
            "课程名（" + item.field(nameKeys).fieldType() + "） 时间（" + item.field(timeKeys).fieldType(time = true) + "）" +
                if (item.field(separateTimeKeys) != null) " 分列时间（" + item.field(separateTimeKeys).fieldType(time = true) + "）" else ""
        } else "记录为" + item.fieldType()
        val label = reason + " · " + fields
        counts[label] = (counts[label] ?: 0) + 1
    }

    fun summary(): String = counts.entries.sortedByDescending { it.value }.joinToString(
        separator = "\n", limit = 5, truncated = "其余类型已折叠"
    ) { (label, count) -> label + " × " + count }
}
