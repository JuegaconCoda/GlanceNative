// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.advanced

import com.glancenative.content.*
import java.util.Locale

/** Separate from standard fields: a visual line is never relabelled EXTRA_TEXT. */
internal enum class TextOrigin { MESSAGING_LATEST, CONVERSATION_TITLE, RV_COMPACT, RV_EXPANDED, BUILDER_COMPACT, BUILDER_EXPANDED }
internal enum class TextRole { TITLE, MESSAGE, VISUAL }
internal data class PublicText(val origin: TextOrigin, val role: TextRole, val text: String) {
    override fun toString() = "PublicText($origin, $role, withheld)"
}
internal data class AdvancedText(val texts: List<PublicText> = emptyList(), val status: String = "NOT_REQUESTED",
    val wallMs: Long = 0, val cpuMs: Long = 0, val nodes: Int = 0, val separateProcess: Boolean = false) {
    override fun toString() = "AdvancedText($status, ${texts.size}, withheld)"
}
internal object TextConsolidation {
    const val MAX_TEXTS = 6
    const val MAX_TEXT = 256
    const val MAX_TOTAL = 1024
    fun clean(value: String) = value.take(4096).replace(Regex("[\\p{Cc}\\p{Cf}\\s]+"), " ").trim().let {
        val n = minOf(it.length, MAX_TEXT)
        it.take(if (n > 0 && Character.isHighSurrogate(it[n - 1])) n - 1 else n)
    }
    private fun key(value: String) = clean(value).lowercase(Locale.ROOT)
    fun consolidate(standard: ExtractedContent, candidates: List<PublicText>): List<PublicText> {
        val seen = standard.fields.values.flatMap { it.values }.map(::key).filter(String::isNotBlank).toMutableSet()
        val out = mutableListOf<PublicText>(); var size = 0
        for (candidate in candidates.take(32)) {
            val text = clean(candidate.text)
            if (text.isBlank() || (!seen.add(key(text)) && candidate.origin != TextOrigin.MESSAGING_LATEST)) continue
            if (out.size >= MAX_TEXTS || size + text.length > MAX_TOTAL) break
            out.add(candidate.copy(text = text)); size += text.length
        }
        return out
    }
    fun hasBody(content: ExtractedContent) = listOf(ContentField.TEXT, ContentField.BIG_TEXT, ContentField.TEXT_LINES)
        .any { content.fields[it]?.let { f -> f.access == FieldAccess.ACCESSIBLE && f.values.any(String::isNotBlank) } == true }
}

/** Session-scoped breaker. No automatic unbounded retries after repeated incompatible payloads. */
internal class ViewCircuit {
    private var failures = 0
    fun available() = failures < 3
    fun result(ok: Boolean) { failures = if (ok) 0 else (failures + 1).coerceAtMost(3) }
}
