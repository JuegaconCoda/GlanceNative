// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.rules

import com.glancenative.advanced.AdvancedText
import com.glancenative.content.AppContentPolicy
import com.glancenative.content.ContentField
import com.glancenative.content.ContentInput
import com.glancenative.content.ContentLevel
import com.glancenative.content.ContentTimes
import com.glancenative.content.LocalContentSession
import com.glancenative.context.ContextCategory
import com.glancenative.context.ContextConfidence
import com.glancenative.context.ContextField
import com.glancenative.context.ContextFilter
import com.glancenative.context.ContextFinding
import com.glancenative.context.ContextLine
import com.glancenative.context.ContextOrigin
import com.glancenative.context.ContextReason
import com.glancenative.context.ContextRuleInput
import com.glancenative.context.ContextRules
import com.glancenative.context.ContextSignals
import com.glancenative.context.HudTemplate
import com.glancenative.context.hudTemplate
import com.glancenative.durable.projectDurableSnapshot
import com.glancenative.presentation.HudCategory
import com.glancenative.presentation.HudLayout
import com.glancenative.presentation.HudLibrary
import com.glancenative.presentation.SavedLayout
import com.glancenative.presentation.effectiveLayout
import org.junit.Assert.*
import org.junit.Test

/** 19B.1B mandatory tests 1-33 and scenarios A-E, with synthetic text only. Numbers follow the phase specification. */
class FilterRulesTest {
    private val citymapper = "org.example.citymapper"
    private val chat = "org.example.chat"
    private val day = 86_400_000L
    private var ids = 0
    private fun id() = "00000000-0000-4000-8000-%012d".format(++ids)
    private fun rule(vararg terms: String, mode: MatchMode = MatchMode.CONTAINS, target: RuleTarget = RuleTarget(ContextCategory.PUBLIC_TRANSPORT, TransitMode.BUS),
        apps: Set<String> = emptySet(), enabled: Boolean = true, created: Long = 0, version: Int = 1) =
        FilterRule(id(), "", terms.toList(), mode, target, apps, enabled, version, created, created)
    private fun input(vararg text: String, source: String = citymapper, filters: Set<ContextFilter> = emptySet(), rulesOnly: Boolean = false) =
        ContextRuleInput(null, ContextSignals(), text.mapIndexed { i, t -> ContextLine(if (i == 0) ContextOrigin.TITLE else ContextOrigin.TEXT, t) },
            emptySet(), false, filters, source, rulesOnly)
    private fun resolve(library: FilterLibrary, input: ContextRuleInput) = FilterRuleEngine.resolve(library, input, ContextRules::classify)
    private fun lines(vararg text: String) = text.map { ContextLine(ContextOrigin.TEXT, it) }

    // 1-4: creation, editing, deletion, enable/disable (the library and its codec are the stored form).
    @Test fun `01-04 rules are created, edited, deleted and switched off`() {
        val created = rule("esperando línea")
        var library = FilterLibrary(listOf(created)).also { it.validate() }
        assertEquals(ContextCategory.PUBLIC_TRANSPORT, resolve(library, input("Esperando línea 45")).category)
        val edited = created.copy(terms = listOf("esperando el bus"), version = 2)
        library = library.copy(rules = listOf(edited)).also { it.validate() }
        assertEquals(ContextCategory.GENERIC, resolve(library, input("Esperando línea 45")).category)
        assertEquals(ContextCategory.PUBLIC_TRANSPORT, resolve(library, input("Esperando el bus 45")).category)
        library = library.copy(rules = listOf(edited.copy(enabled = false)))
        assertEquals(ContextCategory.GENERIC, resolve(library, input("Esperando el bus 45")).category)
        assertFalse(library.covers(citymapper))
        library = library.copy(rules = emptyList())
        assertEquals(ContextCategory.GENERIC, resolve(library, input("Esperando el bus 45")).category)
    }

    @Test fun `05-09 match modes`() {
        val word = rule("reparto")
        val phrase = rule("en reparto")
        val any = rule("en reparto", "entrega prevista", mode = MatchMode.ANY)
        val all = rule("paquete", "entregado", mode = MatchMode.ALL)
        val exact = rule("Paquete entregado", mode = MatchMode.EXACT)
        assertTrue(FilterRuleEngine.matches(word, lines("Tu pedido está en reparto")).isNotEmpty())
        assertTrue(FilterRuleEngine.matches(phrase, lines("Tu pedido está en reparto")).isNotEmpty())
        assertTrue(FilterRuleEngine.matches(phrase, lines("Tu pedido está en el reparto")).isEmpty())
        assertTrue(FilterRuleEngine.matches(any, lines("Entrega prevista: mañana")).isNotEmpty())
        assertTrue(FilterRuleEngine.matches(any, lines("Pedido confirmado")).isEmpty())
        assertTrue(FilterRuleEngine.matches(all, listOf(ContextLine(ContextOrigin.TITLE, "Tu paquete"), ContextLine(ContextOrigin.TEXT, "ha sido entregado"))).isNotEmpty())
        assertTrue(FilterRuleEngine.matches(all, lines("Tu paquete sale hoy")).isEmpty())
        assertTrue(FilterRuleEngine.matches(exact, lines("paquete  ENTREGADO ")).isNotEmpty())
        assertTrue(FilterRuleEngine.matches(exact, lines("Tu paquete entregado")).isEmpty())
    }

    @Test fun `10-11 Unicode, accents, case and spacing are normalised without translating`() {
        val r = rule("esperando línea")
        for (text in listOf("ESPERANDO LINEA 45", "esperando   línea 45", "Esperando línea 45", "esperando ｌínea 45"))
            assertTrue(text, FilterRuleEngine.matches(r, lines(text)).isNotEmpty())
        assertTrue(FilterRuleEngine.matches(r, lines("waiting for line 45")).isEmpty())
        assertTrue("Punctuation still matters", FilterRuleEngine.matches(rule("línea-45"), lines("línea 45")).isEmpty())
        assertEquals("esperando linea", normalizeText("  Esperando   LÍNEA "))
    }

    @Test fun `12 app scope uses real package names`() {
        val scoped = rule("esperando línea", apps = setOf(citymapper))
        val library = FilterLibrary(listOf(scoped))
        assertEquals(ContextCategory.PUBLIC_TRANSPORT, resolve(library, input("Esperando línea 45")).category)
        assertEquals(ContextCategory.GENERIC, resolve(library, input("Esperando línea 45", source = chat)).category)
        assertTrue(library.covers(citymapper)); assertFalse(library.covers(chat))
        assertThrows(IllegalArgumentException::class.java) { FilterLibrary(listOf(rule("x", apps = setOf("Citymapper")))).validate() }
    }

    @Test fun `13-14 deterministic priority and conflicts`() {
        val older = rule("contenedor listo", target = RuleTarget(ContextCategory.PARCEL), created = 1)
        val newer = rule("contenedor listo", target = RuleTarget(ContextCategory.EMAIL), created = 2)
        val exact = rule("El contenedor listo para recoger", mode = MatchMode.EXACT, target = RuleTarget(ContextCategory.HOME), created = 3)
        val scoped = rule("contenedor", target = RuleTarget(ContextCategory.RIDE), apps = setOf(citymapper), created = 4)
        val text = input("El contenedor listo para recoger")
        assertEquals(ContextCategory.PARCEL, resolve(FilterLibrary(listOf(newer, older)), text).category)
        assertEquals(ContextCategory.HOME, resolve(FilterLibrary(listOf(newer, older, exact)), text).category)
        val all = FilterLibrary(listOf(newer, older, exact, scoped))
        assertEquals("A rule for this app wins", ContextCategory.RIDE, resolve(all, text).category)
        val trial = RuleTrials.run(all, "El contenedor listo para recoger", "", citymapper, ContentLevel.ALL_STANDARD_CONTENT, emptySet(), ContextRules::classify)
        assertEquals(scoped.id, trial.applied?.rule?.id)
        assertEquals(setOf(older.id, newer.id, exact.id), trial.conflicts.map { it.rule.id }.toSet())
        // The order never depends on the list order.
        assertEquals(resolve(all, text), resolve(all.copy(rules = all.rules.reversed()), text))
    }

    @Test fun `15 without a match the fallback is Notificaciones`() {
        val finding = resolve(FilterLibrary(listOf(rule("esperando línea"))), input("Hola"))
        assertEquals(ContextCategory.GENERIC, finding.category)
        assertNull(finding.rule)
        assertEquals(ContextCategory.GENERIC, resolve(FilterLibrary(listOf(rule("hola", target = RuleTarget(ContextCategory.GENERIC)))), input("Hola")).category)
    }

    @Test fun `16-17 A Citymapper esperando linea becomes Transporte Autobus without invented data`() {
        val library = FilterLibrary(listOf(rule("esperando línea", apps = setOf(citymapper))))
        val finding = resolve(library, input("Esperando línea 45"))
        assertEquals(ContextCategory.PUBLIC_TRANSPORT, finding.category)
        assertEquals(ContextReason.USER_RULE, finding.reason)
        assertTrue("No line, stop or time is invented", finding.fields.isEmpty())
        assertNull("Without a line or stop the G2 use the basic card with the bus icon", finding.hudTemplate())
        // When the text really has the fields, the built-in extractor provides them and the rule only adds the mode.
        val rich = resolve(library, input("Esperando línea", "Línea 45", "Parada: Plaza Mayor"))
        assertEquals(ContextCategory.PUBLIC_TRANSPORT, rich.category)
        assertEquals("45", rich.fields[ContextField.LINE]?.value)
        assertEquals("bus", rich.fields[ContextField.TRANSPORT_MODE]?.value)
        assertEquals(HudTemplate.TRANSIT, rich.hudTemplate())
    }

    @Test fun `18 specialised classifiers keep priority over general rules`() {
        val greedy = rule("gira", target = RuleTarget(ContextCategory.PARCEL))
        val navigation = input("Gira a la derecha", "150 m", filters = setOf(ContextFilter.NAVIGATION))
        val builtIn = ContextRules.classify(navigation)
        assertEquals(ContextCategory.NAVIGATION, builtIn.category)
        assertEquals(builtIn, resolve(FilterLibrary(listOf(greedy)), navigation))
        // A general rule cannot enter an app whose filters exclude its target.
        assertNotEquals(ContextCategory.PARCEL, resolve(FilterLibrary(listOf(rule("hola", target = RuleTarget(ContextCategory.PARCEL)))),
            input("hola", filters = setOf(ContextFilter.MESSAGES))).category)
        // An app rule replaces the built-in category only when the user wrote it for that app.
        val scoped = rule("gira", target = RuleTarget(ContextCategory.PARCEL), apps = setOf(citymapper))
        assertEquals(ContextCategory.PARCEL, resolve(FilterLibrary(listOf(scoped)), navigation).category)
    }

    @Test fun `heading categories are generic, so a general rule for a custom filter wins over them`() {
        val parcel = ContextRules.classify(input("Tu paquete está en reparto", source = chat))
        val custom = CustomFilter(id(), "Mis paquetes", "parcel")
        val library = FilterLibrary(listOf(rule("en reparto", target = RuleTarget(custom = custom.id))), listOf(custom))
        assertNull(parcel.hudTemplate())
        assertEquals(ContextCategory.CUSTOM, resolve(library, input("Tu paquete está en reparto", source = chat)).category)
    }

    @Test fun `19-20 C custom filter Mis paquetes with its icon`() {
        val filter = CustomFilter(id(), "Mis paquetes", "parcel")
        val r = rule("en reparto", target = RuleTarget(custom = filter.id))
        val library = FilterLibrary(listOf(r), listOf(filter)).also { it.validate() }
        val finding = resolve(library, input("Tu paquete está en reparto", source = chat))
        assertEquals(ContextCategory.CUSTOM, finding.category)
        assertEquals(filter.id, finding.rule?.target?.custom)
        assertTrue(finding.fields.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { library.copy(filters = listOf(filter.copy(icon = "rocket"))).validate() }
        assertFalse("A disabled filter does not match", library.copy(filters = listOf(filter.copy(enabled = false))).covers(chat))
    }

    @Test fun `21-23 custom filters use Notificaciones, which inherits General or uses its own template`() {
        val master = HudLayout(x = 100)
        val inherited = HudLibrary(master = master)
        assertEquals(master, inherited.effectiveLayout(HudCategory.GENERIC))
        val own = SavedLayout(HudLibrary.newId(), "Propia", HudCategory.GENERIC, HudLayout(x = 120))
        val independent = inherited.copy(templates = listOf(own), applied = mapOf(HudCategory.GENERIC to own.id))
        assertEquals(own.layout, independent.effectiveLayout(HudCategory.GENERIC))
        assertEquals("Other categories keep General", master, independent.effectiveLayout(HudCategory.TRANSIT))
        val finding = ContextFinding(ContextCategory.CUSTOM, null, ContextConfidence.MEDIUM, ContextReason.USER_RULE)
        assertNull("A custom filter has no specialised template: basic card → Notificaciones", finding.hudTemplate())
    }

    @Test fun `24-25 E persistence survives an update and orphan rules are kept`() {
        val filter = CustomFilter(id(), "Mis | paquetes, 100%", "parcel", created = 5, updated = 6)
        val rules = listOf(rule("en reparto", "entrega | prevista", mode = MatchMode.ANY, target = RuleTarget(custom = filter.id), apps = setOf(chat, citymapper)),
            rule("esperando línea"), rule("x", target = RuleTarget(custom = id())))
        val library = FilterLibrary(rules, listOf(filter))
        val text = FilterCodec.encode(library)
        assertTrue(text.startsWith("GN-FILTERS-1\n"))
        val restored = FilterCodec.decode(text)
        assertEquals(library, restored)
        assertEquals("Decoding is idempotent", text, FilterCodec.encode(restored))
        val orphan = restored.rules.last()
        assertTrue(restored.incompatible(orphan)); assertFalse(restored.active(orphan))
        assertEquals(RuleStatus.INCOMPATIBLE, RuleReview.status(restored, orphan, null))
        assertThrows(IllegalArgumentException::class.java) { FilterCodec.decode("GN-FILTERS-0\n") }
        assertThrows(IllegalArgumentException::class.java) { FilterCodec.decode("GN-FILTERS-1\nZ|1\n") }
    }

    @Test fun `26 privacy L0 to L4 at the session level`() {
        val r = rule("esperando línea")
        for (level in ContentLevel.entries) {
            if (level == ContentLevel.DISABLED) continue // L0 has no transmitting policy: nothing is ever read
            val session = LocalContentSession(mapOf(citymapper to AppContentPolicy(level, level != ContentLevel.DISABLED)), true, { 0L }, { 0L },
                habitual = true, rules = { FilterLibrary(listOf(r)) })
            session.receive(citymapper, false, true, { "k" }, { object : ContentInput {
                override fun contains(field: ContentField) = (field == ContentField.TITLE || field == ContentField.TEXT).also { check(level.permits(field)) }
                override fun read(field: ContentField): String { check(level.permits(field)); return if (field == ContentField.TITLE) "Citymapper" else "Esperando línea 45" }
                override fun times() = ContentTimes()
                override fun category(): String? = null
                override fun advanced() = AdvancedText(emptyList())
            } })
            val finding = session.contextDiagnostics().firstOrNull()?.observation?.finding
            val expected = if (level >= ContentLevel.TITLE_AND_TEXT) ContextCategory.PUBLIC_TRANSPORT else ContextCategory.GENERIC
            assertEquals(level.name, expected, finding?.category ?: ContextCategory.GENERIC)
            if (level < ContentLevel.TITLE_AND_TEXT) assertEquals(level.name, null, finding?.rule)
        }
        for (level in listOf(ContentLevel.DISABLED, ContentLevel.NOTICE_ONLY, ContentLevel.TITLE_ONLY))
            assertNotNull(RuleTrials.run(FilterLibrary(listOf(r)), "", "Esperando línea 45", citymapper, level, emptySet(), ContextRules::classify).blocked)
    }

    @Test fun `27-30 D local statistics, confirmation, correction and snooze`() {
        val r = rule("esperando línea", created = 0)
        val library = FilterLibrary(listOf(r))
        var stats: RuleStats? = null
        repeat(4) { stats = RuleReview.record(stats, RuleMatch(r.id, 1, r.target), 1) }
        assertEquals(RuleStatus.OBSERVING, RuleReview.status(library, r, stats))
        assertNull("Fewer than 5 matches", RuleReview.due(library, mapOf(r.id to stats!!), 3 * day))
        stats = RuleReview.record(stats, RuleMatch(r.id, 1, r.target), 2)
        assertNull("Less than 48 h", RuleReview.due(library, mapOf(r.id to stats!!), RuleReview.MIN_AGE_MS - 1))
        assertEquals(r, RuleReview.due(library, mapOf(r.id to stats!!), 3 * day))
        val text = FilterCodec.encodeStats(listOf(stats!!))
        assertFalse("Statistics hold no text", text.contains("esperando", ignoreCase = true))
        assertEquals(listOf("GN-RULE-STATS-1", "${r.id}|1|5|2|0|0|0"), text.trim().lines())
        val later = RuleReview.later(stats!!, 3 * day)
        assertNull(RuleReview.due(library, mapOf(r.id to later), 3 * day + RuleReview.SNOOZE_MS - 1))
        assertEquals(r, RuleReview.due(library, mapOf(r.id to later), 3 * day + RuleReview.SNOOZE_MS))
        val confirmed = RuleReview.confirm(stats!!)
        assertEquals(RuleStatus.VALIDATED, RuleReview.status(library, r, confirmed))
        assertNull("Never asked again for the same version", RuleReview.due(library, mapOf(r.id to confirmed), 100 * day))
        val reset = RuleReview.resetAnswer(confirmed)
        assertEquals("The answer is reversible", RuleStatus.OBSERVING, RuleReview.status(library, r, reset))
        assertEquals(stats!!.matches, reset.matches)
        assertEquals(r, RuleReview.due(library, mapOf(r.id to reset), 100 * day))
        val adjust = RuleReview.needsAdjustment(stats!!)
        assertEquals(RuleStatus.NEEDS_ADJUSTMENT, RuleReview.status(library, r, adjust))
        // The corrected rule is a new version: statistics restart and it can be reviewed again later.
        val corrected = library.copy(rules = listOf(r.copy(terms = listOf("esperando el"), version = 2, updated = 4 * day)))
        assertEquals(emptyMap<String, RuleStats>(), RuleReview.retain(corrected, mapOf(r.id to adjust)))
        assertEquals(RuleStatus.NEW, RuleReview.status(corrected, corrected.rules[0], adjust))
        assertEquals(RuleReview.MAX_COUNT, (1..RuleReview.MAX_COUNT + 5).fold<Int, RuleStats?>(null) { s, _ -> RuleReview.record(s, RuleMatch(r.id, 1, r.target), 1) }!!.matches)
    }

    @Test fun `27 the session counts each notice once`() {
        val r = rule("esperando línea")
        val counted = mutableListOf<RuleMatch>()
        val session = LocalContentSession(mapOf(citymapper to AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true)), true, { 0L }, { 0L },
            habitual = true, rules = { FilterLibrary(listOf(r)) }, ruleMatched = { counted += it })
        fun post(text: String, key: String) = session.receive(citymapper, false, true, { key }, { object : ContentInput {
            override fun contains(field: ContentField) = field == ContentField.TEXT
            override fun read(field: ContentField) = text
            override fun times() = ContentTimes()
            override fun category(): String? = null
            override fun advanced() = AdvancedText(emptyList())
        } }, postedAt = { counted.size.toLong() + 1 })
        post("Esperando línea 45", "a"); post("Esperando línea 45 · 2 min", "a"); post("Esperando línea 7", "b")
        session.rulesChanged()
        assertEquals(listOf(r.id, r.id), counted.map { it.ruleId })
    }

    @Test fun `31 expensive or oversized rules are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { FilterLibrary(listOf(rule("a".repeat(61)))).validate() }
        assertThrows(IllegalArgumentException::class.java) { FilterLibrary(listOf(rule(*Array(9) { "t$it" }, mode = MatchMode.ANY))).validate() }
        assertThrows(IllegalArgumentException::class.java) { FilterLibrary(listOf(rule("a", "b"))).validate() }
        assertThrows(IllegalArgumentException::class.java) { FilterLibrary(listOf(rule("   "))).validate() }
        assertThrows(IllegalArgumentException::class.java) { FilterLibrary(List(65) { rule("t$it") }).validate() }
        assertThrows(IllegalArgumentException::class.java) { FilterLibrary(filters = List(17) { CustomFilter(id(), "F$it") }).validate() }
        // Regular-expression syntax is plain text, so there is no backtracking to exploit.
        val literal = rule("(a+)+$")
        val worst = lines(*Array(24) { "a".repeat(192) })
        val start = System.nanoTime()
        repeat(200) { FilterRuleEngine.matches(literal, worst) }
        assertTrue(FilterRuleEngine.matches(literal, worst).isEmpty())
        assertTrue("Bounded plain search", System.nanoTime() - start < 2_000_000_000L)
        assertTrue(FilterRuleEngine.matches(literal, lines("x (a+)+$")).isNotEmpty())
    }

    @Test fun `32 the snapshot carries the filter icon and no rule data`() {
        val filter = CustomFilter(id(), "Mis paquetes", "parcel")
        val r = rule("en reparto", target = RuleTarget(custom = filter.id))
        val session = LocalContentSession(mapOf(chat to AppContentPolicy(ContentLevel.TITLE_AND_TEXT, true)), true, { 0L }, { 0L },
            habitual = true, rules = { FilterLibrary(listOf(r), listOf(filter)) })
        session.receive(chat, false, true, { "p" }, { object : ContentInput {
            override fun contains(field: ContentField) = field == ContentField.TEXT
            override fun read(field: ContentField) = "Tu paquete está en reparto"
            override fun times() = ContentTimes()
            override fun category(): String? = null
            override fun advanced() = AdvancedText(emptyList())
        } })
        val body = projectDurableSnapshot(session, "a".repeat(32), 0, false, 12)!!.body
        assertTrue(body.contains("\"icon\":\"parcel\""))
        assertFalse(body.contains("Mis paquetes")); assertFalse(body.contains(filter.id)); assertFalse(body.contains(r.id))
        assertFalse(body.contains("\"template\""))
    }

    @Test fun `B WhatsApp message with a rule limited to Citymapper is not a bus`() {
        val scoped = FilterLibrary(listOf(rule("esperando la línea", apps = setOf(citymapper))))
        assertEquals(ContextCategory.GENERIC, resolve(scoped, input("Estoy esperando la línea 45", source = chat)).category)
        val global = FilterLibrary(listOf(rule("esperando la línea")))
        val trial = RuleTrials.run(global, "Ana", "Estoy esperando la línea 45", chat, ContentLevel.ALL_STANDARD_CONTENT,
            setOf(ContextFilter.MESSAGES), ContextRules::classify)
        assertTrue("Global rules respect the filters chosen for the app", trial.candidates.isEmpty())
        assertNotEquals(ContextCategory.PUBLIC_TRANSPORT, trial.finding?.category)
    }
}
