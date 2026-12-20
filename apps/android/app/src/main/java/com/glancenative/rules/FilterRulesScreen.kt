// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.rules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.glancenative.InlineNote
import com.glancenative.Segmented
import com.glancenative.SelectorRow
import com.glancenative.SettingToggle
import com.glancenative.StatusChip
import com.glancenative.Tone
import com.glancenative.Visual
import com.glancenative.content.AppContentPolicy
import com.glancenative.content.AppPolicies
import com.glancenative.content.ContentLevel
import com.glancenative.content.verifiedAppLabel
import com.glancenative.context.ContextCategory
import com.glancenative.context.ContextFilter
import com.glancenative.context.ContextReason
import com.glancenative.context.ContextRules
import com.glancenative.context.hudTemplate
import com.glancenative.context.ui
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.res.stringResource
import com.glancenative.R
import androidx.annotation.StringRes
import androidx.compose.ui.res.pluralStringResource

/** Built-in filters shown first (the owner's list); the rest stay one tap away. */
private val mainTargets = listOf(ContextCategory.PUBLIC_TRANSPORT, ContextCategory.NAVIGATION, ContextCategory.WORKOUT,
    ContextCategory.WORKOUT_REST, ContextCategory.TIMER, ContextCategory.MESSAGE, ContextCategory.CALL, ContextCategory.MEDIA,
    ContextCategory.GENERIC)
private val levelNames = listOf(R.string.level_0, R.string.level_1, R.string.level_2, R.string.level_3, R.string.level_4)

internal fun glyphDrawable(icon: String) = (ContextFilter.entries.firstOrNull { it.icon == icon } ?: ContextFilter.GENERAL).ui.icon
/** Spoken name of a glyph; a glyph without a name is read as its code. */
@Composable
internal fun glyphName(icon: String): String = when (icon) {
    "notice" -> R.string.glyph_notice; "stop" -> R.string.glyph_stop; "weight" -> R.string.glyph_weight; "call" -> R.string.glyph_call; "message" -> R.string.glyph_message; "timer" -> R.string.glyph_timer
    "media" -> R.string.glyph_media; "bank" -> R.string.glyph_bank; "calendar" -> R.string.glyph_calendar; "tasks" -> R.string.glyph_tasks; "bus" -> R.string.glyph_bus; "car" -> R.string.glyph_car
    "home" -> R.string.glyph_home; "parcel" -> R.string.glyph_parcel; "weather" -> R.string.glyph_weather; "download" -> R.string.glyph_download; "transfer" -> R.string.glyph_transfer
    "shield" -> R.string.glyph_shield; "email" -> R.string.glyph_email; "sports" -> R.string.glyph_sports; else -> null
}?.let { stringResource(it) } ?: icon
private fun ContextCategory.glyph() = filter()?.icon ?: "notice"
@StringRes private fun ContextCategory.behaviour(): Int = when (this) {
    ContextCategory.PUBLIC_TRANSPORT -> R.string.rules_behaviour_transit
    ContextCategory.NAVIGATION -> R.string.rules_behaviour_navigation
    ContextCategory.WORKOUT -> R.string.rules_behaviour_workout
    ContextCategory.WORKOUT_REST, ContextCategory.TIMER -> R.string.rules_behaviour_timer
    ContextCategory.MESSAGE, ContextCategory.CALL, ContextCategory.MEDIA -> R.string.rules_behaviour_own
    ContextCategory.GENERIC -> R.string.rules_behaviour_generic
    else -> R.string.rules_behaviour_card
}
@Composable
private fun RuleTarget.label(library: FilterLibrary): String = when {
    custom != null -> library.filter(custom)?.name ?: stringResource(R.string.rules_filter_deleted)
    else -> stringResource(category!!.ruleLabel()) + (transit?.let { " → ${stringResource(it.label)}" } ?: "")
}
@Composable
private fun FilterRule.summary(labels: Map<String, String>) = buildString {
    append(when (mode) { MatchMode.CONTAINS -> stringResource(R.string.rules_sum_contains); MatchMode.EXACT -> stringResource(R.string.rules_sum_exact); MatchMode.ANY -> stringResource(R.string.rules_sum_any); MatchMode.ALL -> stringResource(R.string.rules_sum_all) })
    append(' '); append(terms.joinToString(", ") { "«$it»" })
    append(" · "); append(if (apps.isEmpty()) stringResource(R.string.rules_all_apps) else apps.joinToString(", ") { labels[it] ?: it })
}

private sealed interface Page {
    data object Home : Page
    data class Builtin(val category: ContextCategory) : Page
    data class Rule(val id: String?, val target: RuleTarget?, val correction: Boolean = false) : Page
    data class Filter(val id: String?) : Page
    data object Trial : Page
}

/** 19B.1B «Reglas de filtros»: built-in filters with extra rules, the user's own filters, testing and review. */
@Composable
internal fun FilterRulesScreen(close: () -> Unit, openIconEditor: (String) -> Unit, startRule: String? = null) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { UserFilters.load(context) } }
    val snapshot by UserFilters.snapshot.collectAsState()
    val policies by AppPolicies.state.collectAsState()
    val labels by produceState(emptyMap<String, String>(), policies.keys) {
        value = withContext(Dispatchers.IO) { policies.keys.associateWith { runCatching { context.verifiedAppLabel(it) }.getOrNull() ?: it } }
    }
    var stack by remember { mutableStateOf(listOfNotNull<Page>(Page.Home, startRule?.let { Page.Rule(it, null) })) }
    // 19E.2: the confirmation is a resource id (0 = none), resolved where it is shown.
    var feedback by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    val page = stack.last()
    fun open(next: Page) { feedback = 0; stack = stack + next }
    fun back() { feedback = 0; if (stack.size > 1) stack = stack.dropLast(1) else close() }
    fun save(next: FilterLibrary, @StringRes message: Int, after: () -> Unit = {}) {
        if (saving) return
        saving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { UserFilters.save(next) }.getOrDefault(false) }
            saving = false
            if (ok) after()
            // After [after], which may leave the page: the confirmation stays visible where the user lands.
            feedback = if (ok) message else R.string.rules_save_failed
        }
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler(enabled = true) { back() }
        Surface(Modifier.fillMaxSize(), color = Visual.background) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val title = when (page) {
                        Page.Home -> stringResource(R.string.rules_title); is Page.Builtin -> stringResource(page.category.ruleLabel())
                        is Page.Rule -> if (page.correction) stringResource(R.string.rules_fix_title) else if (page.id == null) stringResource(R.string.rules_new_rule) else stringResource(R.string.rules_edit_rule)
                        is Page.Filter -> if (page.id == null) stringResource(R.string.rules_new_filter) else stringResource(R.string.rules_edit_filter)
                        Page.Trial -> stringResource(R.string.rules_trial)
                    }
                    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
                    TextButton(onClick = ::back) { Text(if (stack.size > 1) stringResource(R.string.action_back) else stringResource(R.string.action_close)) }
                }
                if (feedback != 0) InlineNote(stringResource(feedback), Tone.Info)
                when {
                    !snapshot.loaded -> Text(stringResource(R.string.rules_loading), color = Visual.muted)
                    snapshot.error -> InlineNote(stringResource(R.string.rules_read_failed), Tone.Error)
                    else -> when (page) {
                        Page.Home -> FiltersHome(snapshot, labels, ::open, save = ::save)
                        is Page.Builtin -> BuiltinPage(page.category, snapshot, labels, ::open)
                        is Page.Rule -> RuleEditor(page, snapshot, policies, labels, saving, ::save, ::back)
                        is Page.Filter -> FilterEditor(page.id, snapshot, labels, saving, openIconEditor, ::open, ::save, ::back)
                        Page.Trial -> TrialPanel(snapshot.library, null, policies, labels)
                    }
                }
            }
        }
    }
}

@Composable
private fun FiltersHome(snapshot: FilterSnapshot, labels: Map<String, String>, open: (Page) -> Unit,
    save: (FilterLibrary, Int, () -> Unit) -> Unit) {
    val library = snapshot.library
    val now = remember { System.currentTimeMillis() }
    RuleReview.due(library, snapshot.stats, now)?.let { rule ->
        RuleReviewCard(rule, library, labels, onYes = { UserFilters.answer(rule.id, RuleReview::confirm) },
            onAdjust = { UserFilters.answer(rule.id, RuleReview::needsAdjustment); open(Page.Rule(rule.id, null)) },
            onLater = { UserFilters.answer(rule.id) { RuleReview.later(it, System.currentTimeMillis()) } })
    }
    Text(stringResource(R.string.rules_intro),
        color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { open(Page.Trial) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.rules_trial)) }
        OutlinedButton(onClick = { open(Page.Rule(null, null, correction = true)) }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.rules_fix)) }
    }
    Heading(stringResource(R.string.rules_builtin))
    mainTargets.forEach { category -> BuiltinRow(category, library, open) }
    var more by rememberSaveable { mutableStateOf(false) }
    if (more) ruleTargets.filterNot { it in mainTargets }.forEach { category -> BuiltinRow(category, library, open) }
    TextButton(onClick = { more = !more }) { Text(if (more) stringResource(R.string.rules_less) else stringResource(R.string.rules_more)) }
    Heading(stringResource(R.string.rules_mine))
    if (library.filters.isEmpty()) Text(stringResource(R.string.rules_mine_empty), color = Visual.muted)
    library.filters.forEach { filter ->
        val rules = library.rules.filter { it.target.custom == filter.id }
        val apps = rules.flatMap { it.apps }.toSet()
        val switchLabel = stringResource(R.string.filter_switch_label, filter.name)
        EntryRow(filter.icon, filter.name, buildString {
            append(pluralStringResource(R.plurals.rules_count, rules.size, rules.size))
            append(" · "); append(if (rules.isEmpty()) stringResource(R.string.rules_no_rules_yet) else if (rules.any { it.apps.isEmpty() }) stringResource(R.string.rules_all_apps)
                else apps.joinToString(", ") { labels[it] ?: it })
            if (!filter.enabled) append(stringResource(R.string.rules_filter_off_suffix))
        }, trailing = {
            Switch(filter.enabled, modifier = Modifier.semantics { contentDescription = switchLabel }, onCheckedChange = { on ->
                save(library.copy(filters = library.filters.map { if (it.id == filter.id) it.copy(enabled = on, updated = System.currentTimeMillis()) else it }),
                    if (on) R.string.rules_filter_on else R.string.rules_filter_off) {}
            })
        }) { open(Page.Filter(filter.id)) }
    }
    Button(onClick = { open(Page.Filter(null)) }, enabled = library.filters.size < FilterLibrary.MAX_FILTERS,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.rules_create_filter)) }
    val orphans = library.rules.filter(library::incompatible)
    if (orphans.isNotEmpty()) {
        Heading(stringResource(R.string.rules_pending))
        Text(stringResource(R.string.rules_pending_text), color = Visual.muted)
        orphans.forEach { rule -> RuleRow(rule, snapshot, labels) { open(Page.Rule(rule.id, null)) } }
    }
    Text(stringResource(R.string.rules_limits, FilterLibrary.MAX_RULES, FilterLibrary.MAX_FILTERS, FilterLibrary.MAX_TERMS, FilterLibrary.MAX_TERM, library.rules.size),
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun BuiltinRow(category: ContextCategory, library: FilterLibrary, open: (Page) -> Unit) {
    val count = library.rules.count { it.target.category == category }
    EntryRow(category.glyph(), stringResource(category.ruleLabel()), if (count == 0) stringResource(R.string.rules_builtin_recognition) else
        stringResource(R.string.rules_builtin_plus, pluralStringResource(R.plurals.rules_yours, count, count))) { open(Page.Builtin(category)) }
}

@Composable
private fun BuiltinPage(category: ContextCategory, snapshot: FilterSnapshot, labels: Map<String, String>, open: (Page) -> Unit) {
    val library = snapshot.library
    Text(stringResource(category.behaviour()), color = Visual.muted)
    Text(stringResource(R.string.rules_builtin_unchanged),
        color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
    if (category == ContextCategory.PUBLIC_TRANSPORT) {
        Heading(stringResource(R.string.rules_types))
        Text(stringResource(R.string.rules_types_text),
            color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
    }
    Heading(stringResource(R.string.rules_my_rules))
    val rules = library.rules.filter { it.target.category == category }
    if (rules.isEmpty()) Text(stringResource(R.string.rules_none_own), color = Visual.muted)
    rules.forEach { rule -> RuleRow(rule, snapshot, labels) { open(Page.Rule(rule.id, null)) } }
    Button(onClick = { open(Page.Rule(null, RuleTarget(category))) }, enabled = library.rules.size < FilterLibrary.MAX_RULES,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.rules_add_rule)) }
}

@Composable
private fun RuleRow(rule: FilterRule, snapshot: FilterSnapshot, labels: Map<String, String>, open: () -> Unit) {
    val status = RuleReview.status(snapshot.library, rule, snapshot.stats[rule.id])
    val matches = snapshot.stats[rule.id]?.takeIf { it.version == rule.version }?.matches ?: 0
    Surface(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = stringResource(R.string.rules_edit_rule_action), onClick = open),
        shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp).heightIn(min = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(rule.name.ifEmpty { rule.terms.first() }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("→ ${rule.target.label(snapshot.library)} · ${rule.summary(labels)}", color = Visual.muted,
                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusChip(stringResource(status.label), when (status) {
                    RuleStatus.VALIDATED -> Tone.Ok; RuleStatus.NEEDS_ADJUSTMENT, RuleStatus.INCOMPATIBLE -> Tone.Warning
                    RuleStatus.DISABLED -> Tone.Neutral; else -> Tone.Info
                })
                Text(pluralStringResource(R.plurals.rules_matches, matches, matches), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun RuleReviewCard(rule: FilterRule, library: FilterLibrary, labels: Map<String, String>,
    onYes: () -> Unit, onAdjust: () -> Unit, onLater: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.review_question), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text("«${rule.name.ifEmpty { rule.terms.first() }}» → ${rule.target.label(library)}. ${rule.summary(labels)}.",
                style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onYes, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.review_yes)) }
                OutlinedButton(onClick = onAdjust, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.review_adjust)) }
            }
            TextButton(onClick = onLater, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.review_later)) }
        }
    }
}

/** Discreet review on the home screen when GlanceNative opens; never on the glasses. */
@Composable
internal fun RuleReviewPrompt(openRule: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { UserFilters.load(context) } }
    val snapshot by UserFilters.snapshot.collectAsState()
    val now = remember { System.currentTimeMillis() }
    if (!snapshot.loaded || snapshot.error) return
    val rule = RuleReview.due(snapshot.library, snapshot.stats, now) ?: return
    RuleReviewCard(rule, snapshot.library, emptyMap(), onYes = { UserFilters.answer(rule.id, RuleReview::confirm) },
        onAdjust = { UserFilters.answer(rule.id, RuleReview::needsAdjustment); openRule(rule.id) },
        onLater = { UserFilters.answer(rule.id) { RuleReview.later(it, System.currentTimeMillis()) } })
}

@Composable
private fun RuleEditor(page: Page.Rule, snapshot: FilterSnapshot, policies: Map<String, AppContentPolicy>, labels: Map<String, String>,
    saving: Boolean, save: (FilterLibrary, Int, () -> Unit) -> Unit, back: () -> Unit) {
    val library = snapshot.library
    val existing = page.id?.let { id -> library.rules.find { it.id == id } }
    if (page.id != null && existing == null) { Text(stringResource(R.string.rule_gone), color = Visual.muted); return }
    val key = page.id ?: "new"
    var name by rememberSaveable(key) { mutableStateOf(existing?.name.orEmpty()) }
    var mode by rememberSaveable(key) { mutableStateOf((existing?.mode ?: MatchMode.CONTAINS).name) }
    var terms by rememberSaveable(key) { mutableStateOf(existing?.terms?.joinToString("\n").orEmpty()) }
    var category by rememberSaveable(key) { mutableStateOf((existing?.target ?: page.target)?.category?.name.orEmpty()) }
    var custom by rememberSaveable(key) { mutableStateOf((existing?.target ?: page.target)?.custom.orEmpty()) }
    var transit by rememberSaveable(key) { mutableStateOf((existing?.target ?: page.target)?.transit?.name.orEmpty()) }
    var selected by rememberSaveable(key) { mutableStateOf(existing?.apps?.sorted()?.joinToString(",").orEmpty()) }
    var scoped by rememberSaveable(key) { mutableStateOf(existing?.apps?.isNotEmpty() ?: page.correction) }
    var enabled by rememberSaveable(key) { mutableStateOf(existing?.enabled ?: true) }
    var picking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val newRuleId = remember(key) { FilterLibrary.newId() }
    val matchMode = MatchMode.valueOf(mode)
    val single = matchMode == MatchMode.CONTAINS || matchMode == MatchMode.EXACT
    val termList = terms.lines().map(String::trim).filter(String::isNotEmpty).let { if (single) it.take(1) else it }
    val apps = selected.split(',').filter(String::isNotEmpty).toSet()
    val target = runCatching {
        if (custom.isNotEmpty()) RuleTarget(custom = custom)
        else RuleTarget(ContextCategory.valueOf(category), transit.takeIf { it.isNotEmpty() && category == ContextCategory.PUBLIC_TRANSPORT.name }?.let(TransitMode::valueOf))
    }.getOrNull()
    val problem = when {
        termList.isEmpty() -> stringResource(R.string.rule_problem_terms)
        termList.size > FilterLibrary.MAX_TERMS -> stringResource(R.string.rule_problem_max_terms, FilterLibrary.MAX_TERMS)
        termList.any { it.length > FilterLibrary.MAX_TERM } -> stringResource(R.string.rule_problem_term_length, FilterLibrary.MAX_TERM)
        termList.any { normalizeText(it).isEmpty() } -> stringResource(R.string.rule_problem_empty)
        !FilterLibrary.validName(name.trim(), true) -> stringResource(R.string.rule_problem_name)
        target == null -> stringResource(R.string.rule_problem_target)
        scoped && apps.isEmpty() -> stringResource(R.string.rule_problem_apps)
        else -> null
    }
    if (page.correction && existing == null) InlineNote(stringResource(R.string.rule_fix_intro), Tone.Info)
    existing?.let { rule ->
        val status = RuleReview.status(library, rule, snapshot.stats[rule.id])
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusChip(stringResource(status.label), Tone.Info)
            if (status == RuleStatus.VALIDATED || status == RuleStatus.NEEDS_ADJUSTMENT)
                TextButton(onClick = { UserFilters.answer(rule.id, RuleReview::resetAnswer) }) { Text(stringResource(R.string.rule_reset_review)) }
        }
    }
    SelectorRow(stringResource(R.string.rule_target), (target?.label(library) ?: stringResource(R.string.rule_choose)).take(28)) { picking = true }
    if (category == ContextCategory.PUBLIC_TRANSPORT.name && custom.isEmpty()) {
        Text(stringResource(R.string.rule_vehicle), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(R.string.rule_vehicle_text),
            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        val options = listOf("") + TransitMode.entries.map { it.name }
        Segmented(listOf(stringResource(R.string.rule_transit_unset)) + TransitMode.entries.map { stringResource(it.label) }, options.indexOf(transit).coerceAtLeast(0)) { transit = options[it] }
    }
    Text(stringResource(R.string.rule_how), style = MaterialTheme.typography.labelLarge)
    Segmented(listOf(stringResource(R.string.rule_mode_contains), stringResource(R.string.rule_mode_exact), stringResource(R.string.rule_mode_any), stringResource(R.string.rule_mode_all)), MatchMode.entries.indexOf(matchMode)) { mode = MatchMode.entries[it].name }
    Text(when (matchMode) {
        MatchMode.CONTAINS -> stringResource(R.string.rule_mode_contains_help)
        MatchMode.EXACT -> stringResource(R.string.rule_mode_exact_help)
        MatchMode.ANY -> stringResource(R.string.rule_mode_any_help)
        MatchMode.ALL -> stringResource(R.string.rule_mode_all_help)
    } + stringResource(R.string.rule_mode_note), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(terms, { terms = it.take(600) }, label = { Text(if (single) stringResource(R.string.rule_expression) else stringResource(R.string.rule_expressions)) },
        singleLine = single, minLines = if (single) 1 else 3, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.rule_name_optional)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Text(stringResource(R.string.home_apps), style = MaterialTheme.typography.labelLarge)
    Segmented(listOf(stringResource(R.string.rule_apps_all), stringResource(R.string.rule_apps_selected)), if (scoped) 1 else 0) { scoped = it == 1 }
    if (scoped) {
        if (policies.isEmpty()) Text(stringResource(R.string.rule_apps_none), color = Visual.muted)
        policies.entries.sortedBy { labels[it.key] ?: it.key }.forEach { (pkg, policy) ->
            val on = pkg in apps
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Checkbox) {
                selected = (if (it) apps + pkg else apps - pkg).sorted().joinToString(",")
            }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(on, onCheckedChange = null)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(labels[pkg] ?: pkg)
                    Text(stringResource(levelNames[policy.level.ordinal]) + if (policy.level < ContentLevel.TITLE_AND_TEXT) stringResource(R.string.rule_app_cannot_read) else "",
                        color = if (policy.level < ContentLevel.TITLE_AND_TEXT) MaterialTheme.colorScheme.error else Visual.muted,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    } else Text(stringResource(R.string.rule_apps_any_text),
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    SettingToggle(stringResource(R.string.rule_enabled), enabled) { enabled = it }
    problem?.let { InlineNote(it, Tone.Warning) }
    val now = System.currentTimeMillis()
    val draft = if (problem == null) {
        val material = existing == null || existing.terms != termList || existing.mode != matchMode || existing.target != target || existing.apps != apps
        FilterRule(existing?.id ?: newRuleId, name.trim(), termList, matchMode, target!!,
            if (scoped) apps else emptySet(), enabled, version = (existing?.version ?: 0) + if (material) 1 else 0,
            created = existing?.created ?: now, updated = if (material) now else existing!!.updated)
    } else null
    val trialLibrary = draft?.let { d -> library.copy(rules = library.rules.filterNot { it.id == d.id } + d) } ?: library
    Disclosure(stringResource(R.string.rules_trial)) { TrialPanel(trialLibrary, draft?.id, policies, labels) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (existing != null) OutlinedButton(onClick = { deleting = true }, enabled = !saving, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_delete)) }
        Button(onClick = {
            draft?.let { d ->
                val next = library.copy(rules = library.rules.filterNot { it.id == d.id } + d)
                save(next, if (existing == null) R.string.rule_saved else R.string.rule_updated, back)
            }
        }, enabled = draft != null && !saving && (existing != null || library.rules.size < FilterLibrary.MAX_RULES),
            modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_save)) }
    }
    if (picking) TargetPicker(library, { picking = false }) { picked ->
        category = picked.category?.name.orEmpty(); custom = picked.custom.orEmpty(); if (picked.category != ContextCategory.PUBLIC_TRANSPORT) transit = ""
        picking = false
    }
    if (deleting && existing != null) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.rule_delete_title)) }, text = { Text(stringResource(R.string.rule_delete_text)) },
        confirmButton = { TextButton(onClick = { deleting = false
            save(library.copy(rules = library.rules.filterNot { it.id == existing.id }), R.string.rule_deleted, back) }) { Text(stringResource(R.string.action_delete)) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable
private fun TargetPicker(library: FilterLibrary, dismiss: () -> Unit, pick: (RuleTarget) -> Unit) {
    AlertDialog(onDismissRequest = dismiss, confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.action_cancel)) } },
        title = { Text(stringResource(R.string.rule_target)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.rules_builtin), style = MaterialTheme.typography.labelLarge)
                ruleTargets.forEach { category ->
                    PickRow(category.glyph(), stringResource(category.ruleLabel())) { pick(RuleTarget(category)) }
                }
                if (library.filters.isNotEmpty()) Text(stringResource(R.string.rules_mine), style = MaterialTheme.typography.labelLarge)
                library.filters.forEach { filter -> PickRow(filter.icon, filter.name) { pick(RuleTarget(custom = filter.id)) } }
            }
        })
}

@Composable
private fun PickRow(icon: String, label: String, pick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = pick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(painterResource(glyphDrawable(icon)), contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        Text(label)
    }
}

@Composable
private fun TrialPanel(library: FilterLibrary, ruleId: String?, policies: Map<String, AppContentPolicy>, labels: Map<String, String>) {
    var title by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("") }
    var choosing by remember { mutableStateOf(false) }
    Text(stringResource(R.string.trial_intro),
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(title, { title = it.take(192) }, label = { Text(stringResource(R.string.trial_title)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(text, { text = it.take(600) }, label = { Text(stringResource(R.string.trial_text)) }, minLines = 2, modifier = Modifier.fillMaxWidth())
    SelectorRow(stringResource(R.string.trial_app), if (source.isEmpty()) stringResource(R.string.trial_none) else (labels[source] ?: source).take(24)) { choosing = true }
    if (source.isEmpty()) Text(stringResource(R.string.trial_no_app),
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    val policy = policies[source]
    val trial = remember(library, title, text, source, policy) {
        if (title.isBlank() && text.isBlank()) null
        else RuleTrials.run(library, title, text, source, policy?.level ?: ContentLevel.ALL_STANDARD_CONTENT,
            policy?.contextFilters.orEmpty(), ContextRules::classify)
    }
    trial?.let { TrialResult(it, library, ruleId) }
    if (choosing) AlertDialog(onDismissRequest = { choosing = false }, confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.action_cancel)) } },
        title = { Text(stringResource(R.string.trial_app)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PickRow("notice", stringResource(R.string.trial_none)) { source = ""; choosing = false }
                policies.keys.sortedBy { labels[it] ?: it }.forEach { pkg -> PickRow("notice", labels[pkg] ?: pkg) { source = pkg; choosing = false } }
            }
        })
}

@Composable
private fun TrialResult(trial: RuleTrial, library: FilterLibrary, ruleId: String?) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            trial.blocked?.let { InlineNote(stringResource(it), Tone.Warning); return@Column }
            val finding = trial.finding!!
            val applied = trial.applied
            val ownWins = ruleId != null && applied?.rule?.id == ruleId
            val ownMatched = ruleId != null && trial.candidates.any { it.rule.id == ruleId }
            Text(when {
                applied == null && trial.candidates.isEmpty() -> stringResource(R.string.trial_no_match)
                ownWins || ruleId == null && applied != null -> stringResource(R.string.trial_match, applied!!.rule.name.ifEmpty { applied.rule.terms.first() })
                ownMatched -> stringResource(R.string.trial_own_not_deciding)
                ruleId != null -> stringResource(R.string.trial_own_no_match)
                else -> stringResource(R.string.trial_builtin_decides)
            }, style = MaterialTheme.typography.titleSmall)
            val filterName = when (finding.category) {
                ContextCategory.CUSTOM -> finding.rule?.target?.custom?.let(library::filter)?.name ?: stringResource(R.string.trial_custom_filter)
                else -> stringResource(finding.category.ruleLabel())
            }
            Text(stringResource(R.string.trial_applied, filterName) + if (finding.reason == ContextReason.USER_RULE) stringResource(R.string.trial_by_rule) else stringResource(R.string.trial_by_builtin))
            if (applied == null && trial.candidates.isNotEmpty()) Text(stringResource(R.string.trial_builtin_priority), color = Visual.muted,
                style = MaterialTheme.typography.bodySmall)
            trial.conflicts.takeIf { it.isNotEmpty() }?.let { lost ->
                Text(stringResource(R.string.trial_conflict) + lost.map { "«${it.rule.name.ifEmpty { it.rule.terms.first() }}» → ${it.rule.target.label(library)}" }.joinToString(", ") +
                    stringResource(R.string.trial_conflict_rule),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            val template = finding.hudTemplate()
            Text(stringResource(R.string.trial_on_g2) + if (template != null) stringResource(R.string.trial_template, stringResource(template.label)) else stringResource(R.string.trial_card),
                style = MaterialTheme.typography.bodyMedium)
            if (finding.fields.isNotEmpty()) Text(stringResource(R.string.trial_fields) +
                finding.fields.entries.map { "${stringResource(it.key.label)}: ${it.value.value}" }.joinToString(", "), style = MaterialTheme.typography.bodySmall)
            else Text(stringResource(R.string.trial_no_fields), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterEditor(id: String?, snapshot: FilterSnapshot, labels: Map<String, String>, saving: Boolean,
    openIconEditor: (String) -> Unit, open: (Page) -> Unit, save: (FilterLibrary, Int, () -> Unit) -> Unit, back: () -> Unit) {
    val library = snapshot.library
    val existing = id?.let(library::filter)
    if (id != null && existing == null) { Text(stringResource(R.string.filter_gone), color = Visual.muted); return }
    val key = id ?: "new"
    var name by rememberSaveable(key) { mutableStateOf(existing?.name.orEmpty()) }
    var icon by rememberSaveable(key) { mutableStateOf(existing?.icon ?: "notice") }
    var enabled by rememberSaveable(key) { mutableStateOf(existing?.enabled ?: true) }
    var deleting by remember { mutableStateOf(false) }
    val newId = remember(key) { FilterLibrary.newId() }
    val valid = FilterLibrary.validName(name.trim(), false) && library.filters.none { it.id != id && it.name.equals(name.trim(), ignoreCase = true) }
    OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.filter_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        supportingText = { Text(stringResource(R.string.filter_name_help)) })
    Text(stringResource(R.string.filter_icon), style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterLibrary.filterIcons.sorted().forEach { glyph ->
            val on = glyph == icon
            OutlinedCard(onClick = { icon = glyph }, modifier = Modifier.size(56.dp).semantics { selected = on },
                border = BorderStroke(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else Visual.line)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(painterResource(glyphDrawable(glyph)), contentDescription = glyphName(glyph), modifier = Modifier.size(28.dp),
                        tint = if (on) MaterialTheme.colorScheme.primary else Visual.muted)
                }
            }
        }
    }
    TextButton(onClick = { openIconEditor(icon) }) { Text(stringResource(R.string.filter_edit_drawing)) }
    Text(stringResource(R.string.filter_drawing_note), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.filter_template), style = MaterialTheme.typography.labelLarge)
    Text(stringResource(R.string.filter_template_text),
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    SettingToggle(stringResource(R.string.filter_enabled), enabled) { enabled = it }
    if (existing != null) {
        Heading(stringResource(R.string.filter_rules))
        val rules = library.rules.filter { it.target.custom == existing.id }
        if (rules.isEmpty()) InlineNote(stringResource(R.string.filter_no_rules), Tone.Info)
        rules.forEach { rule -> RuleRow(rule, snapshot, labels) { open(Page.Rule(rule.id, null)) } }
        OutlinedButton(onClick = { open(Page.Rule(null, RuleTarget(custom = existing.id))) }, enabled = library.rules.size < FilterLibrary.MAX_RULES,
            modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.rules_add_rule)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (existing != null) OutlinedButton(onClick = { deleting = true }, enabled = !saving, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_delete)) }
        Button(onClick = {
            val now = System.currentTimeMillis()
            val filter = (existing ?: CustomFilter(newId, "", created = now)).copy(name = name.trim(), icon = icon, enabled = enabled, updated = now)
            save(library.copy(filters = library.filters.filterNot { it.id == filter.id } + filter),
                if (existing == null) R.string.filter_created else R.string.filter_saved) {
                if (existing == null) { back(); open(Page.Filter(filter.id)) }
            }
        }, enabled = valid && !saving && (existing != null || library.filters.size < FilterLibrary.MAX_FILTERS), modifier = Modifier.weight(1f)) { Text(stringResource(R.string.action_save)) }
    }
    if (existing != null) {
        val copyRules = library.rules.filter { it.target.custom == existing.id }
        // 19E.2: the default name of the copy follows the app language when it is made; it is stored as before.
        val copyName = stringResource(R.string.filter_copy_name, existing.name)
        OutlinedButton(onClick = {
            val now = System.currentTimeMillis()
            val copy = existing.copy(id = FilterLibrary.newId(), name = copyName.take(40).trim(), created = now, updated = now)
            val rules = copyRules.map { it.copy(id = FilterLibrary.newId(), target = RuleTarget(custom = copy.id), version = 1, created = now, updated = now) }
            save(library.copy(filters = library.filters + copy, rules = library.rules + rules), R.string.filter_duplicated) {}
        }, enabled = !saving && library.filters.size < FilterLibrary.MAX_FILTERS && library.rules.size + copyRules.size <= FilterLibrary.MAX_RULES,
            modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.filter_duplicate)) }
    }
    if (deleting && existing != null) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.filter_delete_title, existing.name)) },
        text = { Text(stringResource(R.string.filter_delete_text)) },
        confirmButton = { TextButton(onClick = { deleting = false
            save(library.copy(filters = library.filters.filterNot { it.id == existing.id }), R.string.filter_deleted, back) }) { Text(stringResource(R.string.action_delete)) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable
private fun EntryRow(icon: String, title: String, summary: String, trailing: (@Composable () -> Unit)? = null, open: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = stringResource(R.string.entry_open, title), onClick = open),
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(glyphDrawable(icon)), contentDescription = null, modifier = Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(summary, color = Visual.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            trailing?.invoke()
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, color = Visual.light,
    modifier = Modifier.padding(top = 8.dp).semantics { heading() })

@Composable
private fun Disclosure(title: String, content: @Composable ColumnScope.() -> Unit) = com.glancenative.Disclosure(title, null, content)
