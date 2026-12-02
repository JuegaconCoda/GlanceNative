package com.glancenative.durable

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

internal data class LiveNotice(val source: String, val title: String, val body: String?, val expandedBody: String? = body) {
    override fun toString() = "LiveNotice(content withheld)"
}

internal data class LiveOverview(
    val pages: Int = 0, val seconds: Int = PinnedPresentation.DEFAULT_SECONDS,
    val preview: LiveNotice? = null,
)

internal fun ExtractedContent.toLiveNotice(): LiveNotice {
    if (level == ContentLevel.NOTICE_ONLY) return LiveNotice(source, "Nuevo aviso autorizado", null)
    fun read(field: ContentField) = fields[field]?.takeIf { level.permits(field) && it.access == FieldAccess.ACCESSIBLE }
        ?.values?.joinToString(" ")?.takeIf(String::isNotBlank)
    val extended = advanced.texts.take(4).takeIf { level == ContentLevel.ALL_STANDARD_CONTENT }.orEmpty()
    val title = read(ContentField.TITLE) ?: read(ContentField.BIG_TITLE)
        ?: extended.firstOrNull { it.role == TextRole.TITLE }?.text
    val standard = read(ContentField.TEXT)
    val long = read(ContentField.BIG_TEXT) ?: read(ContentField.TEXT_LINES)
    val fallback = extended.filter { it.role != TextRole.TITLE }.joinToString(" ") { it.text }.takeIf(String::isNotBlank)
    val body = standard ?: long ?: fallback
    return LiveNotice(source, title?.take(128) ?: if (body == null) "Notificación sin texto" else "",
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
                    else overview = withContext(Dispatchers.IO) { DurableRuntime.visualOverview(livePreview) }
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
                StatusChip(if (channel.paired) "Vínculo guardado" else "Sin vincular", if (channel.paired) Tone.Ok else Tone.Neutral)
            }
            GlassesPicture(if (receiving) picture else ConnectionPicture.CLOSED, Modifier.fillMaxWidth().height(120.dp))
            Text(when {
                receiving -> "Even App está recibiendo"
                channel.transmitWanted -> "Esperando a Even App"
                else -> "Conexión habitual apagada"
            }, style = MaterialTheme.typography.bodyLarge, color = if (receiving) Visual.light else Visual.muted)
            Button(onClick = onSession, modifier = Modifier.fillMaxWidth()) { Text("Gestionar conexión") }
        }
        Spacer(Modifier.height(Visual.gap))
        Panel {
            SectionTitle("Estado")
            // When access is missing the banner above already carries the warning and the action.
            if (accessGranted) {
                StatusRow("Acceso de Android", "Concedido", Tone.Ok)
                HorizontalDivider(color = Visual.line)
            }
            StatusRow("Vínculo con Even App", if (channel.paired) "Guardado en este móvil" else "Aún no creado", if (channel.paired) Tone.Ok else Tone.Neutral,
                onSession)
            HorizontalDivider(color = Visual.line)
            StatusRow("Aplicaciones", if (configured == 0) "Ninguna configurada" else (if (configured == 1) "1 configurada" else "$configured configuradas") + " · " + (if (pinned == 1) "1 fijada" else "$pinned fijadas"),
                if (configured == 0) Tone.Neutral else Tone.Ok, onApplications)
        }
    } else if (notificationSettings) {
        // Ajustes → Notificaciones (19A.1): the same runtime settings that used to sit in Sesión.
        Panel {
            SectionTitle("Pantalla principal de las G2")
            val modes = MainDisplayMode.entries
            Segmented(modes.map { if (it == MainDisplayMode.PINNED_ONLY) "Solo fijadas" else "Principal automática" },
                modes.indexOf(channel.mainMode), enabled = !channel.storageError) { index ->
                scope.launch(Dispatchers.IO) { DurableRuntime.setMainMode(modes[index]) }
            }
            Text("Los avisos de apps sin fijar desaparecen al terminar su plazo.", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(color = Visual.line)
            Text("Duración de los avisos", style = MaterialTheme.typography.titleSmall)
            if (channel.transmitting) {
                val durations = PinnedPresentation.durations
                Segmented(durations.map { "$it s" }, durations.indexOf(overview.seconds)) { index ->
                    scope.launch { withContext(Dispatchers.IO) { DurableRuntime.setBubbleDuration(durations[index]) } }
                }
            } else Text("Disponible mientras la conexión habitual está activa.", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(color = Visual.line)
            Text("La prioridad, la fijación y el nivel de cada app se eligen en Aplicaciones.", color = Visual.muted,
                style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onApplications, modifier = Modifier.fillMaxWidth()) { Text("Abrir Aplicaciones") }
        }
    } else {
        // Sesión (19A.1): only what the session shows now; the settings live in Ajustes.
        Panel {
            SectionTitle("Presentación en las G2")
            Text(if (channel.mainMode == MainDisplayMode.PINNED_ONLY) "Pantalla principal: solo fijadas" else "Pantalla principal: automática",
                style = MaterialTheme.typography.bodyMedium)
            Text(if (overview.pages == 0) "Ninguna página fijada activa. Elige qué fijar desde Aplicaciones."
                else "${overview.pages} páginas fijadas activas", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            if (channel.transmitting) Text("Duración de los avisos: ${overview.seconds} s", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            Text(if (channel.showPhoneBattery) "Batería del móvil: visible en las G2" else "Batería del móvil: oculta",
                color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (channel.transmitting) TextButton(onClick = { onPreview(true) }) { Text("Ver aviso actual") }
                TextButton(onClick = onSettings) { Text("Cambiar en Ajustes") }
            }
        }
        if (livePreview && channel.transmitting) {
            Dialog(onDismissRequest = { onPreview(false) }) {
                val preview = overview.preview
                Panel(Modifier.verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("Vista previa de las G2", Modifier.weight(1f))
                        TextButton(onClick = { onPreview(false) }) { Text("Cerrar") }
                    }
                    if (preview == null) EmptyState("No hay avisos activos", "Cuando llegue un aviso autorizado lo verás aquí.")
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
