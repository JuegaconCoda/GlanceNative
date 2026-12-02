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
    var feedback by remember { mutableStateOf("") }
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
            Text(guidance.step.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(guidance.step.action, color = Visual.muted)
            if (guidance.step == DailyReadinessStep.SOURCE || guidance.step == DailyReadinessStep.SOURCE_TRANSMISSION) {
                OutlinedButton(onClick = onApplications, modifier = Modifier.fillMaxWidth()) { Text("Configurar aplicación") }
            }
            // 19B: the apps of the former brand may stay installed and use the same loopback port; only one
            // companion can listen at a time and the signed channel rejects the other's pairing.
            InlineNote("Solo una app compañera puede usar la conexión local a la vez. Si tienes otra instalada (otra app similar o una versión anterior), detén su conexión antes de activar esta.", Tone.Info)
            if (!state.paired && !state.storageError) Button(onClick = { DurableRuntime.createPair() }, modifier = Modifier.fillMaxWidth()) { Text("Crear vínculo privado") }
            // 19A.1: copying the code stays here (it is part of the setup); port changes and unlinking moved to
            // Ajustes → Dispositivos y conexión (PairingAdvanced).
            if (state.paired) Disclosure("Código de vínculo") {
                Button(onClick = { feedback = if (DurableRuntime.copyPair(context)) "Código copiado. Pégalo solo en tu plugin; no lo compartas." else "No se pudo copiar el código" },
                    modifier = Modifier.fillMaxWidth()) { Text("Copiar código de vínculo") }
                InlineNote("Pega el código solo en tu plugin. Copiarlo usa el portapapeles del móvil.", Tone.Info)
                if (feedback.isNotEmpty()) InlineNote(feedback, if (feedback.startsWith("No se pudo")) Tone.Error else Tone.Ok)
                Text("Reconexión por cambio de puerto y desvincular: Ajustes → Dispositivos y conexión.", color = Visual.muted,
                    style = MaterialTheme.typography.bodySmall)
            }
            if (!state.transmitting) {
            HorizontalDivider(color = Visual.line)
            SectionTitle("Autorizaciones")
            if (state.observeWanted) InlineNote("Autorización local guardada", Tone.Ok)
            else {
                AuthorizationRow("Autorizar el modo habitual con las aplicaciones y niveles elegidos, también cuando Android lo reanude.",
                    checked = draft.observation, enabled = ready && sourceEnabled) {
                    draft.observation = it
                    if (!it) draft.transmission = false
                }
                Button(enabled = ready && draft.observation && sourceEnabled, modifier = Modifier.fillMaxWidth(),
                    onClick = { DurableRuntime.enable(context, false) }) { Text("Guardar autorización local sin envío") }
            }
            AuthorizationRow("Permitir por separado el envío local a Even App/G2 de las aplicaciones que tienen envío habilitado.",
                checked = draft.transmission, enabled = ready && localAuthorized && state.paired && sourceCanSend) {
                draft.transmission = it
            }
            Button(enabled = ready && localAuthorized && draft.transmission && state.paired && sourceCanSend, modifier = Modifier.fillMaxWidth(),
                onClick = { draft.clear(); DurableRuntime.enable(context, true) }) { Text("Activar conexión habitual a G2") }
            }
            Text(state.message, color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            if (state.observeWanted || state.transmitWanted) {
                OutlinedButton(onClick = { draft.clear(); DurableRuntime.userStop() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Detener y borrar contenido")
                }
                Text("El vínculo se conserva.", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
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
        SectionTitle("Vínculo y reconexión")
        if (!state.paired && !state.storageError) Text("Todavía no hay un vínculo. Créalo desde Sesión.", color = Visual.muted)
        if (state.paired) {
            val canChangePorts = !state.storageError && (state.localPortChangeEligible || state.allowLocalPortChanges)
            SettingToggle("Reconectar si Even App cambia de puerto", state.allowLocalPortChanges, enabled = canChangePorts,
                supporting = "Activada por defecto: permite recuperar la conexión cuando Even App cambia el puerto local, solo en el mismo " +
                    "host local vinculado y con tu código privado. Cambiar la opción detiene el canal y requiere autorizarlo de nuevo.") {
                if (it) confirmPortChanges = true else {
                    DurableRuntime.setLocalPortChanges(false); draft.clear()
                }
            }
            if (!state.localPortChangeEligible)
                InlineNote("El origen guardado por Even App no admite cambios de puerto.", Tone.Warning)
        }
        if (state.paired || state.storageError) TextButton(onClick = { confirmUnlink = true },
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Desvincular y revocar código") }
    }
    if (confirmUnlink) AlertDialog(onDismissRequest = { confirmUnlink = false }, title = { Text("¿Revocar este vínculo?") },
        text = { Text("Se detiene la conexión y el código anterior deja de funcionar. No cambia el permiso de Android.") },
        confirmButton = { TextButton(onClick = { DurableRuntime.unlink(); draft.clear(); confirmUnlink = false },
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Desvincular") } },
        dismissButton = { TextButton(onClick = { confirmUnlink = false }) { Text("Cancelar") } })
    if (confirmPortChanges) AlertDialog(onDismissRequest = { confirmPortChanges = false },
        title = { Text("¿Permitir cambios de puerto local?") },
        text = { Text("Se admitirá otro puerto del mismo host local después de la primera conexión firmada compatible. Otro contexto de ese host con tu código privado también podría autenticarse. El canal se detendrá y sus autorizaciones quedarán apagadas.") },
        confirmButton = { TextButton(onClick = { DurableRuntime.setLocalPortChanges(true); draft.clear(); confirmPortChanges = false }) { Text("Permitir y detener canal") } },
        dismissButton = { TextButton(onClick = { confirmPortChanges = false }) { Text("Cancelar") } })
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
    Text(state.message)
    Text("Local: ${if (state.observeWanted) "autorizada" else "apagada"} · envío: ${if (state.transmitWanted) "autorizado" else "apagado"}")
    Text(if (diagnostics.listening) "HTTP local · 127.0.0.1:4179" else "HTTP detenido · último estado",
        style = MaterialTheme.typography.titleMedium)
    Text("Conexiones ${http.connections} · peticiones ${http.requests} · OPTIONS ${http.preflights}")
    Text("Desafíos ${http.challenges} · estados ${http.snapshots} · respuestas firmadas ${http.signed}")
    Text("Eventos ${state.events} · acuse v${state.acknowledged} · omitidos ${state.displaced}")
    Text("${http.result.label} · HTTP ${http.status.takeIf { it != 0 } ?: "sin respuesta"}")
    guidance.responseHistory?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Visual.muted) }
}
