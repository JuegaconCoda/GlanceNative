// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import com.glancenative.content.AppPolicies
import com.glancenative.content.ContentLevel
import com.glancenative.notifications.NotificationSession
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.glancenative.Disclosure
import com.glancenative.InlineNote
import com.glancenative.SectionTitle
import com.glancenative.SettingToggle
import com.glancenative.Tone
import com.glancenative.Panel
import com.glancenative.Visual
import androidx.compose.ui.res.stringResource
import com.glancenative.R

internal class DailyAuthorizationDraft {
    var observation by mutableStateOf(false)
    var transmission by mutableStateOf(false)

    fun clear() {
        observation = false
        transmission = false
    }
}

@Composable
internal fun DailyConnectionCard(notificationAccessGranted: Boolean, draft: DailyAuthorizationDraft? = null,
    onApplications: (() -> Unit)? = null) {
    val context = LocalContext.current
    val state by DurableRuntime.state.collectAsStateWithLifecycle()
    val policies by AppPolicies.state.collectAsStateWithLifecycle()
    val local by NotificationSession.store.state.collectAsStateWithLifecycle()
    val ready = notificationAccessGranted && local.connected && !state.storageError
    val sourceEnabled = policies.values.any { it.level != ContentLevel.DISABLED }
    val sourceCanSend = policies.values.any { it.level != ContentLevel.DISABLED && it.transmit }
    // 19E.2: the copy result is a resource id (0 = none); the error is recognised by its id, not by its wording.
    var feedback by remember { mutableIntStateOf(0) }
    var diagnostics by remember { mutableStateOf(DurableRuntime.diagnostics()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) { diagnostics = DurableRuntime.diagnostics(); delay(1_000) }
        }
    }
    val guidance = dailyReadiness(DailyReadinessInput(
        storageError = state.storageError, accessGranted = notificationAccessGranted,
        listenerConnected = local.connected, policies = policies.values, paired = state.paired,
        observeWanted = state.observeWanted, transmitWanted = state.transmitWanted,
        channelActive = state.transmitting, listening = diagnostics.listening,
        signedResponses = diagnostics.http.signed,
    ))
    if (onApplications == null || draft == null) {
        ConnectionDiagnostics(state, diagnostics, guidance)
        return
    }
    val localAuthorized = state.observeWanted || draft.observation
    Panel {
            Text(stringResource(guidance.step.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(stringResource(guidance.step.action), color = Visual.muted)
            if (guidance.step == DailyReadinessStep.SOURCE || guidance.step == DailyReadinessStep.SOURCE_TRANSMISSION) {
                OutlinedButton(onClick = onApplications, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ready_configure_app)) }
            }
            // 19B: the apps of the former brand may stay installed and use the same loopback port; only one
            // companion can listen at a time and the signed channel rejects the other's pairing.
            InlineNote(stringResource(R.string.daily_one_companion), Tone.Info)
            if (!state.paired && !state.storageError) Button(onClick = { DurableRuntime.createPair() }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.pair_create)) }
            // 19A.1: copying the code stays here (it is part of the setup); port changes and unlinking moved to
            // Ajustes → Dispositivos y conexión (PairingAdvanced).
            if (state.paired) Disclosure(stringResource(R.string.pair_code_title)) {
                Button(onClick = { feedback = if (DurableRuntime.copyPair(context)) R.string.pair_copied else R.string.pair_copy_failed },
                    modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.pair_copy)) }
                InlineNote(stringResource(R.string.pair_paste_note), Tone.Info)
                if (feedback != 0) InlineNote(stringResource(feedback), if (feedback == R.string.pair_copy_failed) Tone.Error else Tone.Ok)
                Text(stringResource(R.string.pair_moved_note), color = Visual.muted,
                    style = MaterialTheme.typography.bodySmall)
            }
            if (!state.transmitting) {
            HorizontalDivider(color = Visual.line)
            SectionTitle(stringResource(R.string.auth_title))
            if (state.observeWanted) InlineNote(stringResource(R.string.auth_local_saved), Tone.Ok)
            else {
                AuthorizationRow(stringResource(R.string.auth_local_row),
                    checked = draft.observation, enabled = ready && sourceEnabled) {
                    draft.observation = it
                    if (!it) draft.transmission = false
                }
                Button(enabled = ready && draft.observation && sourceEnabled, modifier = Modifier.fillMaxWidth(),
                    onClick = { DurableRuntime.enable(context, false) }) { Text(stringResource(R.string.auth_local_save)) }
            }
            AuthorizationRow(stringResource(R.string.auth_send_row),
                checked = draft.transmission, enabled = ready && localAuthorized && state.paired && sourceCanSend) {
                draft.transmission = it
            }
            Button(enabled = ready && localAuthorized && draft.transmission && state.paired && sourceCanSend, modifier = Modifier.fillMaxWidth(),
                onClick = { draft.clear(); DurableRuntime.enable(context, true) }) { Text(stringResource(R.string.auth_activate)) }
            }
            Text(stringResource(state.message), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            if (state.observeWanted || state.transmitWanted) {
                OutlinedButton(onClick = { draft.clear(); DurableRuntime.userStop() }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.daily_stop_clear))
                }
                Text(stringResource(R.string.daily_pair_kept), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            }
    }
}

/**
 * Extra pairing options (19A.1: moved from Sesión to Ajustes → Dispositivos y conexión). Same runtime calls and
 * confirmations as before; [draft] is the session's pending authorization, cleared exactly as it was.
 */
@Composable
internal fun PairingAdvanced(draft: DailyAuthorizationDraft) {
    val state by DurableRuntime.state.collectAsStateWithLifecycle()
    var confirmUnlink by remember { mutableStateOf(false) }
    var confirmPortChanges by remember { mutableStateOf(false) }
    Panel {
        SectionTitle(stringResource(R.string.pair_advanced_title))
        if (!state.paired && !state.storageError) Text(stringResource(R.string.pair_none_yet), color = Visual.muted)
        if (state.paired) {
            val canChangePorts = !state.storageError && (state.localPortChangeEligible || state.allowLocalPortChanges)
            SettingToggle(stringResource(R.string.pair_port_toggle), state.allowLocalPortChanges, enabled = canChangePorts,
                supporting = stringResource(R.string.pair_port_toggle_note)) {
                if (it) confirmPortChanges = true else {
                    DurableRuntime.setLocalPortChanges(false); draft.clear()
                }
            }
            if (!state.localPortChangeEligible)
                InlineNote(stringResource(R.string.pair_port_unsupported), Tone.Warning)
        }
        if (state.paired || state.storageError) TextButton(onClick = { confirmUnlink = true },
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.pair_unpair_revoke)) }
    }
    if (confirmUnlink) AlertDialog(onDismissRequest = { confirmUnlink = false }, title = { Text(stringResource(R.string.pair_revoke_title)) },
        text = { Text(stringResource(R.string.pair_revoke_text)) },
        confirmButton = { TextButton(onClick = { DurableRuntime.unlink(); draft.clear(); confirmUnlink = false },
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.pair_unpair)) } },
        dismissButton = { TextButton(onClick = { confirmUnlink = false }) { Text(stringResource(R.string.action_cancel)) } })
    if (confirmPortChanges) AlertDialog(onDismissRequest = { confirmPortChanges = false },
        title = { Text(stringResource(R.string.pair_port_confirm_title)) },
        text = { Text(stringResource(R.string.pair_port_confirm_text)) },
        confirmButton = { TextButton(onClick = { DurableRuntime.setLocalPortChanges(true); draft.clear(); confirmPortChanges = false }) { Text(stringResource(R.string.pair_port_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmPortChanges = false }) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable
private fun AuthorizationRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.padding(12.dp))
        Text(label, Modifier.weight(1f).padding(vertical = 8.dp))
    }
}

@Composable
private fun ConnectionDiagnostics(state: DurableUiState, diagnostics: DurableChannelDiagnostics, guidance: DailyReadiness) {
    val http = diagnostics.http
    Text(stringResource(state.message))
    Text(stringResource(R.string.diag_local_state, stringResource(if (state.observeWanted) R.string.diag_allowed_f else R.string.diag_off_f), stringResource(if (state.transmitWanted) R.string.diag_allowed_m else R.string.diag_off_m)))
    Text(if (diagnostics.listening) stringResource(R.string.diag_http_on) else stringResource(R.string.diag_http_off),
        style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.diag_counts_1, http.connections, http.requests, http.preflights))
    Text(stringResource(R.string.diag_counts_2, http.challenges, http.snapshots, http.signed))
    Text(stringResource(R.string.diag_counts_3, state.events, state.acknowledged, state.displaced))
    Text(stringResource(R.string.diag_http_result, stringResource(http.result.label), http.status.takeIf { it != 0 }?.toString() ?: stringResource(R.string.diag_no_response)))
    guidance.responseHistory?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = Visual.muted) }
}
