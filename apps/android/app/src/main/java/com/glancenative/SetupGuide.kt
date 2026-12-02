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

/**
 * 19C: first-run guide. A pure checklist computed from real state (Android access, apps, pairing, channel); it never
 * grants anything itself and never claims a permission Android has not reported. It disappears once setup is done or
 * when the user hides it, and can be reopened from Ajustes → Diagnóstico.
 */
internal enum class SetupStep(val title: String, val why: String, val action: String?) {
    REQUIREMENTS("Qué necesitas", "Necesitas gafas Even G2 vinculadas en Even App, y el plugin «GlanceNative for Even G2» instalado en Even App " +
        "(Even Hub). GlanceNative en el teléfono y el plugin en Even App trabajan juntos.", null),
    ACCESS("Permite leer notificaciones", "Android solo deja leer avisos a una app que tú activas en sus ajustes. GlanceNative " +
        "solo leerá las apps que elijas después, con el nivel de privacidad que decidas.", "Abrir acceso de Android"),
    APPS("Elige qué apps llegan a las gafas", "Ninguna está autorizada por defecto. Añade una, elige su nivel (L1–L4) y " +
        "activa «Mostrar en las G2».", "Ir a Aplicaciones"),
    PAIR("Vincula el plugin", "En Sesión crea el vínculo privado, cópialo y pégalo una vez en el plugin de Even App.", "Ir a Sesión"),
    CONNECT("Activa la conexión", "En Sesión autoriza y activa la conexión habitual. Después abre el plugin en Even App.", "Ir a Sesión"),
    FIRST_NOTICE("Recibe tu primer aviso", "Cuando Inicio diga «Even App está recibiendo», un aviso de una app autorizada " +
        "aparecerá en las G2. Si no llega, revisa «Solución de problemas» en Ajustes → Diagnóstico.", null),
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

/** "Ocultar guía" is remembered per variant in the app's private preferences; it never hides an Android warning. */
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
            Text("Primeros pasos", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
            Text("${progress.done.size} de ${setupChecks.size}", color = Visual.muted, style = MaterialTheme.typography.labelMedium)
        }
        Text(SetupStep.REQUIREMENTS.why, color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
        setupChecks.forEach { step ->
            val done = step in progress.done
            val current = step == progress.current
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                ToneGlyph(if (done) Tone.Ok else if (current) Tone.Info else Tone.Neutral, Modifier.padding(top = 2.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(step.title + if (done) " · hecho" else "", style = MaterialTheme.typography.titleSmall)
                    if (current || forced && !done) Text(step.why, color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
                    if (current && step.action != null) OutlinedButton(onClick = when (step) {
                        SetupStep.ACCESS -> onAccess; SetupStep.APPS -> onApplications; else -> onSession
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text(step.action) }
                }
            }
        }
        if (onHide != null) TextButton(onClick = onHide, modifier = Modifier.align(Alignment.End)) { Text("Ocultar guía") }
    }
}

/** Ajustes → Diagnóstico: plain answers for the usual states, without technical codes as the only explanation. */
@Composable
internal fun TroubleshootingPanel(onShowGuide: () -> Unit) {
    Panel {
        SectionTitle("Solución de problemas")
        for ((title, text) in troubleshooting) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(onClick = onShowGuide, modifier = Modifier.fillMaxWidth()) { Text("Mostrar la guía de primeros pasos en Inicio") }
    }
}

internal val troubleshooting = listOf(
    "Even App está cerrada" to "La conexión se queda «Esperando a Even App». Abre Even App y el plugin GlanceNative; se conecta solo.",
    "El plugin no está instalado" to "Instala «GlanceNative for Even G2» en Even App y pega en él el código de vínculo de Sesión.",
    "Las gafas están desconectadas" to "GlanceNative sigue preparado en el teléfono. Reconecta las G2 en Even App; los avisos nuevos volverán a mostrarse.",
    "Android retiró el acceso a notificaciones" to "Inicio muestra «Acceso de Android desactivado». Pulsa «Abrir acceso de Android» y actívalo de nuevo; el contenido anterior ya se borró.",
    "Even App cambió de puerto" to "Con «Reconectar si Even App cambia de puerto» (activada por defecto, en Ajustes → Dispositivos y conexión) se recupera sola. Si la desactivaste, el canal rechaza el puerto nuevo: actívala, o desvincula y vuelve a vincular.",
    "El vínculo no es válido" to "El plugin lo indica al conectar. En Sesión puedes copiar de nuevo el código, o desvincular y crear uno nuevo; después pégalo en el plugin.",
    "Reiniciaste el teléfono" to "Android vuelve a conectar el servicio de avisos al arrancar. Abre Even App y el plugin; si Sesión muestra la conexión apagada, actívala.",
    "Un aviso aparece en el filtro equivocado" to "Personalización (lápiz) → Reglas de filtros → «Corregir clasificación» o «Probar regla».",
)
