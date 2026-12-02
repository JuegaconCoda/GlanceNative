package com.glancenative.durable

import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentLevel

/** UI guidance only: no permission changes, channel activation or notification access. */
internal data class DailyReadinessInput(
    val storageError: Boolean,
    val accessGranted: Boolean,
    val listenerConnected: Boolean,
    val policies: Collection<AppContentPolicy>,
    val paired: Boolean,
    val observeWanted: Boolean,
    val transmitWanted: Boolean,
    val channelActive: Boolean,
    val listening: Boolean,
    val signedResponses: Int = 0,
)

internal enum class DailyReadinessStep(val title: String, val action: String) {
    STORAGE_ERROR("Revisa el almacenamiento", "No se pudo confirmar la configuración guardada. Revisa el aviso de abajo antes de continuar."),
    ANDROID_ACCESS("Falta acceso de Android", "Concede manualmente el acceso a notificaciones y vuelve aquí."),
    LISTENER("Esperando a Android", "El acceso está concedido, pero Android aún no ha conectado el servicio. Espera y revisa el acceso si sigue igual."),
    SOURCE("Elige una aplicación", "Una sola aplicación basta. Añádela y selecciona L1 o superior en Privacidad."),
    SOURCE_TRANSMISSION("Falta permitir el envío", "Abre la aplicación configurada y activa «Mostrar en las G2»."),
    PAIR("Prepara el vínculo", "Pulsa «Crear vínculo privado». El vínculo de este móvil se comprueba por separado en el plugin."),
    LOCAL_CONSENT("Falta activar el modo habitual", "Marca las dos autorizaciones de abajo y pulsa «Activar conexión habitual a G2»."),
    TRANSMISSION_CONSENT("Envío habitual apagado", "Autoriza por separado el envío y pulsa «Activar conexión habitual a G2»."),
    CHANNEL("Canal todavía no disponible", "Espera a que aparezca «Listo para Even App». Si sigue detenido, revisa el aviso de abajo antes de volver a activarlo."),
    READY("Listo para Even App", "Abre en Even App el plugin correspondiente a este entorno. Usa «Guardar vínculo y conectar» la primera vez o «Conectar» si ya guardaste el código."),
}

internal data class DailyReadiness(val step: DailyReadinessStep, val responseHistory: String?)

internal fun dailyReadiness(input: DailyReadinessInput): DailyReadiness {
    val enabled = input.policies.filter { it.level != ContentLevel.DISABLED }
    val step = when {
        input.storageError -> DailyReadinessStep.STORAGE_ERROR
        !input.accessGranted -> DailyReadinessStep.ANDROID_ACCESS
        !input.listenerConnected -> DailyReadinessStep.LISTENER
        enabled.isEmpty() -> DailyReadinessStep.SOURCE
        enabled.none { it.transmit } -> DailyReadinessStep.SOURCE_TRANSMISSION
        !input.paired -> DailyReadinessStep.PAIR
        !input.observeWanted -> DailyReadinessStep.LOCAL_CONSENT
        !input.transmitWanted -> DailyReadinessStep.TRANSMISSION_CONSENT
        !input.channelActive || !input.listening -> DailyReadinessStep.CHANNEL
        else -> DailyReadinessStep.READY
    }
    val history = if (input.signedResponses > 0)
        "Se envió una respuesta al plugin durante este canal o el anterior. Esto no confirma la conexión actual; compruébala en Even App."
    else null
    return DailyReadiness(step, history)
}
