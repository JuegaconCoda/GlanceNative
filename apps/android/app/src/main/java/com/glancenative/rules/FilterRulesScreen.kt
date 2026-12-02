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

/** Built-in filters shown first (the owner's list); the rest stay one tap away. */
private val mainTargets = listOf(ContextCategory.PUBLIC_TRANSPORT, ContextCategory.NAVIGATION, ContextCategory.WORKOUT,
    ContextCategory.WORKOUT_REST, ContextCategory.TIMER, ContextCategory.MESSAGE, ContextCategory.CALL, ContextCategory.MEDIA,
    ContextCategory.GENERIC)
private val levelNames = listOf("Desactivada", "Solo aviso", "Solo título", "Título y texto", "Campos estándar")

internal fun glyphDrawable(icon: String) = (ContextFilter.entries.firstOrNull { it.icon == icon } ?: ContextFilter.GENERAL).ui.icon
internal fun glyphName(icon: String) = when (icon) {
    "notice" -> "Aviso"; "stop" -> "Parada"; "weight" -> "Pesa"; "call" -> "Teléfono"; "message" -> "Mensaje"; "timer" -> "Reloj"
    "media" -> "Música"; "bank" -> "Banco"; "calendar" -> "Calendario"; "tasks" -> "Tareas"; "bus" -> "Autobús"; "car" -> "Coche"
    "home" -> "Casa"; "parcel" -> "Paquete"; "weather" -> "Tiempo"; "download" -> "Descarga"; "transfer" -> "Transferencia"
    "shield" -> "Escudo"; "email" -> "Correo"; "sports" -> "Deporte"; else -> icon
}
private fun ContextCategory.glyph() = filter()?.icon ?: "notice"
private fun ContextCategory.behaviour() = when (this) {
    ContextCategory.PUBLIC_TRANSPORT -> "Con línea o parada escritas en el aviso usa la plantilla Transporte; si no, la tarjeta con el icono del vehículo."
    ContextCategory.NAVIGATION -> "Con una maniobra reconocible usa la plantilla Navegación; si no, la tarjeta con su icono."
    ContextCategory.WORKOUT -> "Con ejercicio o serie en el aviso usa la plantilla Entrenamiento; si no, la tarjeta con su icono."
    ContextCategory.WORKOUT_REST, ContextCategory.TIMER -> "Muestra la cuenta atrás solo si el aviso la publica."
    ContextCategory.MESSAGE, ContextCategory.CALL, ContextCategory.MEDIA -> "Plantilla propia con el texto autorizado."
    ContextCategory.GENERIC -> "Envía el aviso a Notificaciones aunque otro filtro general coincida."
    else -> "Tarjeta con su icono y el texto autorizado."
}
private fun RuleTarget.label(library: FilterLibrary) = when {
    custom != null -> library.filter(custom)?.name ?: "Filtro eliminado"
    else -> category!!.ruleLabel() + (transit?.let { " → ${it.label}" } ?: "")
}
private fun FilterRule.summary(labels: Map<String, String>) = buildString {
    append(when (mode) { MatchMode.CONTAINS -> "Contiene"; MatchMode.EXACT -> "Es exactamente"; MatchMode.ANY -> "Contiene alguna de"; MatchMode.ALL -> "Contiene todas" })
    append(' '); append(terms.joinToString(", ") { "«$it»" })
    append(" · "); append(if (apps.isEmpty()) "todas las apps permitidas" else apps.joinToString(", ") { labels[it] ?: it })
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
    var feedback by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val page = stack.last()
    fun open(next: Page) { feedback = ""; stack = stack + next }
    fun back() { feedback = ""; if (stack.size > 1) stack = stack.dropLast(1) else close() }
    fun save(next: FilterLibrary, message: String, after: () -> Unit = {}) {
        if (saving) return
        saving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { UserFilters.save(next) }.getOrDefault(false) }
            saving = false
            if (ok) after()
            // After [after], which may leave the page: the confirmation stays visible where the user lands.
            feedback = if (ok) message else "No se pudo guardar. Revisa los datos e inténtalo de nuevo."
        }
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackHandler(enabled = true) { back() }
        Surface(Modifier.fillMaxSize(), color = Visual.background) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val title = when (page) {
                        Page.Home -> "Reglas de filtros"; is Page.Builtin -> page.category.ruleLabel()
                        is Page.Rule -> if (page.correction) "Corregir una clasificación" else if (page.id == null) "Nueva regla" else "Editar regla"
                        is Page.Filter -> if (page.id == null) "Nuevo filtro" else "Editar filtro"
                        Page.Trial -> "Probar regla"
                    }
                    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f).semantics { heading() })
                    TextButton(onClick = ::back) { Text(if (stack.size > 1) "Atrás" else "Cerrar") }
                }
                if (feedback.isNotEmpty()) InlineNote(feedback, Tone.Info)
                when {
                    !snapshot.loaded -> Text("Cargando reglas…", color = Visual.muted)
                    snapshot.error -> InlineNote("No se pudieron leer las reglas guardadas. No se ha borrado nada; las reglas quedan " +
                        "desactivadas hasta resolverlo (por ejemplo, actualizando la aplicación).", Tone.Error)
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
    save: (FilterLibrary, String, () -> Unit) -> Unit) {
    val library = snapshot.library
    val now = remember { System.currentTimeMillis() }
    RuleReview.due(library, snapshot.stats, now)?.let { rule ->
        RuleReviewCard(rule, library, labels, onYes = { UserFilters.answer(rule.id, RuleReview::confirm) },
            onAdjust = { UserFilters.answer(rule.id, RuleReview::needsAdjustment); open(Page.Rule(rule.id, null)) },
            onLater = { UserFilters.answer(rule.id) { RuleReview.later(it, System.currentTimeMillis()) } })
    }
    Text("Las reglas solo leen el texto de las aplicaciones con «Título y texto» o superior. Funcionan en el teléfono, sin " +
        "Internet, y nunca añaden datos: eligen el filtro y la plantilla, y se muestra lo que el aviso ya dice.",
        color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { open(Page.Trial) }, modifier = Modifier.weight(1f)) { Text("Probar regla") }
        OutlinedButton(onClick = { open(Page.Rule(null, null, correction = true)) }, modifier = Modifier.weight(1f)) { Text("Corregir clasificación") }
    }
    Heading("Filtros integrados")
    mainTargets.forEach { category -> BuiltinRow(category, library, open) }
    var more by rememberSaveable { mutableStateOf(false) }
    if (more) ruleTargets.filterNot { it in mainTargets }.forEach { category -> BuiltinRow(category, library, open) }
    TextButton(onClick = { more = !more }) { Text(if (more) "Mostrar menos filtros integrados" else "Más filtros integrados") }
    Heading("Mis filtros")
    if (library.filters.isEmpty()) Text("Aún no has creado filtros. Un filtro propio agrupa avisos con tu nombre e icono; " +
        "en las G2 usa la plantilla Notificaciones (Original → General).", color = Visual.muted)
    library.filters.forEach { filter ->
        val rules = library.rules.filter { it.target.custom == filter.id }
        val apps = rules.flatMap { it.apps }.toSet()
        EntryRow(filter.icon, filter.name, buildString {
            append(if (rules.size == 1) "1 regla" else "${rules.size} reglas")
            append(" · "); append(if (rules.isEmpty()) "sin reglas aún" else if (rules.any { it.apps.isEmpty() }) "todas las apps permitidas"
                else apps.joinToString(", ") { labels[it] ?: it })
            if (!filter.enabled) append(" · desactivado")
        }, trailing = {
            Switch(filter.enabled, modifier = Modifier.semantics { contentDescription = "Filtro ${filter.name} activado" }, onCheckedChange = { on ->
                save(library.copy(filters = library.filters.map { if (it.id == filter.id) it.copy(enabled = on, updated = System.currentTimeMillis()) else it }),
                    if (on) "Filtro activado" else "Filtro desactivado") {}
            })
        }) { open(Page.Filter(filter.id)) }
    }
    Button(onClick = { open(Page.Filter(null)) }, enabled = library.filters.size < FilterLibrary.MAX_FILTERS,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Crear filtro personalizado") }
    val orphans = library.rules.filter(library::incompatible)
    if (orphans.isNotEmpty()) {
        Heading("Reglas pendientes de revisión")
        Text("Su filtro ya no existe. Se conservan desactivadas: asígnalas a otro filtro o elimínalas.", color = Visual.muted)
        orphans.forEach { rule -> RuleRow(rule, snapshot, labels) { open(Page.Rule(rule.id, null)) } }
    }
    Text("Límites: ${FilterLibrary.MAX_RULES} reglas, ${FilterLibrary.MAX_FILTERS} filtros propios, ${FilterLibrary.MAX_TERMS} " +
        "expresiones por regla y ${FilterLibrary.MAX_TERM} caracteres por expresión. Usadas: ${library.rules.size} reglas.",
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun BuiltinRow(category: ContextCategory, library: FilterLibrary, open: (Page) -> Unit) {
    val count = library.rules.count { it.target.category == category }
    EntryRow(category.glyph(), category.ruleLabel(), if (count == 0) "Reconocimiento integrado" else
        "Reconocimiento integrado + ${if (count == 1) "1 regla tuya" else "$count reglas tuyas"}") { open(Page.Builtin(category)) }
}

@Composable
private fun BuiltinPage(category: ContextCategory, snapshot: FilterSnapshot, labels: Map<String, String>, open: (Page) -> Unit) {
    val library = snapshot.library
    Text(category.behaviour(), color = Visual.muted)
    Text("El reconocimiento integrado no se modifica. Tus reglas lo amplían para avisos que hoy no reconoce.",
        color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
    if (category == ContextCategory.PUBLIC_TRANSPORT) {
        Heading("Tipos")
        Text("Autobús, Tren, Metro y Tranvía ya se distinguen cuando el aviso lo dice. En una regla puedes indicar el tipo si el aviso no lo dice.",
            color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
    }
    Heading("Mis reglas")
    val rules = library.rules.filter { it.target.category == category }
    if (rules.isEmpty()) Text("Sin reglas propias.", color = Visual.muted)
    rules.forEach { rule -> RuleRow(rule, snapshot, labels) { open(Page.Rule(rule.id, null)) } }
    Button(onClick = { open(Page.Rule(null, RuleTarget(category))) }, enabled = library.rules.size < FilterLibrary.MAX_RULES,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Añadir regla") }
}

@Composable
private fun RuleRow(rule: FilterRule, snapshot: FilterSnapshot, labels: Map<String, String>, open: () -> Unit) {
    val status = RuleReview.status(snapshot.library, rule, snapshot.stats[rule.id])
    val matches = snapshot.stats[rule.id]?.takeIf { it.version == rule.version }?.matches ?: 0
    Surface(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Editar la regla", onClick = open),
        shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp).heightIn(min = 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(rule.name.ifEmpty { rule.terms.first() }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("→ ${rule.target.label(snapshot.library)} · ${rule.summary(labels)}", color = Visual.muted,
                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusChip(status.label, when (status) {
                    RuleStatus.VALIDATED -> Tone.Ok; RuleStatus.NEEDS_ADJUSTMENT, RuleStatus.INCOMPATIBLE -> Tone.Warning
                    RuleStatus.DISABLED -> Tone.Neutral; else -> Tone.Info
                })
                Text(if (matches == 1) "1 coincidencia" else "$matches coincidencias", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun RuleReviewCard(rule: FilterRule, library: FilterLibrary, labels: Map<String, String>,
    onYes: () -> Unit, onAdjust: () -> Unit, onLater: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("¿Te ha funcionado esta regla?", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text("«${rule.name.ifEmpty { rule.terms.first() }}» → ${rule.target.label(library)}. ${rule.summary(labels)}.",
                style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onYes, modifier = Modifier.weight(1f)) { Text("Sí, funciona") }
                OutlinedButton(onClick = onAdjust, modifier = Modifier.weight(1f)) { Text("Necesita ajustes") }
            }
            TextButton(onClick = onLater, modifier = Modifier.align(Alignment.End)) { Text("Más tarde") }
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
    saving: Boolean, save: (FilterLibrary, String, () -> Unit) -> Unit, back: () -> Unit) {
    val library = snapshot.library
    val existing = page.id?.let { id -> library.rules.find { it.id == id } }
    if (page.id != null && existing == null) { Text("Esta regla ya no existe.", color = Visual.muted); return }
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
        termList.isEmpty() -> "Escribe la palabra o expresión que debe aparecer en el aviso."
        termList.size > FilterLibrary.MAX_TERMS -> "Una regla admite hasta ${FilterLibrary.MAX_TERMS} expresiones."
        termList.any { it.length > FilterLibrary.MAX_TERM } -> "Cada expresión admite hasta ${FilterLibrary.MAX_TERM} caracteres."
        termList.any { normalizeText(it).isEmpty() } -> "Una expresión no puede estar vacía."
        !FilterLibrary.validName(name.trim(), true) -> "El nombre admite hasta 40 caracteres."
        target == null -> "Elige el filtro de destino."
        scoped && apps.isEmpty() -> "Elige al menos una aplicación o usa «Todas las permitidas»."
        else -> null
    }
    if (page.correction && existing == null) InlineNote("Si un aviso aparece con un filtro equivocado, crea aquí la regla que lo corrige: " +
        "elige la aplicación, el filtro correcto y escribe una expresión que aparezca en ese aviso. GlanceNative no copia avisos: " +
        "la expresión la escribes tú y no se activa nada hasta que pulses Guardar.", Tone.Info)
    existing?.let { rule ->
        val status = RuleReview.status(library, rule, snapshot.stats[rule.id])
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusChip(status.label, Tone.Info)
            if (status == RuleStatus.VALIDATED || status == RuleStatus.NEEDS_ADJUSTMENT)
                TextButton(onClick = { UserFilters.answer(rule.id, RuleReview::resetAnswer) }) { Text("Restablecer valoración") }
        }
    }
    SelectorRow("Filtro de destino", (target?.label(library) ?: "Elegir").take(28)) { picking = true }
    if (category == ContextCategory.PUBLIC_TRANSPORT.name && custom.isEmpty()) {
        Text("Tipo de vehículo", style = MaterialTheme.typography.labelLarge)
        Text("Se usa cuando el aviso trae línea o parada pero no dice el vehículo. No se inventan línea, parada ni horarios.",
            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        val options = listOf("") + TransitMode.entries.map { it.name }
        Segmented(listOf("Sin indicar") + TransitMode.entries.map { it.label }, options.indexOf(transit).coerceAtLeast(0)) { transit = options[it] }
    }
    Text("Cómo coincide", style = MaterialTheme.typography.labelLarge)
    Segmented(listOf("Contiene", "Exacta", "Alguna", "Todas"), MatchMode.entries.indexOf(matchMode)) { mode = MatchMode.entries[it].name }
    Text(when (matchMode) {
        MatchMode.CONTAINS -> "El título o el texto contienen la expresión."
        MatchMode.EXACT -> "Una línea del aviso es exactamente la expresión."
        MatchMode.ANY -> "Contiene al menos una de las expresiones (una por línea)."
        MatchMode.ALL -> "Contiene todas las expresiones (una por línea). Reduce falsos positivos."
    } + " No distingue mayúsculas, tildes ni espacios repetidos.", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(terms, { terms = it.take(600) }, label = { Text(if (single) "Expresión" else "Expresiones, una por línea") },
        singleLine = single, minLines = if (single) 1 else 3, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(name, { name = it.take(40) }, label = { Text("Nombre (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Text("Aplicaciones", style = MaterialTheme.typography.labelLarge)
    Segmented(listOf("Todas las permitidas", "Solo seleccionadas"), if (scoped) 1 else 0) { scoped = it == 1 }
    if (scoped) {
        if (policies.isEmpty()) Text("Aún no hay aplicaciones autorizadas. Añádelas en Aplicaciones.", color = Visual.muted)
        policies.entries.sortedBy { labels[it.key] ?: it.key }.forEach { (pkg, policy) ->
            val on = pkg in apps
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Checkbox) {
                selected = (if (it) apps + pkg else apps - pkg).sorted().joinToString(",")
            }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(on, onCheckedChange = null)
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(labels[pkg] ?: pkg)
                    Text(levelNames[policy.level.ordinal] + if (policy.level < ContentLevel.TITLE_AND_TEXT) " · su privacidad no deja leer el texto: la regla no actuará" else "",
                        color = if (policy.level < ContentLevel.TITLE_AND_TEXT) MaterialTheme.colorScheme.error else Visual.muted,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    } else Text("Se aplica a cualquier app cuya privacidad permita leer el texto. Si la app tiene filtros elegidos, solo actúa con ellos.",
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    SettingToggle("Regla activada", enabled) { enabled = it }
    problem?.let { InlineNote(it, Tone.Warning) }
    val now = System.currentTimeMillis()
    val draft = if (problem == null) {
        val material = existing == null || existing.terms != termList || existing.mode != matchMode || existing.target != target || existing.apps != apps
        FilterRule(existing?.id ?: newRuleId, name.trim(), termList, matchMode, target!!,
            if (scoped) apps else emptySet(), enabled, version = (existing?.version ?: 0) + if (material) 1 else 0,
            created = existing?.created ?: now, updated = if (material) now else existing!!.updated)
    } else null
    val trialLibrary = draft?.let { d -> library.copy(rules = library.rules.filterNot { it.id == d.id } + d) } ?: library
    Disclosure("Probar regla") { TrialPanel(trialLibrary, draft?.id, policies, labels) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (existing != null) OutlinedButton(onClick = { deleting = true }, enabled = !saving, modifier = Modifier.weight(1f)) { Text("Eliminar") }
        Button(onClick = {
            draft?.let { d ->
                val next = library.copy(rules = library.rules.filterNot { it.id == d.id } + d)
                save(next, if (existing == null) "Regla guardada y activa" else "Regla actualizada", back)
            }
        }, enabled = draft != null && !saving && (existing != null || library.rules.size < FilterLibrary.MAX_RULES),
            modifier = Modifier.weight(1f)) { Text("Guardar") }
    }
    if (picking) TargetPicker(library, { picking = false }) { picked ->
        category = picked.category?.name.orEmpty(); custom = picked.custom.orEmpty(); if (picked.category != ContextCategory.PUBLIC_TRANSPORT) transit = ""
        picking = false
    }
    if (deleting && existing != null) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text("¿Eliminar la regla?") }, text = { Text("Se borran la regla y sus estadísticas. El filtro no cambia.") },
        confirmButton = { TextButton(onClick = { deleting = false
            save(library.copy(rules = library.rules.filterNot { it.id == existing.id }), "Regla eliminada", back) }) { Text("Eliminar") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancelar") } })
}

@Composable
private fun TargetPicker(library: FilterLibrary, dismiss: () -> Unit, pick: (RuleTarget) -> Unit) {
    AlertDialog(onDismissRequest = dismiss, confirmButton = { TextButton(onClick = dismiss) { Text("Cancelar") } },
        title = { Text("Filtro de destino") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Filtros integrados", style = MaterialTheme.typography.labelLarge)
                ruleTargets.forEach { category ->
                    PickRow(category.glyph(), category.ruleLabel()) { pick(RuleTarget(category)) }
                }
                if (library.filters.isNotEmpty()) Text("Mis filtros", style = MaterialTheme.typography.labelLarge)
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
    Text("Escribe un ejemplo. No se guarda ni sale del teléfono, y no se copian avisos reales.",
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    OutlinedTextField(title, { title = it.take(192) }, label = { Text("Título de ejemplo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(text, { text = it.take(600) }, label = { Text("Texto de ejemplo") }, minLines = 2, modifier = Modifier.fillMaxWidth())
    SelectorRow("Aplicación de prueba", if (source.isEmpty()) "Ninguna" else (labels[source] ?: source).take(24)) { choosing = true }
    if (source.isEmpty()) Text("Sin aplicación se supone que su privacidad deja leer el texto. Elige una para comprobar su nivel y sus filtros.",
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    val policy = policies[source]
    val trial = remember(library, title, text, source, policy) {
        if (title.isBlank() && text.isBlank()) null
        else RuleTrials.run(library, title, text, source, policy?.level ?: ContentLevel.ALL_STANDARD_CONTENT,
            policy?.contextFilters.orEmpty(), ContextRules::classify)
    }
    trial?.let { TrialResult(it, library, ruleId) }
    if (choosing) AlertDialog(onDismissRequest = { choosing = false }, confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancelar") } },
        title = { Text("Aplicación de prueba") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                PickRow("notice", "Ninguna") { source = ""; choosing = false }
                policies.keys.sortedBy { labels[it] ?: it }.forEach { pkg -> PickRow("notice", labels[pkg] ?: pkg) { source = pkg; choosing = false } }
            }
        })
}

@Composable
private fun TrialResult(trial: RuleTrial, library: FilterLibrary, ruleId: String?) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            trial.blocked?.let { InlineNote(it, Tone.Warning); return@Column }
            val finding = trial.finding!!
            val applied = trial.applied
            val ownWins = ruleId != null && applied?.rule?.id == ruleId
            val ownMatched = ruleId != null && trial.candidates.any { it.rule.id == ruleId }
            Text(when {
                applied == null && trial.candidates.isEmpty() -> "No coincide ninguna regla."
                ownWins || ruleId == null && applied != null -> "Coincide: «${applied!!.rule.name.ifEmpty { applied.rule.terms.first() }}»."
                ownMatched -> "Tu regla coincide, pero no decide el filtro de este ejemplo."
                ruleId != null -> "Tu regla no coincide con este ejemplo."
                else -> "Coinciden reglas, pero decide el reconocimiento integrado."
            }, style = MaterialTheme.typography.titleSmall)
            val filterName = when (finding.category) {
                ContextCategory.CUSTOM -> finding.rule?.target?.custom?.let(library::filter)?.name ?: "Filtro personalizado"
                else -> finding.category.ruleLabel()
            }
            Text("Filtro aplicado: $filterName" + if (finding.reason == ContextReason.USER_RULE) " (por una regla)" else " (reconocimiento integrado)")
            if (applied == null && trial.candidates.isNotEmpty()) Text("El reconocimiento integrado es más fiable aquí y tiene prioridad " +
                "sobre las reglas para todas las apps. Limita la regla a una aplicación para que tenga prioridad.", color = Visual.muted,
                style = MaterialTheme.typography.bodySmall)
            trial.conflicts.takeIf { it.isNotEmpty() }?.let { lost ->
                Text("Conflicto: también coinciden " + lost.joinToString(", ") { "«${it.rule.name.ifEmpty { it.rule.terms.first() }}» → ${it.rule.target.label(library)}" } +
                    ". Gana la regla limitada a la app, luego la más específica (exacta, todas, contiene) y la más antigua.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            val template = finding.hudTemplate()
            Text("En las G2: " + if (template != null) "plantilla ${template.label}" else "tarjeta con icono, título y texto autorizados (Notificaciones → General)",
                style = MaterialTheme.typography.bodyMedium)
            if (finding.fields.isNotEmpty()) Text("Datos encontrados en el texto: " +
                finding.fields.entries.joinToString(", ") { "${it.key.label}: ${it.value.value}" }, style = MaterialTheme.typography.bodySmall)
            else Text("Sin datos adicionales: no se inventa línea, parada, hora ni cifra.", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterEditor(id: String?, snapshot: FilterSnapshot, labels: Map<String, String>, saving: Boolean,
    openIconEditor: (String) -> Unit, open: (Page) -> Unit, save: (FilterLibrary, String, () -> Unit) -> Unit, back: () -> Unit) {
    val library = snapshot.library
    val existing = id?.let(library::filter)
    if (id != null && existing == null) { Text("Este filtro ya no existe.", color = Visual.muted); return }
    val key = id ?: "new"
    var name by rememberSaveable(key) { mutableStateOf(existing?.name.orEmpty()) }
    var icon by rememberSaveable(key) { mutableStateOf(existing?.icon ?: "notice") }
    var enabled by rememberSaveable(key) { mutableStateOf(existing?.enabled ?: true) }
    var deleting by remember { mutableStateOf(false) }
    val newId = remember(key) { FilterLibrary.newId() }
    val valid = FilterLibrary.validName(name.trim(), false) && library.filters.none { it.id != id && it.name.equals(name.trim(), ignoreCase = true) }
    OutlinedTextField(name, { name = it.take(40) }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        supportingText = { Text("Por ejemplo, «Mis paquetes». Hasta 40 caracteres, sin repetir.") })
    Text("Icono", style = MaterialTheme.typography.labelLarge)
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
    TextButton(onClick = { openIconEditor(icon) }) { Text("Editar el dibujo del icono (pixel-art)") }
    Text("El dibujo se edita en Personalización del HUD → Notificaciones y se aplica en las G2 a los avisos de Notificaciones con este icono. " +
        "«Restaurar» allí vuelve al dibujo original.", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    Text("Plantilla en las G2", style = MaterialTheme.typography.labelLarge)
    Text("Notificaciones · Original → hereda General. Si creas una plantilla propia de Notificaciones, este filtro la usa. " +
        "Las G2 no admiten categorías nuevas: los filtros propios comparten la plantilla de Notificaciones.",
        color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    SettingToggle("Filtro activado", enabled) { enabled = it }
    if (existing != null) {
        Heading("Reglas")
        val rules = library.rules.filter { it.target.custom == existing.id }
        if (rules.isEmpty()) InlineNote("Sin reglas, el filtro no reconoce ningún aviso. Añade una.", Tone.Info)
        rules.forEach { rule -> RuleRow(rule, snapshot, labels) { open(Page.Rule(rule.id, null)) } }
        OutlinedButton(onClick = { open(Page.Rule(null, RuleTarget(custom = existing.id))) }, enabled = library.rules.size < FilterLibrary.MAX_RULES,
            modifier = Modifier.fillMaxWidth()) { Text("Añadir regla") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (existing != null) OutlinedButton(onClick = { deleting = true }, enabled = !saving, modifier = Modifier.weight(1f)) { Text("Eliminar") }
        Button(onClick = {
            val now = System.currentTimeMillis()
            val filter = (existing ?: CustomFilter(newId, "", created = now)).copy(name = name.trim(), icon = icon, enabled = enabled, updated = now)
            save(library.copy(filters = library.filters.filterNot { it.id == filter.id } + filter),
                if (existing == null) "Filtro creado. Añádele reglas." else "Filtro guardado") {
                if (existing == null) { back(); open(Page.Filter(filter.id)) }
            }
        }, enabled = valid && !saving && (existing != null || library.filters.size < FilterLibrary.MAX_FILTERS), modifier = Modifier.weight(1f)) { Text("Guardar") }
    }
    if (existing != null) {
        val copyRules = library.rules.filter { it.target.custom == existing.id }
        OutlinedButton(onClick = {
            val now = System.currentTimeMillis()
            val copy = existing.copy(id = FilterLibrary.newId(), name = "Copia de ${existing.name}".take(40).trim(), created = now, updated = now)
            val rules = copyRules.map { it.copy(id = FilterLibrary.newId(), target = RuleTarget(custom = copy.id), version = 1, created = now, updated = now) }
            save(library.copy(filters = library.filters + copy, rules = library.rules + rules), "Filtro duplicado con sus reglas") {}
        }, enabled = !saving && library.filters.size < FilterLibrary.MAX_FILTERS && library.rules.size + copyRules.size <= FilterLibrary.MAX_RULES,
            modifier = Modifier.fillMaxWidth()) { Text("Duplicar filtro") }
    }
    if (deleting && existing != null) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text("¿Eliminar «${existing.name}»?") },
        text = { Text("Sus reglas no se borran: quedan pendientes de revisión para asignarlas a otro filtro o eliminarlas.") },
        confirmButton = { TextButton(onClick = { deleting = false
            save(library.copy(filters = library.filters.filterNot { it.id == existing.id }), "Filtro eliminado", back) }) { Text("Eliminar") } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancelar") } })
}

@Composable
private fun EntryRow(icon: String, title: String, summary: String, trailing: (@Composable () -> Unit)? = null, open: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Abrir $title", onClick = open),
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
