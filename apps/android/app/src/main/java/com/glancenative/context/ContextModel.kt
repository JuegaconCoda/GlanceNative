package com.glancenative.context

import com.glancenative.content.ContentField
import com.glancenative.content.NoticeOccurrence
import com.glancenative.content.NoticePriority
import com.glancenative.content.ContentLevel
import com.glancenative.content.FieldAccess
import com.glancenative.advanced.TextOrigin

internal const val CONTEXT_CLASSIFIER_VERSION = 4

internal enum class ContextFilter(val label: String, val icon: String) {
    NAVIGATION("Navegación", "stop"), FITNESS("Entrenamiento", "weight"), PHONE("Llamadas", "call"),
    MESSAGES("Mensajería", "message"), TIMER("Temporizadores", "timer"), MEDIA("Multimedia", "media"),
    BANKING("Banca", "bank"), CALENDAR("Calendario", "calendar"), REMINDERS("Recordatorios", "tasks"),
    TRANSIT("Transporte público", "bus"), RIDE("Transporte bajo demanda", "car"),
    HOME("Domótica", "home"), PARCEL("Paquetería y pedidos", "parcel"), WEATHER("Meteorología", "weather"),
    DOWNLOAD("Descargas", "download"), TRANSFER("Transferencias y copias", "transfer"),
    SECURITY("Seguridad y sistema", "shield"), EMAIL("Correo", "email"), SPORTS("Deportes", "sports"),
    GENERAL("General", "notice"),
}

internal fun Set<ContextFilter>.contextFilterLabel(): String = ContextFilter.entries
    .filter { it in this }.joinToString(", ") { it.label }.ifEmpty { "Automático" }

internal enum class ContextCategory(val label: String) {
    GENERIC("Genérica"), MESSAGE("Mensaje"), CALL("Llamada"), NAVIGATION("Navegación"),
    PUBLIC_TRANSPORT("Transporte público"), WORKOUT("Entrenamiento"), WORKOUT_REST("Descanso entre series"),
    TIMER("Temporizador"), MEDIA("Multimedia"),
    CALENDAR("Calendario"), REMINDER("Recordatorio"), RIDE("Transporte bajo demanda"), HOME("Domótica"),
    PARCEL("Paquetería y pedidos"), WEATHER("Meteorología"), DOWNLOAD("Descarga"), TRANSFER("Transferencia o copia"),
    SECURITY("Seguridad y sistema"), EMAIL("Correo"), SPORTS("Deportes"), BANKING("Banca"),
    /** 19B.1B: a user filter chosen by a user rule; the finding names the rule (and so the filter). */
    CUSTOM("Filtro personalizado");

    fun filter(): ContextFilter? = when (this) {
        NAVIGATION -> ContextFilter.NAVIGATION
        PUBLIC_TRANSPORT -> ContextFilter.TRANSIT
        WORKOUT, WORKOUT_REST -> ContextFilter.FITNESS
        CALL -> ContextFilter.PHONE
        MESSAGE -> ContextFilter.MESSAGES
        TIMER -> ContextFilter.TIMER
        MEDIA -> ContextFilter.MEDIA
        CALENDAR -> ContextFilter.CALENDAR
        REMINDER -> ContextFilter.REMINDERS
        RIDE -> ContextFilter.RIDE
        HOME -> ContextFilter.HOME
        PARCEL -> ContextFilter.PARCEL
        WEATHER -> ContextFilter.WEATHER
        DOWNLOAD -> ContextFilter.DOWNLOAD
        TRANSFER -> ContextFilter.TRANSFER
        SECURITY -> ContextFilter.SECURITY
        EMAIL -> ContextFilter.EMAIL
        SPORTS -> ContextFilter.SPORTS
        BANKING -> ContextFilter.BANKING
        GENERIC, CUSTOM -> null
    }
}

internal fun Set<ContextFilter>.allows(category: ContextCategory): Boolean =
    isEmpty() || category.filter() in this || category == ContextCategory.PUBLIC_TRANSPORT && ContextFilter.NAVIGATION in this

internal enum class ContextState(val label: String) {
    EXERCISE("Ejercicio"), REST_ACTIVE("Descanso activo"), REST_ENDED("Fin de descanso indicado"),
    REST_CANCELLED("Cancelación indicada"), WORKOUT_ENDED("Entrenamiento finalizado"),
    NAVIGATING("Instrucción de navegación"), ARRIVED("Llegada indicada"),
    BOARDING("Indicación de subida"), ALIGHTING("Indicación de bajada"),
    TIMER_ACTIVE("Temporizador activo"), TIMER_PAUSED("Temporizador pausado"), TIMER_ENDED("Fin del temporizador indicado"),
    MESSAGE_RECEIVED("Mensaje indicado"), CALL_INCOMING("Llamada entrante"), CALL_ONGOING("Llamada en curso"),
    CALL_MISSED("Llamada perdida"),
}

internal enum class ContextConfidence(val label: String) {
    UNKNOWN("Desconocida"), LOW("Baja"), MEDIUM("Media"), HIGH("Alta"),
}

internal enum class ContextReason(val label: String) {
    PRIVACY("El nivel autorizado solo habilita la presentación básica"),
    NO_EVIDENCE("Faltan señales que distingan el contexto"),
    CONFLICT("Las señales se contradicen"),
    ANDROID_CATEGORY("Categoría publicada por Android"),
    ANDROID_STYLE("Estilo de notificación estructurado"),
    LABELED_FIELDS("Campos o estados explícitos en el aviso"),
    FILTER_MATCH("El filtro de la aplicación ayuda a interpretar el aviso"),
    FILTER_EXCLUDED("Las señales apuntan a un contexto fuera de los filtros seleccionados"),
    CATALOG_MATCH("El paquete y un encabezado del aviso coinciden con una regla local"),
    LOCATION_SHARING("El aviso describe una compartición de ubicación"),
    MANEUVER_NEEDS_CONTEXT("Se detectó una maniobra sin distancia ni categoría de navegación"),
    NAVIGATION_WITHOUT_MANEUVER("El aviso de navegación no aporta una maniobra reconocible"),
    CONTEXT_CONTINUITY("Se conserva la plantilla mientras llega una actualización completa"),
    NAVIGATION_ENDED("El aviso indica el fin de la navegación"),
    EXPLICIT_STATE("Estado publicado explícitamente en el aviso"),
    PUBLISHED_COUNTDOWN("Cuenta atrás publicada en el texto"),
    NATIVE_COUNTDOWN("Cuenta atrás estándar de Android"),
    ZERO_WITHOUT_HISTORY("El valor cero carece de una cuenta activa previa en este aviso"),
    COUNTDOWN_STALE("Falta una actualización reciente de la cuenta"),
    INSTRUCTION_STALE("La última instrucción ya no se considera reciente"),
    REFERENCE_ELAPSED("La referencia temporal pasó; falta una publicación que indique el final"),
    INCOMPLETE_TRANSITION("Falta evidencia para confirmar el cambio de estado"),
    REMOVED("Android retiró el aviso"),
    USER_RULE("Una regla del usuario eligió el filtro"),
}

internal enum class ContextField(val label: String) {
    EXERCISE("Ejercicio"), SET("Serie"), SET_TOTAL("Total de series"), REPETITIONS("Repeticiones"),
    WEIGHT("Peso"), WEIGHT_UNIT("Unidad de peso"), REMAINING_SECONDS("Segundos restantes publicados"),
    DURATION_SECONDS("Duración publicada en segundos"), MANEUVER("Maniobra"), DIRECTION("Dirección"),
    DISTANCE("Distancia"), INSTRUCTION("Instrucción"), NEXT_POINT("Siguiente punto"), DESTINATION("Destino"),
    TRANSPORT_MODE("Medio de transporte"), LINE("Línea"), STOP("Parada"),
}

internal enum class ContextOrigin(val label: String) {
    TITLE(ContentField.TITLE.origin), TEXT(ContentField.TEXT.origin), BIG_TEXT(ContentField.BIG_TEXT.origin),
    TEXT_LINES(ContentField.TEXT_LINES.origin), SUB_TEXT(ContentField.SUB_TEXT.origin),
    SUMMARY(ContentField.SUMMARY.origin), BIG_TITLE(ContentField.BIG_TITLE.origin), INFO(ContentField.INFO.origin),
    RV_COMPACT("Vista compacta"), RV_EXPANDED("Vista expandida"), BUILDER_COMPACT("Compacta reconstruida"),
    BUILDER_EXPANDED("Expandida reconstruida"), ANDROID_CATEGORY("Categoría Android"),
    ANDROID_STYLE("Estilo Android"), ANDROID_CALL_TYPE("Tipo de llamada Android"),
    ANDROID_COUNTDOWN("Cronómetro Android con cuenta atrás"), ANDROID_PROGRESS("Progreso estándar de Android"),
    APP_PACKAGE("Paquete de un catálogo local"),
}

/** The adapter supplies only closed, public signals. Android objects and private messages never enter the engine. */
internal enum class ContextStyle { NONE, MESSAGING, CALL, MEDIA }
internal enum class ContextCallType { UNKNOWN, INCOMING, ONGOING }
internal data class ContextSignals(val style: ContextStyle = ContextStyle.NONE, val call: ContextCallType = ContextCallType.UNKNOWN,
    val progress: Boolean = false)

internal data class ContextDatum(val value: String, val origins: Set<ContextOrigin>) {
    override fun toString() = "ContextDatum($origins)"
}

internal data class ContextFinding(
    val category: ContextCategory, val state: ContextState?, val confidence: ContextConfidence,
    val reason: ContextReason, val evidence: Set<ContextOrigin> = emptySet(),
    val fields: Map<ContextField, ContextDatum> = emptyMap(),
    /** Set only when a user rule decided the category; carries ids and version, never text. */
    val rule: com.glancenative.rules.RuleMatch? = null,
) {
    override fun toString() = "ContextFinding($category, $state, $confidence, $reason)"

    companion object {
        fun generic(reason: ContextReason, confidence: ContextConfidence = ContextConfidence.UNKNOWN,
            evidence: Set<ContextOrigin> = emptySet()) = ContextFinding(ContextCategory.GENERIC, null, confidence, reason, evidence)
    }
}

internal data class ContextTransition(
    val from: ContextState?, val to: ContextState?, val revision: Long, val maneuverChanged: Boolean = false,
)

internal enum class ContextPresentation(val label: String) {
    PINNED("Fijado"), PRIMARY("Principal automática"), BUBBLE("Aviso temporal visible"),
    QUEUED("Aviso temporal en cola"), SILENT("Silenciosa · sin burbuja nueva"),
    AVAILABLE("Disponible para fijar"), REMOVED("Retirado"),
}

internal data class ContextObservation(
    val occurrence: NoticeOccurrence, val revision: Long, val source: String, val finding: ContextFinding,
    val lastTransition: ContextTransition?, val classifierVersion: Int = CONTEXT_CLASSIFIER_VERSION,
) {
    override fun toString() = "ContextObservation($occurrence, revision=$revision, $finding)"
}

internal data class ContextDiagnostic(
    val observation: ContextObservation, val presentation: ContextPresentation, val priority: NoticePriority,
    val hud: ContextHud? = null,
    val input: ContextInputStatus? = null,
    val filters: Set<ContextFilter> = emptySet(),
)

internal data class ContextInputStatus(
    val wireVersion: Long,
    val level: ContentLevel,
    val category: String?,
    val fields: Map<ContentField, FieldAccess>,
    val additionalOrigins: Set<TextOrigin>,
    val additionalStatus: String,
    val callbackMs: Long?,
    val extractedMs: Long,
    val classifiedMs: Long?,
)
