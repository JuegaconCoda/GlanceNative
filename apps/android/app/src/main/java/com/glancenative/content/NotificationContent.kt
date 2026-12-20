// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.content

/** Local-only types: deliberately not Serializable, Parcelable or part of SyncFeed. */
internal enum class ContentField(val origin: String, val array: Boolean = false) {
    TITLE("Notification.EXTRA_TITLE"), TEXT("Notification.EXTRA_TEXT"),
    BIG_TEXT("Notification.EXTRA_BIG_TEXT"), TEXT_LINES("Notification.EXTRA_TEXT_LINES", true),
    SUB_TEXT("Notification.EXTRA_SUB_TEXT"), SUMMARY("Notification.EXTRA_SUMMARY_TEXT"),
    BIG_TITLE("Notification.EXTRA_TITLE_BIG"), INFO("Notification.EXTRA_INFO_TEXT"),
}
internal enum class ContentLevel {
    DISABLED, NOTICE_ONLY, TITLE_ONLY, TITLE_AND_TEXT, ALL_STANDARD_CONTENT;
    fun permits(field: ContentField) = when (this) {
        DISABLED, NOTICE_ONLY -> false
        TITLE_ONLY -> field in setOf(ContentField.TITLE, ContentField.BIG_TITLE)
        TITLE_AND_TEXT -> field in setOf(ContentField.TITLE, ContentField.BIG_TITLE, ContentField.TEXT)
        ALL_STANDARD_CONTENT -> true
    }
}
internal enum class FieldAccess { NOT_AUTHORIZED, NOT_READ_REMOVAL, ABSENT, NULL_VALUE, EMPTY, ACCESSIBLE, INVALID_TYPE, UNREADABLE, REDACTED_BY_USER }
internal data class ContentValue(val access: FieldAccess, val values: List<String> = emptyList(), val truncated: Boolean = false) {
    override fun toString() = "ContentValue($access, values withheld, truncated=$truncated)"
}
internal data class ContentTimes(
    val chronometer: Boolean? = null, val countdown: Boolean? = null,
    val referenceWallMs: Long? = null, val timeoutMs: Long? = null, val flags: Int? = null,
)
internal data class ActionMetadata(val index: Int, val semantic: Int?)
internal data class ContentMetadata(
    val importance: Int? = null, val ongoing: Boolean? = null,
    val actions: List<ActionMetadata> = emptyList(), val actionsTruncated: Boolean = false,
)
internal interface ContentInput {
    fun contains(field: ContentField): Boolean
    fun read(field: ContentField): Any?
    fun times(): ContentTimes
    fun category(): String?
    fun channel(): String? = null
    fun metadata(): ContentMetadata = ContentMetadata()
    fun advanced(): com.glancenative.advanced.AdvancedText = com.glancenative.advanced.AdvancedText()
}
internal data class ExtractedContent(
    val source: String, val level: ContentLevel, val fields: Map<ContentField, ContentValue>,
    val times: ContentTimes, val category: String?, val metadata: ContentMetadata = ContentMetadata(),
    val advanced: com.glancenative.advanced.AdvancedText = com.glancenative.advanced.AdvancedText(),
) {
    override fun toString() = "ExtractedContent(content withheld)"
}
internal class NotificationContentExtractor {
    companion object { const val MAX_CHARS = 4096; const val MAX_LINES = 8; const val MAX_LINE_CHARS = 512 }
    private fun clipped(value: CharSequence, limit: Int): String {
        var end = minOf(value.length, limit)
        if (end > 0 && end < value.length && Character.isHighSurrogate(value[end - 1])) end--
        return value.subSequence(0, end).toString()
    }
    fun extract(source: String, level: ContentLevel, input: ContentInput, redacted: Set<ContentField> = emptySet(), advancedAllowed: Boolean = false): ExtractedContent {
        val fields = ContentField.entries.associateWith { field ->
            when {
                !level.permits(field) -> ContentValue(FieldAccess.NOT_AUTHORIZED)
                field in redacted -> ContentValue(FieldAccess.REDACTED_BY_USER)
                else -> try {
                    if (!input.contains(field)) ContentValue(FieldAccess.ABSENT)
                    else {
                        val raw = input.read(field)
                        when {
                            raw == null -> ContentValue(FieldAccess.NULL_VALUE)
                            field.array && raw is Array<*> -> {
                                // Never stringify an unknown object or inspect unbounded arrays.
                                val selected = raw.take(MAX_LINES)
                                if (selected.any { it !is CharSequence }) ContentValue(FieldAccess.INVALID_TYPE)
                                else {
                                    val texts = selected.map { clipped(it as CharSequence, MAX_LINE_CHARS) }
                                    ContentValue(if (texts.all(String::isBlank)) FieldAccess.EMPTY else FieldAccess.ACCESSIBLE,
                                        texts, raw.size > MAX_LINES || selected.any { (it as CharSequence).length > MAX_LINE_CHARS })
                                }
                            }
                            !field.array && raw is CharSequence -> {
                                val text = clipped(raw, MAX_CHARS)
                                ContentValue(if (text.isBlank()) FieldAccess.EMPTY else FieldAccess.ACCESSIBLE, listOf(text), raw.length > MAX_CHARS)
                            }
                            else -> ContentValue(FieldAccess.INVALID_TYPE)
                        }
                    }
                } catch (_: RuntimeException) { ContentValue(FieldAccess.UNREADABLE) }
            }
        }
        return ExtractedContent(source, level, fields,
            if (level == ContentLevel.ALL_STANDARD_CONTENT) try { input.times() } catch (_: RuntimeException) { ContentTimes() } else ContentTimes(),
            if (level == ContentLevel.ALL_STANDARD_CONTENT) try { input.category() } catch (_: RuntimeException) { null } else null,
            if (level == ContentLevel.ALL_STANDARD_CONTENT) try { input.metadata() } catch (_: RuntimeException) { ContentMetadata() } else ContentMetadata(),
            if (advancedAllowed && level == ContentLevel.ALL_STANDARD_CONTENT && redacted.isEmpty()) try { input.advanced() } catch (_: RuntimeException) { com.glancenative.advanced.AdvancedText(status = "READ_FAILED") }
            else com.glancenative.advanced.AdvancedText())
    }
}
