package com.glancenative.content

import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glancenative.BuildConfig
import com.glancenative.Disclosure
import com.glancenative.EmptyState
import com.glancenative.InlineNote
import com.glancenative.PinGlyph
import com.glancenative.SectionTitle
import com.glancenative.Segmented
import com.glancenative.SettingToggle
import com.glancenative.Tone
import com.glancenative.ToneGlyph
import com.glancenative.Panel
import com.glancenative.StatusPill
import com.glancenative.Visual
import com.glancenative.context.ContextFilter
import com.glancenative.context.ui
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

private val levelNames = listOf("Desactivada", "Solo aviso", "Solo título", "Título y texto", "Campos estándar")
private val levelDescriptions = listOf(
    "La aplicación queda excluida.",
    "Muestra el origen y un aviso genérico.",
    "Añade el título de la notificación.",
    "Añade el título y el texto principal.",
    "Incluye campos como texto ampliado y líneas adicionales.",
)

private val NoticePriority.label get() = when (this) {
    NoticePriority.NORMAL -> "Normal"
    NoticePriority.HIGH -> "Prioritaria"
    NoticePriority.SILENT -> "Silenciosa"
}
private val NoticePriority.description get() = when (this) {
    NoticePriority.NORMAL -> "Muestra sus avisos temporales en el turno habitual."
    NoticePriority.HIGH -> "Adelanta sus avisos pendientes en las G2."
    NoticePriority.SILENT -> "Omite las burbujas. Sus avisos pueden fijarse."
}

private data class VisibleSource(val id: String, val name: String)
private data class SourceIndex(val apps: List<VisibleSource> = emptyList(), val loading: Boolean = true, val failed: Boolean = false)

@Suppress("DEPRECATION")
private fun Context.findSources(configured: Set<String>): SourceIndex {
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    var failed = false
    val visible = try {
        packageManager.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName }.filter(::validContentPackage)
    } catch (_: SecurityException) {
        failed = true
        emptyList()
    }
    val comparator = Collator.getInstance().apply { strength = Collator.PRIMARY }
    val entries = (visible + configured).distinct().map { id ->
        val name = verifiedAppLabel(id) ?: id
        VisibleSource(id, name)
    }.sortedWith(compareBy(comparator, VisibleSource::name).thenBy(VisibleSource::id))
    return SourceIndex(entries, loading = false, failed = failed)
}

@Composable
internal fun ApplicationsPanel(policies: Map<String, AppContentPolicy>) {
    val context = LocalContext.current
    val manager = context.packageManager
    val locales = LocalConfiguration.current.locales.toLanguageTags()
    val icons = remember(manager) { LruCache<String, Bitmap>(48) }
    val sources by produceState(SourceIndex(), manager, policies.keys, locales) {
        value = withContext(Dispatchers.IO) { context.findSources(policies.keys) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var configuredOnly by rememberSaveable { mutableStateOf(true) }
    var selected by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { selected = null }
    val duplicateNames = remember(sources.apps) {
        sources.apps.groupBy { it.name.lowercase(Locale.ROOT) }.values.filter { it.size > 1 }
            .flatMap { group -> group.mapIndexed { index, app -> app.id to (app.name + " · " + (index + 1)) } }.toMap()
    }
    val matches = sources.apps.filter { (it.id in policies) == configuredOnly && it.name.contains(query.trim(), ignoreCase = true) }
        .let { list -> if (configuredOnly) list.sortedByDescending { policies[it.id]?.pinned == true } else list }
    val configuredCount = sources.apps.count { it.id in policies }
    val limitReached = policies.size >= LocalContentSession.MAX_APPS

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Visual.gap)) {
        OutlinedTextField(query, { query = it.take(120) }, label = { Text("Buscar por nombre") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        Segmented(listOf("Configuradas ($configuredCount)", "Disponibles"), if (configuredOnly) 0 else 1) { configuredOnly = it == 0 }
        run {
            if (sources.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (sources.failed && !configuredOnly) InlineNote("Android no pudo consultar las apps visibles. Usa Diagnóstico para añadir un paquete.", Tone.Warning)
            if (limitReached && !configuredOnly) InlineNote("Has alcanzado el máximo de aplicaciones configuradas.", Tone.Warning)
            if (!sources.loading && matches.isEmpty()) {
                if (query.isNotBlank()) EmptyState("Sin coincidencias", "Prueba con otro nombre.")
                else if (configuredOnly) EmptyState("Aún no tienes aplicaciones configuradas", "Elige una en Disponibles.")
                else EmptyState("No hay más aplicaciones", "Android no muestra más aplicaciones disponibles.")
            }
            if (matches.isNotEmpty()) Panel {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(matches, key = VisibleSource::id) { app ->
                        val policy = policies[app.id]
                        val label = duplicateNames[app.id] ?: app.name
                        ListItem(
                            headlineContent = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                val (tone, text) = when {
                                    policy == null -> Tone.Neutral to "Sin configurar"
                                    policy.level == ContentLevel.DISABLED -> Tone.Neutral to "L0 · Desactivada"
                                    policy.transmit -> Tone.Ok to "Envío a las G2"
                                    else -> Tone.Info to "Envío apagado"
                                }
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        ToneGlyph(tone, size = 14.dp)
                                        Text(text, style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (policy != null && policy.level != ContentLevel.DISABLED) Text("L${policy.level.ordinal} · ${levelNames[policy.level.ordinal]}", style = MaterialTheme.typography.bodySmall)
                                }
                            },
                            leadingContent = { ApplicationIcon(manager, app.id, icons) },
                            trailingContent = { if (policy != null) SourcePinButton(label, policy.pinned) {
                                scope.launch(Dispatchers.IO) { AppPolicies.togglePin(app.id) }
                            } },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clip(Visual.inset).clickable(enabled = policy != null || !limitReached, role = Role.Button) { selected = app.id },
                        )
                        if (app != matches.last()) HorizontalDivider(Modifier.padding(start = 72.dp), color = Visual.line)
                    }
                }
            }
        }
    }
    selected?.let { source ->
        val name = duplicateNames[source] ?: sources.apps.firstOrNull { it.id == source }?.name ?: "Aplicación"
        SourceOptions(source, name, policies[source], manager, icons,
            onDismiss = { selected = null }, onAdded = { configuredOnly = true; query = "" })
    }

}

@Composable
internal fun ExactPackageTool() {
    val context = LocalContext.current
    val manager = context.packageManager
    val icons = remember(manager) { LruCache<String, Bitmap>(4) }
    val policies by AppPolicies.state.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<String?>(null) }
    Disclosure("Añadir por paquete") {
        OutlinedTextField(input, { input = it.take(MAX_CONTENT_PACKAGE_LENGTH) }, label = { Text("Paquete exacto") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
        Button(enabled = validContentPackage(input) && (input in policies || policies.size < LocalContentSession.MAX_APPS),
            onClick = { selected = input; input = "" }) { Text("Abrir opciones") }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { selected = null }
    selected?.let { source ->
        val name by produceState(source, manager, source) {
            value = withContext(Dispatchers.IO) { context.verifiedAppLabel(source) ?: source }
        }
        SourceOptions(source, name, policies[source], manager, icons, { selected = null }, {})
    }
}

@Composable
private fun SourcePinButton(label: String, pinned: Boolean, onClick: () -> Unit) {
    val description = if (pinned) "Desfijar $label en las G2" else "Fijar $label en las G2"
    Box(
        Modifier.size(Visual.touch).clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(36.dp).background(
            if (pinned) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, CircleShape,
        ), contentAlignment = Alignment.Center) {
            PinGlyph(pinned, if (pinned) MaterialTheme.colorScheme.onPrimaryContainer else Visual.muted)
        }
    }
}

@Composable
internal fun ApplicationIcon(manager: PackageManager, source: String, icons: LruCache<String, Bitmap>) {
    val icon by produceState(icons.get(source), manager, source) {
        if (value == null) value = withContext(Dispatchers.IO) {
            try {
                manager.getApplicationIcon(source).toBitmap(width = 96, height = 96).also { icons.put(source, it) }
            } catch (_: PackageManager.NameNotFoundException) { null }
            catch (_: RuntimeException) { null }
        }
    }
    Box(Modifier.size(42.dp).clip(CircleShape).background(Visual.surface), contentAlignment = Alignment.Center) {
        val bitmap = icon
        if (bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.size(34.dp))
        else Text("App", style = MaterialTheme.typography.labelMedium, color = Visual.muted)
    }
}

@Composable
private fun SourceOptions(source: String, label: String, policy: AppContentPolicy?, manager: PackageManager,
    icons: LruCache<String, Bitmap>, onDismiss: () -> Unit, onAdded: () -> Unit) {
    val scope = rememberCoroutineScope()
    var choosingContext by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 520.dp).fillMaxWidth(),
        title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ApplicationIcon(manager, source, icons)
            Column(Modifier.weight(1f)) {
                Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (policy != null) Text("L${policy.level.ordinal} · " + if (policy.transmit) "Envío activo" else "Envío apagado",
                    color = Visual.muted, style = MaterialTheme.typography.labelMedium)
            }
        } }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (policy == null) {
                Text("Después de añadirla, elige su nivel de privacidad y activa «Mostrar en las G2» si quieres enviarlas.")
                Button(onClick = { AppPolicies.configure(source, AppContentPolicy()); onAdded() }) { Text("Añadir aplicación") }
            } else {
                SettingToggle("Mostrar en las G2", policy.transmit, policy.level != ContentLevel.DISABLED,
                    supporting = if (policy.level == ContentLevel.DISABLED) "Elige un nivel de privacidad para activarlo." else null) {
                    AppPolicies.configure(source, policy.copy(transmit = it))
                }
                SectionTitle("Privacidad")
                Column(Modifier.selectableGroup()) {
                    ContentLevel.entries.forEach { level ->
                        Row(Modifier.fillMaxWidth().heightIn(min = Visual.touch)
                            .selectable(policy.level == level, role = Role.RadioButton) { AppPolicies.configure(source, policy.copy(level = level)) }
                            .padding(vertical = 6.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RadioButton(policy.level == level, onClick = null, modifier = Modifier.padding(top = 2.dp))
                            Column(Modifier.weight(1f)) {
                                Text("L${level.ordinal} · ${levelNames[level.ordinal]}", style = MaterialTheme.typography.bodyLarge)
                                Text(levelDescriptions[level.ordinal], color = Visual.muted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                HorizontalDivider(color = Visual.line)
                SectionTitle("Contexto e iconos")
                val selected = policy.contextFilters.sorted()
                OutlinedButton(onClick = { choosingContext = true }, enabled = policy.level != ContentLevel.DISABLED) {
                    val icon = (selected.singleOrNull() ?: ContextFilter.GENERAL).ui.icon
                    Icon(painterResource(icon), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (selected.isEmpty()) "Automático" else "Editar filtros (${selected.size})")
                }
                if (selected.isNotEmpty()) Text(selected.map { stringResource(it.ui.label) }.joinToString(" · "))
                HorizontalDivider(color = Visual.line)
                SectionTitle("Prioridad de avisos")
                val priorities = NoticePriority.entries
                Segmented(priorities.map { it.label }, priorities.indexOf(policy.priority)) { AppPolicies.configurePriority(source, priorities[it]) }
                Text(policy.priority.description, color = Visual.muted, style = MaterialTheme.typography.bodySmall)
                Disclosure("Opciones avanzadas") {
                    if (BuildConfig.ADVANCED_EXTRACTION) {
                        SettingToggle("Lectura ampliada · nivel 4", policy.advanced, policy.level == ContentLevel.ALL_STANDARD_CONTENT,
                            supporting = "Lee el último mensaje estructurado y texto de vistas públicas con el permiso L4.") {
                            AppPolicies.configureAdvanced(source, it)
                        }
                    }
                    Text(source, color = Visual.muted, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { AppPolicies.remove(source); onDismiss() },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Quitar de GlanceNative") }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } })
    if (choosingContext && policy != null) ContextFiltersDialog(policy.contextFilters,
        onDismiss = { choosingContext = false },
        onApply = { applied ->
            choosingContext = false
            scope.launch(Dispatchers.IO) { AppPolicies.configureContextFilters(source, applied) }
        })
}

@Composable
private fun ContextFiltersDialog(configured: Set<ContextFilter>, onDismiss: () -> Unit, onApply: (Set<ContextFilter>) -> Unit) {
    var draft by remember { mutableStateOf(configured) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Contexto e iconos") },
        text = {
            Column {
                Text(if (draft.isEmpty()) "Automático" else "${draft.size} filtros seleccionados", color = Visual.light)
                Column(Modifier.heightIn(max = 310.dp).verticalScroll(rememberScrollState())) {
                    ContextFilter.entries.forEach { filter ->
                        val checked = filter in draft
                        Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                            draft = if (it) draft + filter else draft - filter
                        }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(painterResource(filter.ui.icon), null, Modifier.size(24.dp),
                                tint = if (checked) Visual.light else Visual.muted)
                            Text(stringResource(filter.ui.label), Modifier.weight(1f))
                            Checkbox(checked, onCheckedChange = null)
                        }
                    }
                }
                TextButton(onClick = { draft = emptySet() }, enabled = draft.isNotEmpty()) { Text("Restaurar Automático") }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft) }) { Text("Aplicar filtros") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
