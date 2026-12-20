// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.content

/** Small wire allowlist; no reflection, object serialization or arbitrary Android data. */
internal object ContentProjection {
    fun quote(value: String): String = buildString {
        append('"')
        for (c in value) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\")
            '\n' -> append("\\n"); '\r' -> append("\\r"); '\t' -> append("\\t")
            else -> if (c.code < 32 || Character.isSurrogate(c)) append("\\u%04x".format(c.code)) else append(c)
        }
        append('"')
    }
    private fun clipped(value: String, limit: Int): String {
        var end = minOf(value.length, limit)
        if (end > 0 && end < value.length && Character.isHighSurrogate(value[end - 1])) end--
        return value.take(end)
    }
    fun frame(f: ContentFrame, habitual: Boolean = false): String {
        val level = f.content.level
        require(level != ContentLevel.DISABLED && f.wireVersion in 1..if (habitual) 2_000_000_000L else 100L)
        val fields = f.content.fields.filterKeys(level::permits).entries.joinToString(",") { (field, v) ->
            val limit = if (field in setOf(ContentField.TEXT, ContentField.BIG_TEXT)) 256 else 128
            val values = if (v.access in setOf(FieldAccess.ACCESSIBLE, FieldAccess.EMPTY)) v.values.take(if (field.array) 4 else 1) else emptyList()
            val truncated = v.truncated || values.size < v.values.size || values.any { it.length > limit }
            quote(field.name) + """:{"access":""" + quote(v.access.name) + ""","values":[""" +
                values.joinToString(",") { quote(clipped(it, limit)) } + """],"truncated":$truncated}"""
        }
        val base = """"app":${quote(f.appAlias)},"source":${quote(f.content.source)},"id":${quote(f.alias)},"version":${f.wireVersion},"kind":${quote(f.kind)},"receivedMs":${f.receivedMs},"level":${level.ordinal},"fields":{$fields}"""
        if (level == ContentLevel.NOTICE_ONLY) return "{$base}"
        val r = f.interpretation
        val data = r.data
        // Derived output can only originate from fields already admitted by the extractor.
        val structured = linkedMapOf<String, Sourced<*>?>(
            "exercise" to data.exercise, "nextExercise" to data.nextExercise, "set" to data.setIndex,
            "sets" to data.setTotal, "reps" to data.repetitions, "weight" to data.weight, "unit" to data.weightUnit,
            "reportedSeconds" to data.reportedSeconds).filterValues { v -> v != null && v.fields.all(level::permits) }
        val structuredJson = structured.entries.joinToString(",") { (key, value) ->
            value!!
            quote(key) + """:{"value":${quote(clipped(value.value.toString(), 160))},"fields":[""" +
                value.fields.joinToString(",") { quote(it.name) } + """],"evidence":${quote(value.evidence)}}"""
        }
        val interpretation = ""","context":${quote(r.context.name)},"state":${quote(r.state.name)},"confidence":${quote(r.confidence)},"reason":${quote(r.reason)},"structured":{$structuredJson}"""
        if (level != ContentLevel.ALL_STANDARD_CONTENT) return "{$base$interpretation}"
        val m = f.content.metadata; val t = f.content.times
        val actions = m.actions.joinToString(",") { """{"index":${it.index},"semantic":${it.semantic}}""" }
        val technical = ""","technical":{"category":${f.content.category?.let(::quote) ?: "null"},"channel":${f.channelAlias?.let(::quote) ?: "null"},"importance":${m.importance},"ongoing":${m.ongoing},"chronometer":${t.chronometer},"countdown":${t.countdown},"referenceOffsetMs":${f.timer.referenceOffsetMs},"remainingAtReceiptMs":${f.timer.remainingMs},"timeoutMs":${f.timer.timeoutAfterMs},"flags":${f.timer.flags},"postedAgeMs":${f.postedAgeMs},"actions":[$actions],"actionsTruncated":${m.actionsTruncated}}"""
        val extra = if (f.kind != "removed" && f.content.advanced.texts.isNotEmpty()) {
            val texts = f.content.advanced.texts.take(4).joinToString(",") {
                """{"origin":${quote(it.origin.name)},"role":${quote(it.role.name)},"text":${quote(clipped(it.text, 192))}}"""
            }
            ""","advanced":{"version":1,"texts":[$texts]}"""
        } else ""
        return "{$base$interpretation$technical$extra}"
    }
}
