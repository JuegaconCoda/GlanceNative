// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentLevel
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource

/**
 * 19C: first-run guide. A pure checklist computed from real state (Android access, apps, pairing, channel); it never
 * grants anything itself and never claims a permission Android has not reported. It disappears once setup is done or
 * when the user hides it, and can be reopened from Ajustes → Diagnóstico.
 */
internal enum class SetupStep(@StringRes val title: Int, @StringRes val why: Int, @StringRes val action: Int?) {
    REQUIREMENTS(R.string.setup_requirements_title, R.string.setup_requirements_why, null),
    ACCESS(R.string.setup_access_title, R.string.setup_access_why, R.string.setup_access_action),
    APPS(R.string.setup_apps_title, R.string.setup_apps_why, R.string.setup_apps_action),
    PAIR(R.string.setup_pair_title, R.string.setup_pair_why, R.string.setup_go_session),
    CONNECT(R.string.setup_connect_title, R.string.setup_connect_why, R.string.setup_go_session),
    FIRST_NOTICE(R.string.setup_first_title, R.string.setup_first_why, null),
}

internal data class SetupInput(
    val accessGranted: Boolean, val policies: Collection<AppContentPolicy>, val paired: Boolean,
    val transmitting: Boolean, val receiving: Boolean,
)

/** REQUIREMENTS is information shown above the checklist; the five other steps are checked against real state. */
internal val setupChecks = SetupStep.entries - SetupStep.REQUIREMENTS

internal data class SetupProgress(val done: Set<SetupStep>) {
    /** The first step still pending, which gets its explanation and its button. */
    val current: SetupStep? get() = setupChecks.firstOrNull { it !in done }
    val complete: Boolean get() = current == null
}

internal fun setupProgress(input: SetupInput): SetupProgress {
    val apps = input.policies.any { it.level != ContentLevel.DISABLED && it.transmit }
    val done = buildSet {
        if (input.accessGranted) add(SetupStep.ACCESS)
        if (apps) add(SetupStep.APPS)
        if (input.paired) add(SetupStep.PAIR)
        if (input.transmitting) add(SetupStep.CONNECT)
        if (input.receiving) add(SetupStep.FIRST_NOTICE)
    }
    return SetupProgress(done)
}

/** "Ocultar guía" is remembered in the app's private preferences; it never hides an Android warning. */
internal object SetupGuidePreference {
    private const val FILE = "even_intelligence_ui"
    private const val KEY = "setup_guide_hidden"
    val hidden = MutableStateFlow<Boolean?>(null)
    fun load(context: Context) = hidden.value ?: context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY, false).also { hidden.value = it }
    fun set(context: Context, value: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit { putBoolean(KEY, value) }
        hidden.value = value
    }
}

@Composable
internal fun SetupGuideCard(progress: SetupProgress, forced: Boolean, onAccess: () -> Unit, onApplications: () -> Unit,
    onSession: () -> Unit, onHide: (() -> Unit)?) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.setup_guide_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
            Text(stringResource(R.string.setup_progress, progress.done.size, setupChecks.size), color = Visual.muted, style = MaterialTheme.typography.labelMedium)
        }
        Text(stringResource(SetupStep.REQUIREMENTS.why), color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
        setupChecks.forEach { step ->
            val done = step in progress.done
            val current = step == progress.current
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                ToneGlyph(if (done) Tone.Ok else if (current) Tone.Info else Tone.Neutral, Modifier.padding(top = 2.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(step.title) + if (done) stringResource(R.string.setup_done_suffix) else "", style = MaterialTheme.typography.titleSmall)
                    if (current || forced && !done) Text(stringResource(step.why), color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
                    if (current && step.action != null) OutlinedButton(onClick = when (step) {
                        SetupStep.ACCESS -> onAccess; SetupStep.APPS -> onApplications; else -> onSession
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(step.action)) }
                }
            }
        }
        if (onHide != null) TextButton(onClick = onHide, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.setup_hide)) }
    }
}

/** Ajustes → Diagnóstico: plain answers for the usual states, without technical codes as the only explanation. */
@Composable
internal fun TroubleshootingPanel(onShowGuide: () -> Unit) {
    Panel {
        SectionTitle(stringResource(R.string.trouble_title))
        for ((title, text) in troubleshooting) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(text), color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(onClick = onShowGuide, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.trouble_show_guide)) }
    }
}

internal val troubleshooting = listOf(
    R.string.trouble_even_closed to R.string.trouble_even_closed_text,
    R.string.trouble_no_plugin to R.string.trouble_no_plugin_text,
    R.string.trouble_glasses_off to R.string.trouble_glasses_off_text,
    R.string.trouble_access_removed to R.string.trouble_access_removed_text,
    R.string.trouble_port to R.string.trouble_port_text,
    R.string.trouble_pairing_invalid to R.string.trouble_pairing_invalid_text,
    R.string.trouble_restart to R.string.trouble_restart_text,
    R.string.trouble_wrong_filter to R.string.trouble_wrong_filter_text,
)
