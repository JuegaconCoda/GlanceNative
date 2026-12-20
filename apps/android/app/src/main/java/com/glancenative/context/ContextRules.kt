// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.context

import com.glancenative.context.ContextCategory.*
import com.glancenative.context.ContextConfidence.*
import com.glancenative.context.ContextField.*
import com.glancenative.context.ContextOrigin.ANDROID_CALL_TYPE
import com.glancenative.context.ContextOrigin.ANDROID_CATEGORY
import com.glancenative.context.ContextOrigin.ANDROID_COUNTDOWN
import com.glancenative.context.ContextOrigin.ANDROID_STYLE
import com.glancenative.context.ContextReason.*
import com.glancenative.context.ContextState.*
import com.glancenative.context.ContextState.EXERCISE as ACTIVE_EXERCISE

/** A user filter supplies context while the notification still supplies the maneuver or state. */
internal object ContextRules {
    private fun pattern(value: String) = Regex(value, RegexOption.IGNORE_CASE)
    // 19E.3: a distance is metric as before, or imperial (ft/mi/yd, long forms and plurals, decimals, US thousands and
    // ¼ ½ ¾). It is kept exactly as written and never converted. The Spanish alternatives of every rule are unchanged.
    private const val METRIC = "\\d{1,5}(?:[.,]\\d{1,2})?\\s*(?:km|m)"
    private const val IMPERIAL = "(?:\\d{1,3}(?:,\\d{3})+|\\d{1,5}(?:[.,]\\d{1,2})?|\\d{0,2}[¼½¾])\\s*(?:miles?|mi|feet|foot|ft|yards?|yd)\\b"
    private const val DIST = "(?:$METRIC|$IMPERIAL)"
    private val exercise = pattern("(?:ejercicio(?: actual)?|(?:current )?exercise)\\s*:\\s*(.{1,120})")
    private val series = pattern("(?:serie|set)\\s*[:#]?\\s*([1-9]\\d{0,2})(?:\\s*(?:/|de|of)\\s*([1-9]\\d{0,2}))?(?:\\s*[-–·]\\s*(\\d{1,4}(?:[.,]\\d{1,3})?)\\s*(kg|lbs?)\\s*[x×]\\s*(\\d{1,3}(?:\\s*[-–]\\s*\\d{1,3})?)\\s*reps?)?")
    private val reps = pattern("(?:repeticiones|repetitions|reps)\\s*:?\\s*([1-9]\\d{0,2}(?:\\s*[-–]\\s*[1-9]\\d{0,2})?)")
    private val weight = pattern("(?:peso|weight)\\s*:?\\s*(\\d{1,4}(?:[.,]\\d{1,3})?)\\s*(kg|lbs?)")
    private val turn = pattern("(?:(?:gira|gire|dobla|doble|mantente|mant[eé]ngase|sigue|siga|contin[uú]a|contin[uú]e|turn|keep|bear)\\s+(?:(?:ligeramente|slightly|slight|sharp)\\s+)?|(?:slight|sharp)\\s+)(?:(?:a|hacia)\\s+la\\s+)?(izquierda|derecha|left|right)(?:\\s+(?:en|in)\\s+($DIST))?(?:\\s+(?:hacia|onto|por|on|en|at)\\s+(.{1,100}))?[.!]?")
    private val distancePrefix = pattern("(?:en|in)\\s+($DIST)\\s*[,·:]?\\s+(.{1,150})")
    private val straight = pattern("(sigue recto|contin[uú]a recto|go straight|continue straight)(?:\\s+(?:durante|for|en|in)\\s+($DIST))?[.!]?")
    private val uTurn = pattern("(?:da la vuelta|haz un cambio de sentido|make a u-turn)(?:\\s+(?:en|in)\\s+($DIST))?[.!]?")
    private val walking = pattern("(?:(?:dir[ií]gete|dir[ií]jase|camina|camine|caminar|ve|vaya|sigue|siga|contin[uú]a|contin[uú]e|avanza|avance)\\s+(?:a|al|hacia)|(?:walk|head|proceed|continue)\\s+(?:to|towards?))\\s+(.{1,100})")
    // 19E.3, English only: "Head north [on X]", "Continue onto/on X [for 2 mi]" are walk, like "Dirígete a"/"Continúa hacia".
    private val walkingEn = pattern("(?:head\\s+(?:north|south|east|west|northeast|northwest|southeast|southwest)(?:\\s+(?:on|toward|towards)\\s+(.{1,100}?))?|continue\\s+(?:onto|on)\\s+(.{1,100}?))(?:\\s+for\\s+($DIST))?[.!]?")
    // 19E.3, English only, new MANEUVER values (the 0.1.19 plugin shows them as the generic card): exit, roundabout, merge.
    private val exitRamp = pattern("take\\s+(?:the\\s+)?exit(?:\\s+(\\d{1,3}[a-z]?))?(?:\\s+on\\s+the\\s+(left|right))?(?:\\s+(?:toward|towards|to|onto)\\s+(.{1,100}?))?[.!]?")
    private val roundabout = pattern("(?:(?:at|in)\\s+the\\s+(?:roundabout|traffic\\s+circle|rotary)\\s*,?\\s+take\\s+the\\s+(?:[1-9](?:st|nd|rd|th)|first|second|third|fourth|fifth|sixth)\\s+exit(?:\\s+(?:onto|toward|towards|to)\\s+(.{1,100}?))?|enter\\s+the\\s+(?:roundabout|traffic\\s+circle|rotary))[.!]?")
    private val merge = pattern("merge(?:\\s+(left|right))?(?:\\s+(?:onto|on|into)\\s+(.{1,100}?))?[.!]?")
    private val distance = pattern("(?:distancia|distance)\\s*:\\s*($DIST)")
    private val bareDistance = pattern("($DIST)")
    private val destination = pattern("(?:destino|destination)\\s*:\\s*(.{1,100})")
    private val line = pattern("(?:l[ií]nea|line|ruta|route)\\s*[:#]?\\s*([a-z0-9][a-z0-9-]{0,15})")
    private val stop = pattern("(?:parada|stop|estaci[oó]n|station)\\s*:\\s*(.{1,100})")
    private val board = pattern("(?:toma|sube a|take|board)\\s+(?:(?:el|la|the)\\s+)?(autob[uú]s|bus|metro|subway|tren|train|tranv[ií]a|tram)\\s+([a-z0-9][a-z0-9-]{0,15})(?:\\s+(?:en|at)\\s+(.{1,100}))?")
    private val alight = pattern("(?:baja en|b[aá]jate en|get off at|alight at)\\s+(.{1,100})")
    private val transportMode = pattern("(?:transporte|transport)\\s*:\\s*(autob[uú]s|bus|metro|subway|tren|train|tranv[ií]a|tram)")
    private val messageTitle = pattern("(?:nuevo mensaje|new message|mensaje recibido|message received)[.!]?")
    private val messageFromTitle = pattern("(?:nuevo mensaje de|mensaje de|new message from|message from)\\s*:?\\s+.{1,120}")
    private const val CALL_ES = "(?:llamada(?: de voz| de video| de vídeo)?|videollamada)"
    private const val CALL_EN = "(?:(?:voice |video )?call)"
    private const val INCOMING_CALL = "(?:$CALL_ES entrante|incoming $CALL_EN)"
    private val incomingTitle = pattern("$INCOMING_CALL[.!]?")
    private val incomingCall = pattern("$INCOMING_CALL(?:\\s*[:·]\\s*.{1,120})?[.!]?")
    private val ongoingCall = pattern("(?:$CALL_ES en curso|ongoing $CALL_EN)(?:\\s*[:·]\\s*.{1,120})?[.!]?")
    private val missedCall = pattern("(?:$CALL_ES perdida|missed $CALL_EN)(?:\\s*[:·]\\s*.{1,120})?[.!]?")
    private val playback = pattern("(?:reproduciendo|now playing)(?:\\s*[:·]\\s*.{1,120})?[.!]?")
    private val invalidExercise = pattern("(?:completar serie|complete set|workout|entrenamiento|descanso.*|rest\\b.*)")
    private val explicitStates = mapOf(
        "ejercicio en curso" to ACTIVE_EXERCISE, "exercise in progress" to ACTIVE_EXERCISE,
        "descanso en curso" to REST_ACTIVE, "rest in progress" to REST_ACTIVE,
        "descanso finalizado" to REST_ENDED, "descanso terminado" to REST_ENDED, "descanso completado" to REST_ENDED,
        "se acabó el tiempo de descanso" to REST_ENDED, "rest finished" to REST_ENDED, "rest complete" to REST_ENDED,
        "rest completed" to REST_ENDED, "rest ended" to REST_ENDED, "rest time is over" to REST_ENDED,
        "descanso cancelado" to REST_CANCELLED, "rest cancelled" to REST_CANCELLED, "rest canceled" to REST_CANCELLED,
        "entrenamiento finalizado" to WORKOUT_ENDED, "entrenamiento completado" to WORKOUT_ENDED,
        "workout finished" to WORKOUT_ENDED, "workout completed" to WORKOUT_ENDED,
        "temporizador finalizado" to TIMER_ENDED, "temporizador terminado" to TIMER_ENDED,
        "temporizador pausado" to TIMER_PAUSED, "timer paused" to TIMER_PAUSED,
        "timer finished" to TIMER_ENDED, "timer expired" to TIMER_ENDED, "timer ended" to TIMER_ENDED,
        "has llegado a tu destino" to ARRIVED, "has llegado al destino" to ARRIVED,
        "you have arrived at your destination" to ARRIVED, "you've arrived at your destination" to ARRIVED,
        "you have arrived" to ARRIVED, "you've arrived" to ARRIVED,
    )
    private val workoutStates = setOf(ACTIVE_EXERCISE, REST_ACTIVE, REST_ENDED, REST_CANCELLED, WORKOUT_ENDED)
    private val timerStates = setOf(TIMER_PAUSED, TIMER_ENDED)
    private val headingOrigins = setOf(ContextOrigin.TITLE, ContextOrigin.BIG_TITLE)
    private val viewOrigins = setOf(ContextOrigin.RV_COMPACT, ContextOrigin.RV_EXPANDED, ContextOrigin.BUILDER_COMPACT, ContextOrigin.BUILDER_EXPANDED)

    private val navigationEnds = setOf(
        "navegación finalizada", "navegacion finalizada", "navegación cancelada", "navegacion cancelada",
        "ruta finalizada", "ruta cancelada", "navigation ended", "navigation cancelled", "navigation canceled",
        "route ended", "route cancelled", "route canceled",
    )

    fun classify(input: ContextRuleInput): ContextFinding {
        if (input.category == "location_sharing") return ContextFinding.generic(LOCATION_SHARING, LOW, setOf(ANDROID_CATEGORY))
        val hints = ContextCatalog.hints(input.source)
        val category = when (input.category) {
            "msg" -> MESSAGE
            "email" -> EMAIL
            "call", "missed_call", "voicemail" -> CALL
            "transport" -> MEDIA // Android uses this constant for playback controls.
            "workout" -> WORKOUT
            "navigation" -> NAVIGATION
            "event" -> CALENDAR
            "reminder" -> REMINDER
            else -> null
        }
        val style = when (input.signals.style) {
            ContextStyle.MESSAGING -> MESSAGE
            ContextStyle.CALL -> CALL
            ContextStyle.MEDIA -> MEDIA
            ContextStyle.NONE -> null
        }
        if (style != null && category != null && style != category) return conflict(setOf(ANDROID_STYLE, ANDROID_CATEGORY))
        when (val structured = style ?: category) {
            MESSAGE, CALL, MEDIA, EMAIL, CALENDAR, REMINDER -> {
                val state = when {
                    structured == MESSAGE && input.category != "email" -> MESSAGE_RECEIVED
                    structured == CALL && input.signals.call == ContextCallType.INCOMING && input.category in setOf("missed_call", "voicemail") ->
                        return conflict(setOf(ANDROID_CATEGORY, ANDROID_CALL_TYPE))
                    structured == CALL && input.signals.call == ContextCallType.INCOMING -> CALL_INCOMING
                    structured == CALL && input.signals.call == ContextCallType.ONGOING -> CALL_ONGOING
                    structured == CALL && input.category == "missed_call" -> CALL_MISSED
                    else -> null
                }
                val origins = buildSet {
                    if (style != null) add(ANDROID_STYLE)
                    if (category != null) add(ANDROID_CATEGORY)
                    if (state == CALL_INCOMING || state == CALL_ONGOING) add(ANDROID_CALL_TYPE)
                }
                if (!input.filters.allows(structured)) return ContextFinding.generic(FILTER_EXCLUDED, evidence = origins)
                return ContextFinding(structured, state, if (style != null) HIGH else MEDIUM,
                    if (style != null) ContextReason.ANDROID_STYLE else ContextReason.ANDROID_CATEGORY, origins)
            }
            else -> Unit
        }
        val states = input.lines.mapNotNull { line ->
            explicitStates[line.text.trim(' ', '¡', '!', '.').lowercase()]?.let { it to line.origin }
        }.groupBy({ it.first }, { it.second })
        if (states.size > 1) return conflict(states.values.flatten().toSet())
        val explicit = states.keys.singleOrNull()
        val workout = if (input.filters.allows(WORKOUT)) workout(input, explicit?.takeIf { it in workoutStates }, states.values.flatten().toSet(), hints) else null
        val sharing = AdditionalContextRules.blocksManeuver(input.lines)
        val allowsNavigation = input.filters.allows(NAVIGATION) || input.filters.allows(PUBLIC_TRANSPORT)
        val navigationEnd = input.lines.filter { it.text.trim(' ', '¡', '!', '.').lowercase() in navigationEnds }
        if (allowsNavigation && navigationEnd.isNotEmpty()) {
            val evidence = navigationEnd.map { it.origin }.toSet()
            if (explicit == ARRIVED) return conflict(evidence + states[ARRIVED].orEmpty())
            if (explicit == null) return ContextFinding.generic(NAVIGATION_ENDED, HIGH, evidence)
        }
        val navigation = if (!sharing && allowsNavigation && navigationEnd.isEmpty())
            navigation(input, explicit == ARRIVED, states[ARRIVED].orEmpty().toSet()) else null
        val timer = if (explicit in timerStates || ContextClock.TIMER in input.clocks || input.nativeCountdown && workout == null) {
            ContextFinding(TIMER, explicit?.takeIf { it in timerStates },
                if (explicit in timerStates || input.nativeCountdown) HIGH else MEDIUM,
                if (explicit in timerStates) LABELED_FIELDS else if (input.nativeCountdown) NATIVE_COUNTDOWN else PUBLISHED_COUNTDOWN,
                if (input.nativeCountdown) states.values.flatten().toSet() + ANDROID_COUNTDOWN else states.values.flatten().toSet())
        } else null
        // An explicit phase in this revision takes precedence over inferred text from a secondary view.
        // The selected mode must still be allowed, and conflicting explicit states were rejected above.
        val explicitPhase = when (explicit) {
            in workoutStates -> workout
            in timerStates -> timer
            ARRIVED -> navigation
            else -> null
        }
        if (explicitPhase != null && input.filters.allows(explicitPhase.category)) return explicitPhase
        if (workout?.reason == CONFLICT) return workout
        if (navigation?.reason == CONFLICT) return navigation
        // An actual labeled rest clock is stronger than a route description retained alongside it.
        if (workout?.category == WORKOUT_REST && ContextClock.REST in input.clocks &&
            input.category == "workout" && navigation?.state == NAVIGATING) return workout
        val heading = input.lines.firstOrNull { it.origin in headingOrigins && messageTitle.matches(it.text) }
        val call = input.lines.firstOrNull { it.origin in headingOrigins && incomingTitle.matches(it.text) }
        val candidates = (listOfNotNull(workout, navigation?.takeUnless { it.reason == MANEUVER_NEEDS_CONTEXT }, timer,
            heading?.let { ContextFinding(MESSAGE, MESSAGE_RECEIVED, MEDIUM, LABELED_FIELDS, setOf(it.origin)) }
                ?: filteredMessageHeading(input, hints),
            filteredCall(input, hints) ?: call?.let { ContextFinding(CALL, CALL_INCOMING, MEDIUM, LABELED_FIELDS, setOf(it.origin)) },
            filteredMedia(input)) + AdditionalContextRules.find(input))
        val allowed = candidates.filter { it.category == GENERIC || input.filters.allows(it.category) }
        // A package can keep the Android workout category while publishing another mode's current fields.
        val relevant = if (allowed.size > 1) allowed.filterNot {
            it.category == WORKOUT && it.reason == ContextReason.ANDROID_CATEGORY
        } else allowed
        val grouped = relevant.groupBy { it.category }
        return when (grouped.size) {
            0 -> when {
                candidates.isNotEmpty() -> ContextFinding.generic(FILTER_EXCLUDED, evidence = candidates.flatMap { it.evidence }.toSet())
                sharing -> ContextFinding.generic(LOCATION_SHARING, LOW)
                navigation != null && input.filters.allows(navigation.category) -> navigation
                else -> ContextFinding.generic(NO_EVIDENCE, if (input.lines.isEmpty()) UNKNOWN else LOW)
            }
            1 -> grouped.values.single().let { matches ->
                val best = matches.maxBy { it.confidence }
                if (matches.map { it.state }.filterNotNull().distinct().size > 1) conflict(matches.flatMap { it.evidence }.toSet())
                else best.copy(evidence = matches.flatMap { it.evidence }.toSet())
            }
            else -> conflict(relevant.flatMap { it.evidence }.toSet())
        }
    }

    private fun filteredCall(input: ContextRuleInput, hints: Set<ContextFilter>): ContextFinding? {
        if (!input.filters.allows(CALL)) return null
        val manual = ContextFilter.PHONE in input.filters
        val catalog = input.filters.isEmpty() && ContextFilter.PHONE in hints
        val calls = input.lines.mapNotNull { (origin, text) ->
            if (!manual && origin !in headingOrigins) return@mapNotNull null
            when {
                (manual || catalog) && incomingCall.matches(text) -> CALL_INCOMING to origin
                ongoingCall.matches(text) -> CALL_ONGOING to origin
                missedCall.matches(text) -> CALL_MISSED to origin
                else -> null
            }
        }
        if (calls.isEmpty()) return null
        val evidence = calls.map { it.second }.toSet()
        val states = calls.map { it.first }.distinct()
        return if (states.size > 1) conflict(evidence)
        else ContextFinding(CALL, states.single(), MEDIUM, if (manual) FILTER_MATCH else LABELED_FIELDS, evidence)
    }

    private fun filteredMedia(input: ContextRuleInput): ContextFinding? =
        input.lines.firstOrNull { ContextFilter.MEDIA in input.filters && playback.matches(it.text) }
            ?.let { ContextFinding(MEDIA, null, MEDIUM, FILTER_MATCH, setOf(it.origin)) }

    private fun filteredMessageHeading(input: ContextRuleInput, hints: Set<ContextFilter>): ContextFinding? {
        val manual = ContextFilter.MESSAGES in input.filters
        val catalog = input.filters.isEmpty() && ContextFilter.MESSAGES in hints
        if (!manual && !catalog) return null
        val heading = input.lines.firstOrNull { it.origin in headingOrigins && messageFromTitle.matches(it.text) } ?: return null
        return ContextFinding(MESSAGE, MESSAGE_RECEIVED, MEDIUM, if (manual) FILTER_MATCH else CATALOG_MATCH,
            if (manual) setOf(heading.origin) else setOf(heading.origin, ContextOrigin.APP_PACKAGE))
    }

    private fun workout(input: ContextRuleInput, explicit: ContextState?, stateEvidence: Set<ContextOrigin>,
        hints: Set<ContextFilter>): ContextFinding? {
        val fields = Fields()
        var strongExercise = false
        for ((index, entry) in input.lines.withIndex()) {
            val (origin, text) = entry
            val exerciseMatch = exercise.matchEntire(text)
            if (exerciseMatch != null) {
                fields.add(EXERCISE_FIELD, exerciseMatch.groupValues[1], origin)
                strongExercise = true
            }
            val seriesMatch = series.matchEntire(text)
            if (seriesMatch != null) {
                val (set, total, load, unit, repetitions) = seriesMatch.groupValues.drop(1)
                fields.add(SET, set, origin); fields.add(SET_TOTAL, total, origin)
                fields.add(WEIGHT, load.replace(',', '.'), origin); fields.add(WEIGHT_UNIT, unit.lowercase(), origin)
                fields.add(REPETITIONS, repetitions.replace('–', '-').replace(" ", ""), origin)
                // A decorated workout card can publish the exercise as the text immediately before the labeled set.
                if (input.category == "workout" && origin in viewOrigins) {
                    val previous = input.lines.getOrNull(index - 1)
                    if (previous?.origin == origin && previous.text.length in 3..120 && previous.text.any(Char::isLetter) &&
                        !invalidExercise.matches(previous.text) && !exercise.matches(previous.text) && !series.matches(previous.text)) {
                        fields.add(EXERCISE_FIELD, previous.text, origin)
                    }
                }
            }
            reps.matchEntire(text)?.let { fields.add(REPETITIONS, it.groupValues[1].replace('–', '-').replace(" ", ""), origin) }
            weight.matchEntire(text)?.let {
                fields.add(WEIGHT, it.groupValues[1].replace(',', '.'), origin)
                fields.add(WEIGHT_UNIT, it.groupValues[2].lowercase(), origin)
            }
        }
        val rest = ContextClock.REST in input.clocks
        val catalog = input.filters.isEmpty() && ContextFilter.FITNESS in hints && fields.contains(SET)
        val hinted = ContextFilter.FITNESS in input.filters && (fields.contains(SET) || rest)
        val recognized = input.category == "workout" || explicit != null || strongExercise ||
            fields.contains(SET) && (fields.contains(REPETITIONS) || fields.contains(WEIGHT)) || hinted || catalog
        if (!recognized) return null
        val evidence = buildSet {
            addAll(fields.origins()); addAll(stateEvidence)
            if (input.category == "workout") add(ANDROID_CATEGORY)
            if (catalog) add(ContextOrigin.APP_PACKAGE)
        }
        val data = fields.values()
        val index = data[SET]?.value?.toIntOrNull()
        val total = data[SET_TOTAL]?.value?.toIntOrNull()
        if (fields.conflicting || index != null && total != null && index > total) return conflict(evidence)
        val state = explicit ?: when {
            rest -> null
            strongExercise || data.containsKey(EXERCISE_FIELD) && data.containsKey(SET) -> ACTIVE_EXERCISE
            else -> null
        }
        return ContextFinding(if (rest || state in setOf(REST_ACTIVE, REST_ENDED, REST_CANCELLED)) WORKOUT_REST else WORKOUT,
            state, if (explicit != null || data.containsKey(EXERCISE_FIELD) && index != null) HIGH else MEDIUM,
            when {
                explicit != null -> EXPLICIT_STATE
                hinted && input.category != "workout" && !strongExercise && !fields.contains(REPETITIONS) && !fields.contains(WEIGHT) -> FILTER_MATCH
                catalog && input.category != "workout" && !strongExercise && !fields.contains(REPETITIONS) && !fields.contains(WEIGHT) -> CATALOG_MATCH
                fields.isEmpty() && !rest -> ContextReason.ANDROID_CATEGORY
                else -> LABELED_FIELDS
            }, evidence, data)
    }

    private fun navigation(input: ContextRuleInput, arrived: Boolean, stateEvidence: Set<ContextOrigin>): ContextFinding? {
        val fields = Fields()
        val states = mutableSetOf<ContextState>()
        var preciseInstruction: ContextLine? = null
        var forwardInstruction: ContextLine? = null
        val walkingInstructions = Fields()
        val standaloneDistances = linkedMapOf<String, Pair<String, ContextOrigin>>()
        for (candidate in input.lines) {
            val (origin, text) = candidate
            val normalized = text.replace('\u00a0', ' ').replace('\u202f', ' ')
            val prefix = distancePrefix.matchEntire(normalized)
            val maneuver = prefix?.groupValues?.get(2) ?: normalized
            val leadingDistance = prefix?.groupValues?.get(1).orEmpty()
            turn.matchEntire(maneuver)?.let {
                val direction = if (it.groupValues[1].equals("derecha", true) || it.groupValues[1].equals("right", true)) "right" else "left"
                fields.add(MANEUVER, "turn", origin); fields.add(DIRECTION, direction, origin)
                fields.add(DISTANCE, it.groupValues[2], origin)
                fields.add(DISTANCE, leadingDistance, origin)
                fields.add(NEXT_POINT, it.groupValues[3], origin)
                if (preciseInstruction == null) preciseInstruction = candidate
            }
            straight.matchEntire(maneuver)?.let {
                fields.add(MANEUVER, "straight", origin); fields.add(DISTANCE, it.groupValues[2], origin)
                fields.add(DISTANCE, leadingDistance, origin)
                if (preciseInstruction == null) preciseInstruction = candidate
            }
            uTurn.matchEntire(maneuver)?.let {
                fields.add(MANEUVER, "uturn", origin); fields.add(DISTANCE, it.groupValues[1], origin)
                fields.add(DISTANCE, leadingDistance, origin)
                if (preciseInstruction == null) preciseInstruction = candidate
            }
            exitRamp.matchEntire(maneuver)?.let {
                fields.add(MANEUVER, "exit", origin); fields.add(DIRECTION, it.groupValues[2].lowercase(), origin)
                fields.add(NEXT_POINT, it.groupValues[3], origin); fields.add(DISTANCE, leadingDistance, origin)
                if (preciseInstruction == null) preciseInstruction = candidate
            }
            roundabout.matchEntire(maneuver)?.let {
                fields.add(MANEUVER, "roundabout", origin); fields.add(NEXT_POINT, it.groupValues[1], origin)
                fields.add(DISTANCE, leadingDistance, origin)
                if (preciseInstruction == null) preciseInstruction = candidate
            }
            merge.matchEntire(maneuver)?.let {
                fields.add(MANEUVER, "merge", origin); fields.add(DIRECTION, it.groupValues[1].lowercase(), origin)
                fields.add(NEXT_POINT, it.groupValues[2], origin); fields.add(DISTANCE, leadingDistance, origin)
                if (preciseInstruction == null) preciseInstruction = candidate
            }
            walkingEn.matchEntire(maneuver)?.let {
                if (forwardInstruction == null) forwardInstruction = candidate
                walkingInstructions.add(NEXT_POINT, it.groupValues[1].ifEmpty { it.groupValues[2] }.trimEnd('.', '!'), origin)
                walkingInstructions.add(DISTANCE, it.groupValues[3], origin)
                walkingInstructions.add(DISTANCE, leadingDistance, origin)
            }
            walking.matchEntire(maneuver)?.let {
                if (forwardInstruction == null) forwardInstruction = candidate
                walkingInstructions.add(NEXT_POINT, it.groupValues[1].trimEnd('.', '!'), origin)
                walkingInstructions.add(DISTANCE, leadingDistance, origin)
            }
            bareDistance.matchEntire(normalized)?.groupValues?.get(1)?.let {
                standaloneDistances.putIfAbsent(distanceKey(it), it to origin)
            }
            distance.matchEntire(normalized)?.let { fields.add(DISTANCE, it.groupValues[1], origin) }
            destination.matchEntire(text)?.let { fields.add(DESTINATION, it.groupValues[1], origin) }
            line.matchEntire(text)?.let { fields.add(LINE, it.groupValues[1], origin) }
            stop.matchEntire(text)?.let { fields.add(STOP, it.groupValues[1], origin) }
            transportMode.matchEntire(text)?.let { fields.add(TRANSPORT_MODE, mode(it.groupValues[1]), origin) }
            board.matchEntire(text)?.let {
                fields.add(TRANSPORT_MODE, mode(it.groupValues[1]), origin); fields.add(LINE, it.groupValues[2], origin)
                fields.add(STOP, it.groupValues[3], origin); fields.add(INSTRUCTION, text, origin); states.add(BOARDING)
            }
            alight.matchEntire(text)?.let {
                fields.add(STOP, it.groupValues[1], origin); fields.add(INSTRUCTION, text, origin); states.add(ALIGHTING)
            }
        }
        val publishedCategory = input.category == "navigation"
        val preferred = ContextFilter.NAVIGATION in input.filters
        val transit = fields.contains(LINE) && (fields.contains(STOP) || fields.contains(TRANSPORT_MODE)) ||
            ALIGHTING in states && (fields.contains(TRANSPORT_MODE) || publishedCategory ||
                preferred || ContextFilter.TRANSIT in input.filters)
        val standaloneDistance = standaloneDistances.values.singleOrNull()
        preciseInstruction?.let { fields.add(INSTRUCTION, it.text, it.origin) }
        val forward = forwardInstruction
        if (!transit && !arrived && preciseInstruction == null && forward != null) {
            if (walkingInstructions.conflicting) return conflict(walkingInstructions.origins())
            fields.add(MANEUVER, "walk", forward.origin)
            fields.add(INSTRUCTION, forward.text, forward.origin)
            walkingInstructions.values().forEach { (field, value) -> value.origins.forEach { fields.add(field, value.value, it) } }
        }
        if (!transit && fields.contains(MANEUVER) && !fields.contains(DISTANCE) && standaloneDistance != null) {
            fields.add(DISTANCE, standaloneDistance.first, standaloneDistance.second)
        }
        val evidence = fields.origins() + stateEvidence + if (publishedCategory) setOf(ANDROID_CATEGORY) else emptySet()
        if (fields.conflicting || states.size > 1) return conflict(evidence)
        if (arrived) return ContextFinding(NAVIGATION, ARRIVED, HIGH, EXPLICIT_STATE,
            evidence, fields.values().filterKeys { it == DESTINATION })
        if (transit) return ContextFinding(PUBLIC_TRANSPORT, states.singleOrNull(), HIGH, LABELED_FIELDS, evidence, fields.values())
        val instruction = fields.contains(MANEUVER)
        val directed = instruction && fields.contains(DISTANCE)
        if (!arrived && !publishedCategory && !directed) {
            if (!instruction) return null
            if (!preferred) return ContextFinding.generic(MANEUVER_NEEDS_CONTEXT, LOW, evidence)
        }
        val data = fields.values().filterKeys { it !in setOf(STOP, LINE, TRANSPORT_MODE) && (it != INSTRUCTION || instruction) }
        return ContextFinding(NAVIGATION, if (arrived) ARRIVED else if (instruction) NAVIGATING else null,
            if (arrived || directed && publishedCategory) HIGH else MEDIUM,
            when {
                !instruction && !arrived -> NAVIGATION_WITHOUT_MANEUVER
                !arrived && !directed && !publishedCategory -> FILTER_MATCH
                else -> LABELED_FIELDS
            }, evidence, data)
    }

    private fun mode(value: String) = when (value.lowercase()) {
        "autobús", "autobus", "bus" -> "bus"
        "tren", "train" -> "train"
        "tranvía", "tranvia", "tram" -> "tram"
        else -> "subway"
    }

    private fun conflict(origins: Set<ContextOrigin>) = ContextFinding.generic(CONFLICT, LOW, origins)
    private val EXERCISE_FIELD = ContextField.EXERCISE

    // Metric keys are exactly the 0.9.4 ones. Imperial keys also drop US thousands separators and merge unit spellings,
    // so "0.5 mi" and "0.5 miles" (title and text of one notification) are the same distance, not a conflict.
    private val imperialUnit = Regex("(?:miles?|mi|feet|foot|ft|yards?|yd)$")
    private fun distanceKey(value: String): String {
        val key = value.replace(" ", "").lowercase()
        if (!imperialUnit.containsMatchIn(key)) return key.replace(',', '.')
        return key.replace(Regex("(?<=\\d),(?=\\d{3}(?!\\d))"), "").replace(',', '.')
            .replace(Regex("miles?$"), "mi").replace(Regex("(?:feet|foot)$"), "ft").replace(Regex("yards?$"), "yd")
    }

    private class Fields {
        private val values = linkedMapOf<ContextField, ContextDatum>()
        var conflicting = false
            private set
        fun contains(field: ContextField) = field in values
        fun isEmpty() = values.isEmpty()
        fun values(): Map<ContextField, ContextDatum> = values.toMap()
        fun origins() = values.values.flatMap { it.origins }.toSet()
        fun add(field: ContextField, value: String, origin: ContextOrigin) {
            val clean = value.trim()
            if (clean.isEmpty()) return
            val previous = values[field]
            if (previous == null) values[field] = ContextDatum(clean, setOf(origin))
            else {
                val matches = if (field == DISTANCE) distanceKey(previous.value) == distanceKey(clean)
                    else previous.value.equals(clean, ignoreCase = true)
                if (!matches) conflicting = true
                values[field] = previous.copy(origins = previous.origins + origin)
            }
        }
    }
}
