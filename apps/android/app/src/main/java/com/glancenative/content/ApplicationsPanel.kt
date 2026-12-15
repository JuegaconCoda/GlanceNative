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
import com.glancenative.R
import androidx.compose.ui.res.pluralStringResource
import androidx.annotation.StringRes

private val levelNames = listOf(R.string.level_0, R.string.level_1, R.string.level_2, R.string.level_3, R.string.level_4)
private val levelDescriptions = listOf<Int>(
    R.string.level_0_help,
    R.string.level_1_help,
    R.string.level_2_help,
    R.string.level_3_help,
    R.string.level_4_help,
)

@get:StringRes private val NoticePriority.label get() = when (this) {
    NoticePriority.NORMAL -> R.string.priority_normal
    NoticePriority.HIGH -> R.string.priority_high
    NoticePriority.SILENT -> R.string.priority_silent
}
@get:StringRes private val NoticePriority.description get() = when (this) {
    NoticePriority.NORMAL -> R.string.priority_normal_help
    NoticePriority.HIGH -> R.string.priority_high_help
    NoticePriority.SILENT -> R.string.priority_silent_help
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
        OutlinedTextField(query, { query = it.take(120) }, label = { Text(stringResource(R.string.apps_search)) },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        Segmented(listOf(stringResource(R.string.apps_configured_tab, configuredCount), stringResource(R.string.apps_available_tab)), if (configuredOnly) 0 else 1) { configuredOnly = it == 0 }
        run {
            if (sources.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (sources.failed && !configuredOnly) InlineNote(stringResource(R.string.apps_query_failed), Tone.Warning)
            if (limitReached && !configuredOnly) InlineNote(stringResource(R.string.apps_limit), Tone.Warning)
            if (!sources.loading && matches.isEmpty()) {
                if (query.isNotBlank()) EmptyState(stringResource(R.string.apps_no_match), stringResource(R.string.apps_no_match_text))
                else if (configuredOnly) EmptyState(stringResource(R.string.apps_none_configured), stringResource(R.string.apps_none_configured_text))
                else EmptyState(stringResource(R.string.apps_no_more), stringResource(R.string.apps_no_more_text))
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
                                    policy == null -> Tone.Neutral to stringResource(R.string.apps_not_configured)
                                    policy.level == ContentLevel.DISABLED -> Tone.Neutral to stringResource(R.string.apps_level_off)
                                    policy.transmit -> Tone.Ok to stringResource(R.string.apps_sending_g2)
                                    else -> Tone.Info to stringResource(R.string.apps_sending_off)
                                }
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        ToneGlyph(tone, size = 14.dp)
                                        Text(text, style = MaterialTheme.typography.bodySmall)
                                    }
                                    if (policy != null && policy.level != ContentLevel.DISABLED) Text("L${policy.level.ordinal} · ${stringResource(levelNames[policy.level.ordinal])}", style = MaterialTheme.typography.bodySmall)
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
        val name = duplicateNames[source] ?: sources.apps.firstOrNull { it.id == source }?.name ?: stringResource(R.string.apps_fallback_name)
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
    Disclosure(stringResource(R.string.apps_add_package)) {
        OutlinedTextField(input, { input = it.take(MAX_CONTENT_PACKAGE_LENGTH) }, label = { Text(stringResource(R.string.apps_exact_package)) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
        Button(enabled = validContentPackage(input) && (input in policies || policies.size < LocalContentSession.MAX_APPS),
            onClick = { selected = input; input = "" }) { Text(stringResource(R.string.apps_open_options)) }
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
    val description = if (pinned) stringResource(R.string.apps_unpin, label) else stringResource(R.string.apps_pin, label)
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
                if (policy != null) Text("L${policy.level.ordinal} · " + if (policy.transmit) stringResource(R.string.apps_sending_on) else stringResource(R.string.apps_sending_off),
                    color = Visual.muted, style = MaterialTheme.typography.labelMedium)
            }
        } }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (policy == null) {
                Text(stringResource(R.string.apps_add_intro))
                Button(onClick = { AppPolicies.configure(source, AppContentPolicy()); onAdded() }) { Text(stringResource(R.string.apps_add)) }
            } else {
                SettingToggle(stringResource(R.string.apps_show_g2), policy.transmit, policy.level != ContentLevel.DISABLED,
                    supporting = if (policy.level == ContentLevel.DISABLED) stringResource(R.string.apps_show_g2_note) else null) {
                    AppPolicies.configure(source, policy.copy(transmit = it))
                }
                SectionTitle(stringResource(R.string.apps_privacy))
                Column(Modifier.selectableGroup()) {
                    ContentLevel.entries.forEach { level ->
                        Row(Modifier.fillMaxWidth().heightIn(min = Visual.touch)
                            .selectable(policy.level == level, role = Role.RadioButton) { AppPolicies.configure(source, policy.copy(level = level)) }
                            .padding(vertical = 6.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RadioButton(policy.level == level, onClick = null, modifier = Modifier.padding(top = 2.dp))
                            Column(Modifier.weight(1f)) {
                                Text("L${level.ordinal} · ${stringResource(levelNames[level.ordinal])}", style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(levelDescriptions[level.ordinal]), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                HorizontalDivider(color = Visual.line)
                SectionTitle(stringResource(R.string.apps_context_icons))
                val selected = policy.contextFilters.sorted()
                OutlinedButton(onClick = { choosingContext = true }, enabled = policy.level != ContentLevel.DISABLED) {
                    val icon = (selected.singleOrNull() ?: ContextFilter.GENERAL).ui.icon
                    Icon(painterResource(icon), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (selected.isEmpty()) stringResource(R.string.context_automatic) else stringResource(R.string.apps_edit_filters, selected.size))
                }
                if (selected.isNotEmpty()) Text(selected.map { stringResource(it.ui.label) }.joinToString(" · "))
                HorizontalDivider(color = Visual.line)
                SectionTitle(stringResource(R.string.apps_priority))
                val priorities = NoticePriority.entries
                Segmented(priorities.map { stringResource(it.label) }, priorities.indexOf(policy.priority)) { AppPolicies.configurePriority(source, priorities[it]) }
                Text(stringResource(policy.priority.description), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
                Disclosure(stringResource(R.string.apps_advanced)) {
                    if (BuildConfig.ADVANCED_EXTRACTION) {
                        SettingToggle(stringResource(R.string.apps_extended_reading), policy.advanced, policy.level == ContentLevel.ALL_STANDARD_CONTENT,
                            supporting = stringResource(R.string.apps_extended_reading_note)) {
                            AppPolicies.configureAdvanced(source, it)
                        }
                    }
                    Text(source, color = Visual.muted, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { AppPolicies.remove(source); onDismiss() },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(stringResource(R.string.apps_remove)) }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } })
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
        title = { Text(stringResource(R.string.apps_context_icons)) },
        text = {
            Column {
                Text(if (draft.isEmpty()) stringResource(R.string.context_automatic) else pluralStringResource(R.plurals.context_selected, draft.size, draft.size), color = Visual.light)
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
                TextButton(onClick = { draft = emptySet() }, enabled = draft.isNotEmpty()) { Text(stringResource(R.string.context_restore_auto)) }
            }
        },
        confirmButton = { TextButton(onClick = { onApply(draft) }) { Text(stringResource(R.string.context_apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
