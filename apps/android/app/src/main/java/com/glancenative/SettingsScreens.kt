package com.glancenative

import android.content.Intent
import android.widget.ImageView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glancenative.durable.DurableRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Phase 19A.1: Ajustes. Each section reuses the existing components; nothing here stores notification content. */
internal fun SettingsSection.icon(): ImageVector = when (this) {
    SettingsSection.PERSONALIZATION -> Icons.Outlined.Face
    SettingsSection.LANGUAGE -> LanguageIcon
    SettingsSection.NOTIFICATIONS -> Icons.Outlined.Notifications
    SettingsSection.DEVICES -> Icons.Outlined.Phone
    SettingsSection.PRIVACY -> Icons.Outlined.Lock
    SettingsSection.DIAGNOSTICS -> Icons.Outlined.Build
    SettingsSection.REPORT -> Icons.Outlined.Warning
    SettingsSection.ABOUT -> Icons.Outlined.Info
}

/** 19E.1: globe glyph of the Material «language» icon (Apache 2.0), built here because the core icon set lacks it. */
private val LanguageIcon: ImageVector by lazy {
    ImageVector.Builder("Language", 24.dp, 24.dp, 24f, 24f).addPath(PathParser().parsePathString(
        "M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM18.92,8h-2.95c-0.32,-1.25 -0.78,-2.45 -1.38,-3.56 " +
        "1.84,0.63 3.37,1.91 4.33,3.56zM12,4.04c0.83,1.2 1.48,2.53 1.91,3.96h-3.82c0.43,-1.43 1.08,-2.76 1.91,-3.96zM4.26,14C4.1,13.36 4,12.69 4,12" +
        "s0.1,-1.36 0.26,-2h3.38c-0.08,0.66 -0.14,1.32 -0.14,2 0,0.68 0.06,1.34 0.14,2L4.26,14zM5.08,16h2.95c0.32,1.25 0.78,2.45 1.38,3.56 " +
        "-1.84,-0.63 -3.37,-1.9 -4.33,-3.56zM8.03,8L5.08,8c0.96,-1.66 2.49,-2.93 4.33,-3.56C8.81,5.55 8.35,6.75 8.03,8zM12,19.96c-0.83,-1.2 " +
        "-1.48,-2.53 -1.91,-3.96h3.82c-0.43,1.43 -1.08,2.76 -1.91,3.96zM14.34,14L9.66,14c-0.09,-0.66 -0.16,-1.32 -0.16,-2 0,-0.68 0.07,-1.35 " +
        "0.16,-2h4.68c0.09,0.65 0.16,1.32 0.16,2 0,0.68 -0.07,1.34 -0.16,2zM14.59,19.56c0.6,-1.11 1.06,-2.31 1.38,-3.56h2.95c-0.96,1.65 -2.49,2.93 " +
        "-4.33,3.56zM16.36,14c0.08,-0.66 0.14,-1.32 0.14,-2 0,-0.68 -0.06,-1.34 -0.14,-2h3.38c0.16,0.64 0.26,1.31 0.26,2s-0.1,1.36 -0.26,2h-3.38z"
    ).toNodes(), fill = SolidColor(Color.Black)).build()
}

/** Opens a fixed external address in the browser; returns false (instead of crashing) when nothing can open it. */
@Composable
internal fun rememberExternalOpener(): (String) -> Boolean {
    val context = LocalContext.current
    return { url ->
        ExternalLinks.open(url) {
            context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
        }
    }
}

@Composable
private fun NavigationRow(icon: ImageVector, title: String, subtitle: String, external: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, contentDescription = null, tint = Visual.green, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        }
        if (external) Text(stringResource(R.string.settings_external), color = Visual.muted, style = MaterialTheme.typography.labelMedium)
        else Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = Visual.muted)
    }
}

@Composable
internal fun SettingsRoot(theme: ThemeMode, onOpen: (SettingsSection) -> Unit) {
    val open = rememberExternalOpener()
    var failed by remember { mutableStateOf(false) }
    Panel {
        SettingsSection.entries.forEachIndexed { index, section ->
            if (index > 0) HorizontalDivider(color = Visual.line)
            val subtitle = if (section == SettingsSection.PERSONALIZATION) stringResource(R.string.settings_personalization_summary, theme.label)
                else stringResource(section.description)
            NavigationRow(section.icon(), stringResource(section.title), subtitle, external = !section.page) {
                if (section.page) onOpen(section) else failed = !open(ExternalLinks.REPORT_PROBLEM)
            }
        }
        if (failed) InlineNote(stringResource(R.string.settings_report_unavailable, ExternalLinks.REPORT_PROBLEM), Tone.Warning)
    }
}

@Composable
internal fun SettingsBack(section: SettingsSection, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        TextButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("  " + stringResource(R.string.settings_title))
        }
        Text(stringResource(section.title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
internal fun PersonalizationSettings(theme: ThemeMode, onTheme: (ThemeMode) -> Unit, onHudEditor: () -> Unit) {
    Panel {
        SectionTitle("Tema de la aplicación")
        Column(Modifier.selectableGroup()) {
            ThemeMode.entries.forEach { mode ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected = theme == mode, role = Role.RadioButton, onClick = { onTheme(mode) }),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = theme == mode, onClick = null, modifier = Modifier.padding(end = 12.dp))
                    Text(mode.label)
                }
            }
        }
        Text("El verde de GlanceNative se mantiene en ambos temas.", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    }
    Panel {
        SectionTitle("HUD y reglas de filtros")
        Text("Personalización del HUD (distribución, plantillas e iconos pixel-art) y Reglas de filtros (tus reglas y filtros propios). Es el mismo acceso del botón de lápiz de Sesión.",
            color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onHudEditor, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(18.dp)); Text("  Abrir personalización")
        }
    }
    Panel {
        SectionTitle("Detalle y movimiento en las G2")
        Text("Detalle (Compacta, Ampliada o Automática) y «Reducir movimiento» los guarda el plugin de GlanceNative en " +
            "Even App. Cámbialos en la página del plugin: así se respetan tal como los elegiste.",
            color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
    }
    GlassesPictureSettings()
    Panel {
        SectionTitle("Indicadores de batería")
        PhoneBatterySetting()
        Text("La batería de las G2 y la del anillo R1 la muestra el plugin cuando Even App la ofrece.",
            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun PhoneBatterySetting() {
    val channel by DurableRuntime.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    SettingToggle("Mostrar batería del móvil", channel.showPhoneBattery, enabled = !channel.storageError,
        supporting = "Se envía a las G2 junto con los avisos autorizados.") { shown ->
        scope.launch(Dispatchers.IO) { DurableRuntime.setPhoneBattery(shown) }
    }
}

@Composable
internal fun DeviceStatus() {
    val channel by DurableRuntime.state.collectAsStateWithLifecycle()
    Panel {
        SectionTitle("Even G2")
        StatusChip(if (channel.transmitting) "Conexión habitual activa" else if (channel.transmitWanted) "Esperando a Even App" else "Conexión habitual apagada",
            if (channel.transmitting) Tone.Ok else Tone.Neutral)
        Text(if (channel.paired) "Vínculo guardado en este móvil" else "Sin vínculo", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        Text("La conexión diaria se activa y se detiene desde Sesión.", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun PrivacySettings(protectScreen: Boolean, onProtect: (Boolean) -> Unit, onApplications: () -> Unit, accessPanel: @Composable () -> Unit) {
    Panel {
        SectionTitle("Niveles de cada aplicación")
        Text("Ninguna app está autorizada por defecto. Cada una tiene su nivel, que eliges en Aplicaciones:", color = Visual.muted)
        for ((level, text) in listOf(
            "L0" to "No se lee: el aviso se descarta antes de leer su contenido.",
            "L1" to "Solo que hay un aviso y de qué app.",
            "L2" to "Además, el título.",
            "L3" to "Título y texto.",
            "L4" to "Los campos estándar del aviso (texto ampliado, líneas, resumen) y, si activas «Lectura ampliada» para esa app, el texto público que muestra en pantalla.")) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(level, style = MaterialTheme.typography.titleSmall, color = Visual.green)
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Button(onClick = onApplications, modifier = Modifier.fillMaxWidth()) { Text("Gestionar aplicaciones") }
    }
    Panel {
        SectionTitle("Procesamiento local")
        Text("Los avisos se procesan en este teléfono y solo viven en memoria. La app no se conecta a Internet: entrega el " +
            "contenido autorizado al plugin de Even App por un canal local firmado. La política de privacidad se publicará " +
            "con la versión pública.", color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
        SettingToggle("Proteger contenido de pantalla", protectScreen,
            supporting = "Puede bloquear capturas, grabaciones y compartición de esta app.", onChange = onProtect)
    }
    accessPanel()
}

@Composable
internal fun AboutSettings() {
    val context = LocalContext.current
    val open = rememberExternalOpener()
    var failed by remember { mutableStateOf(false) }
    val label = remember { context.applicationInfo.loadLabel(context.packageManager).toString() }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AndroidView(factory = { ImageView(it).apply {
                setImageDrawable(it.packageManager.getApplicationIcon(it.packageName))
                importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
            } }, modifier = Modifier.size(56.dp))
            Column {
                Text(label, style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(stringResource(R.string.about_summary),
            style = MaterialTheme.typography.bodyMedium)
        HorizontalDivider(color = Visual.line)
        Text(stringResource(R.string.about_open_source), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.about_open_source_body),
            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.about_third_party),
            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    }
    Panel {
        SectionTitle(stringResource(R.string.about_support_title))
        Text(stringResource(R.string.about_support_body), color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { failed = !open(ExternalLinks.SUPPORT_PROJECT) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, modifier = Modifier.size(18.dp)); Text("  " + stringResource(R.string.about_support_button))
        }
        if (failed) InlineNote(stringResource(R.string.about_support_unavailable, ExternalLinks.SUPPORT_PROJECT), Tone.Warning)
    }
}

/** 19E.1: Ajustes -> Idioma. Choosing recreates the activity; saveable state (tab and this page) is kept. */
@Composable
internal fun LanguageSettings(current: AppLanguage, effective: String, system: String, onChoose: (AppLanguage) -> Unit) {
    Panel {
        SectionTitle(stringResource(R.string.language_section))
        // What «System» resolves to on this phone, whatever is chosen now (Q2: other languages fall back to English).
        val systemName = stringResource(if (system == "es") R.string.language_spanish else R.string.language_english)
        Column(Modifier.selectableGroup()) {
            for (language in AppLanguage.entries) {
                val label = when (language) {
                    AppLanguage.SYSTEM -> stringResource(R.string.language_system_current, systemName)
                    AppLanguage.SPANISH -> stringResource(R.string.language_spanish)
                    AppLanguage.ENGLISH -> stringResource(R.string.language_english)
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected = current == language, role = Role.RadioButton, onClick = { if (current != language) onChoose(language) }),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = current == language, onClick = null, modifier = Modifier.padding(end = 12.dp))
                    Text(label)
                }
            }
        }
        Text(stringResource(R.string.language_glasses), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.language_other_fallback), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        if (effective == "en") InlineNote(stringResource(R.string.language_partial), Tone.Info)
    }
}
