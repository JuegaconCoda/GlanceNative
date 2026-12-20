// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.advanced

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.os.Looper
import com.glancenative.content.*
import com.glancenative.context.*

/** One instance per authorized session. No persistence, original Bundle IPC, cache or background polling. */
internal class AdvancedExtractor(context: Context) : AutoCloseable {
    private val context = java.lang.ref.WeakReference(context.applicationContext)
    private val breakers = mutableMapOf<String, ViewCircuit>()
    @Volatile private var client: PublicViewClient? = null
    @Volatile private var closed = false
    @Suppress("DEPRECATION")
    fun prepare(source: String, policy: AppContentPolicy, notification: Notification, importance: () -> Int?): ContentInput {
        check(Looper.myLooper() != Looper.getMainLooper())
        val input = AndroidContentInput(notification, importance)
        if (closed || !policy.advanced || policy.level != ContentLevel.ALL_STANDARD_CONTENT || android.os.Build.VERSION.SDK_INT < 30) return input
        val standard = NotificationContentExtractor().extract(source, policy.level, input)
        val candidates = mutableListOf<PublicText>()
        try {
            // Compare at most 32 current public messages. Keep only the newest text.
            // Sender/attachment metadata may be transiently decoded. No historic messages or URI opening.
            val messages = notification.extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            if (messages != null && messages.size in 1..32) {
                val recent = Notification.MessagingStyle.Message.getMessagesFromBundleArray(messages)
                    .asReversed().maxByOrNull { it.timestamp }
                recent?.text?.let { candidates.add(PublicText(TextOrigin.MESSAGING_LATEST, TextRole.MESSAGE, it.take(256).toString())) }
                (notification.extras.get(Notification.EXTRA_CONVERSATION_TITLE) as? CharSequence)?.let {
                    candidates.add(PublicText(TextOrigin.CONVERSATION_TITLE, TextRole.TITLE, it.take(256).toString()))
                }
            }
        } catch (_: RuntimeException) { /* Standard fallback remains available. */ }
        var status = "STANDARD_SUFFICIENT"
        var metrics = AdvancedText()
        val circuit = breakers.getOrPut(source) { ViewCircuit() }
        val hasBody = TextConsolidation.hasBody(standard)
        val hasMessage = candidates.any { it.role == TextRole.MESSAGE && it.text.isNotBlank() }
        val inspectRoute = hasBody && !hasMessage && ContextFilter.NAVIGATION in policy.contextFilters &&
            (notification.contentView != null || notification.bigContentView != null) &&
            ContextSample.from(standard, false, AndroidContextSignals.read(notification), false, policy.contextFilters)?.let {
                val finding = ContextRules.classify(it.input)
                finding.reason != ContextReason.CONFLICT && finding.state != ContextState.ARRIVED &&
                    finding.category in setOf(ContextCategory.GENERIC, ContextCategory.NAVIGATION) &&
                    finding.fields[ContextField.MANEUVER]?.value in setOf(null, "walk")
            } == true
        if (!hasMessage && (!hasBody || inspectRoute)) {
            if (!circuit.available()) status = "CIRCUIT_OPEN"
            else if (!closed) {
                val payload = Bundle().apply {
                    putString("source", source)
                    putBoolean("decorated", try { notification.extras.get(Notification.EXTRA_TEMPLATE) == Notification.DecoratedCustomViewStyle::class.java.name } catch (_: RuntimeException) { false })
                    putParcelable("compact", notification.contentView); putParcelable("expanded", notification.bigContentView)
                }
                val probe = PublicViewClient(context.get() ?: return input); client = probe
                if (closed) probe.cancel()
                val result = probe.run(payload); client = null
                metrics = result
                status = result.status; candidates.addAll(result.texts)
                circuit.result(result.status in setOf("COMPLETE", "NO_TEXT"))
            }
        }
        val additional = metrics.copy(texts = TextConsolidation.consolidate(standard, candidates), status = status)
        return object : ContentInput by input { override fun advanced() = additional }
    }
    override fun close() { closed = true; client?.cancel(); client = null }
}
