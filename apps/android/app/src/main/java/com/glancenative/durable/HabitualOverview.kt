// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import androidx.compose.ui.res.stringResource
import com.glancenative.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.glancenative.*
import com.glancenative.advanced.TextRole
import com.glancenative.content.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.pluralStringResource

internal data class LiveNotice(val source: String, val title: String, val body: String?, val expandedBody: String? = body) {
    override fun toString() = "LiveNotice(content withheld)"
}

internal data class LiveOverview(
    val pages: Int = 0, val seconds: Int = PinnedPresentation.DEFAULT_SECONDS,
    val preview: LiveNotice? = null,
)

/** [noticeOnly] and [noText] are the app's texts for a notice without readable title (19E.2: chosen by the caller's language). */
internal fun ExtractedContent.toLiveNotice(noticeOnly: String, noText: String): LiveNotice {
    if (level == ContentLevel.NOTICE_ONLY) return LiveNotice(source, noticeOnly, null)
    fun read(field: ContentField) = fields[field]?.takeIf { level.permits(field) && it.access == FieldAccess.ACCESSIBLE }
        ?.values?.joinToString(" ")?.takeIf(String::isNotBlank)
    val extended = advanced.texts.take(4).takeIf { level == ContentLevel.ALL_STANDARD_CONTENT }.orEmpty()
    val title = read(ContentField.TITLE) ?: read(ContentField.BIG_TITLE)
        ?: extended.firstOrNull { it.role == TextRole.TITLE }?.text
    val standard = read(ContentField.TEXT)
    val long = read(ContentField.BIG_TEXT) ?: read(ContentField.TEXT_LINES)
    val fallback = extended.filter { it.role != TextRole.TITLE }.joinToString(" ") { it.text }.takeIf(String::isNotBlank)
    val body = standard ?: long ?: fallback
    return LiveNotice(source, title?.take(128) ?: if (body == null) noText else "",
        body?.take(768), (long ?: standard ?: fallback)?.take(768))
}

@Composable
internal fun HabitualOverview(home: Boolean, livePreview: Boolean, onPreview: (Boolean) -> Unit,
    onApplications: () -> Unit, onSession: () -> Unit, accessGranted: Boolean = true,
    notificationSettings: Boolean = false, onSettings: () -> Unit = {}) {
    val channel by DurableRuntime.state.collectAsStateWithLifecycle()
    val policies by AppPolicies.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    var picture by remember { mutableStateOf(ConnectionPicture.CLOSED) }
    var overview by remember(channel.transmitting, livePreview, policies) { mutableStateOf(LiveOverview()) }
    val noticeOnly = stringResource(R.string.live_notice_only)
    val noText = stringResource(R.string.live_no_text)
    LaunchedEffect(owner, home, channel.transmitting, channel.manualActivation, livePreview, policies) {
        if (!channel.transmitting) {
            picture = ConnectionPicture.CLOSED
            return@LaunchedEffect
        }
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val transition = ConnectionPictureTransition()
            try {
                while (true) {
                    if (home) picture = transition.observe(
                        withContext(Dispatchers.IO) { DurableRuntime.receivingRecently() }, channel.manualActivation)
                    else overview = withContext(Dispatchers.IO) { DurableRuntime.visualOverview(livePreview, noticeOnly, noText) }
                    delay(if (home) 1_000 else 700)
                }
            } finally {
                if (picture == ConnectionPicture.OPENING) picture = ConnectionPicture.OPEN
            }
        }
    }
    if (home) {
        val receiving = channel.transmitting && picture != ConnectionPicture.CLOSED
        val configured = policies.size
        val pinned = policies.values.count { it.pinned }
        Panel {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SectionTitle("Even G2", Modifier.weight(1f))
                StatusChip(if (channel.paired) stringResource(R.string.pairing_saved_short) else stringResource(R.string.pairing_unpaired), if (channel.paired) Tone.Ok else Tone.Neutral)
            }
            GlassesPicture(if (receiving) picture else ConnectionPicture.CLOSED, Modifier.fillMaxWidth().height(120.dp))
            Text(when {
                receiving -> stringResource(R.string.home_receiving)
                channel.transmitWanted -> stringResource(R.string.daily_waiting_even)
                else -> stringResource(R.string.daily_off)
            }, style = MaterialTheme.typography.bodyLarge, color = if (receiving) Visual.light else Visual.muted)
            Button(onClick = onSession, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.home_manage_connection)) }
        }
        Spacer(Modifier.height(Visual.gap))
        Panel {
            SectionTitle(stringResource(R.string.home_status_title))
            // When access is missing the banner above already carries the warning and the action.
            if (accessGranted) {
                StatusRow(stringResource(R.string.home_access), stringResource(R.string.home_access_granted), Tone.Ok)
                HorizontalDivider(color = Visual.line)
            }
            StatusRow(stringResource(R.string.home_pairing), if (channel.paired) stringResource(R.string.home_pairing_saved) else stringResource(R.string.home_pairing_none), if (channel.paired) Tone.Ok else Tone.Neutral,
                onSession)
            HorizontalDivider(color = Visual.line)
            StatusRow(stringResource(R.string.home_apps), if (configured == 0) stringResource(R.string.home_apps_none) else pluralStringResource(R.plurals.home_apps_configured, configured, configured) + " · " + pluralStringResource(R.plurals.home_apps_pinned, pinned, pinned),
                if (configured == 0) Tone.Neutral else Tone.Ok, onApplications)
        }
    } else if (notificationSettings) {
        // Ajustes → Notificaciones (19A.1): the same runtime settings that used to sit in Sesión.
        Panel {
            SectionTitle(stringResource(R.string.notif_main_title))
            val modes = MainDisplayMode.entries
            Segmented(modes.map { if (it == MainDisplayMode.PINNED_ONLY) stringResource(R.string.notif_pinned_only) else stringResource(R.string.notif_main_auto) },
                modes.indexOf(channel.mainMode), enabled = !channel.storageError) { index ->
                scope.launch(Dispatchers.IO) { DurableRuntime.setMainMode(modes[index]) }
            }
            Text(stringResource(R.string.notif_unpinned_expire), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(color = Visual.line)
            Text(stringResource(R.string.notif_duration_title), style = MaterialTheme.typography.titleSmall)
            if (channel.transmitting) {
                val durations = PinnedPresentation.durations
                Segmented(durations.map { "$it s" }, durations.indexOf(overview.seconds)) { index ->
                    scope.launch { withContext(Dispatchers.IO) { DurableRuntime.setBubbleDuration(durations[index]) } }
                }
            } else Text(stringResource(R.string.notif_duration_when), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(color = Visual.line)
            Text(stringResource(R.string.notif_choose_in_apps), color = Visual.muted,
                style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onApplications, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.notif_open_apps)) }
        }
    } else {
        // Sesión (19A.1): only what the session shows now; the settings live in Ajustes.
        Panel {
            SectionTitle(stringResource(R.string.session_presentation_title))
            Text(if (channel.mainMode == MainDisplayMode.PINNED_ONLY) stringResource(R.string.session_main_pinned) else stringResource(R.string.session_main_auto),
                style = MaterialTheme.typography.bodyMedium)
            Text(if (overview.pages == 0) stringResource(R.string.session_no_pages)
                else pluralStringResource(R.plurals.session_pages, overview.pages, overview.pages), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            if (channel.transmitting) Text(stringResource(R.string.session_duration, overview.seconds), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            Text(if (channel.showPhoneBattery) stringResource(R.string.session_battery_shown) else stringResource(R.string.session_battery_hidden),
                color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (channel.transmitting) TextButton(onClick = { onPreview(true) }) { Text(stringResource(R.string.session_view_current)) }
                TextButton(onClick = onSettings) { Text(stringResource(R.string.session_change_in_settings)) }
            }
        }
        if (livePreview && channel.transmitting) {
            Dialog(onDismissRequest = { onPreview(false) }) {
                val preview = overview.preview
                Panel(Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(stringResource(R.string.session_preview_title), Modifier.weight(1f))
                        TextButton(onClick = { onPreview(false) }) { Text(stringResource(R.string.action_close)) }
                    }
                    if (preview == null) EmptyState(stringResource(R.string.session_no_notices), stringResource(R.string.session_no_notices_text))
                    preview?.let { GlassesPreview(it.source, it.title, it.body, simulated = false, expandedBody = it.expandedBody) }
                }
            }
        }
    }
}

@Composable
private fun StatusRow(title: String, value: String, tone: Tone, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(value, color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        }
        ToneGlyph(tone)
    }
}
