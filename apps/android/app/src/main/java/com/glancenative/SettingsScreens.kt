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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
    SettingsSection.NOTIFICATIONS -> Icons.Outlined.Notifications
    SettingsSection.DEVICES -> Icons.Outlined.Phone
    SettingsSection.PRIVACY -> Icons.Outlined.Lock
    SettingsSection.DIAGNOSTICS -> Icons.Outlined.Build
    SettingsSection.REPORT -> Icons.Outlined.Warning
    SettingsSection.ABOUT -> Icons.Outlined.Info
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
        if (external) Text("Externo", color = Visual.muted, style = MaterialTheme.typography.labelMedium)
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
            val subtitle = if (section == SettingsSection.PERSONALIZATION) "Tema: ${theme.label} · editor del HUD · imagen de tus gafas"
                else section.description
            NavigationRow(section.icon(), section.title, subtitle, external = !section.page) {
                if (section.page) onOpen(section) else failed = !open(ExternalLinks.REPORT_PROBLEM)
            }
        }
        if (failed) InlineNote("No hay ninguna app para abrir el formulario. Dirección: ${ExternalLinks.REPORT_PROBLEM}", Tone.Warning)
    }
}

@Composable
internal fun SettingsBack(section: SettingsSection, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        TextButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("  Ajustes")
        }
        Text(section.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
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
                Text("Versión ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Text("Lleva tus notificaciones de Android, filtradas por ti, a las gafas Even G2. Proyecto independiente, sin " +
            "afiliación con Even Realities, en desarrollo previo a su primera versión pública.",
            style = MaterialTheme.typography.bodyMedium)
        HorizontalDivider(color = Visual.line)
        Text("Código abierto", style = MaterialTheme.typography.titleSmall)
        Text("Se publicará como software libre. La licencia y el enlace al código fuente se añadirán cuando estén formalizados.",
            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
        Text("Componentes de terceros: AndroidX, Jetpack Compose, Material 3 y Kotlin (Apache 2.0).",
            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
    }
    Panel {
        SectionTitle("Apoyar el proyecto")
        Text("GlanceNative es y seguirá siendo gratuita, sin funciones de pago ni publicidad. Si quieres, puedes apoyar " +
            "su desarrollo con una aportación voluntaria.", color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { failed = !open(ExternalLinks.SUPPORT_PROJECT) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, modifier = Modifier.size(18.dp)); Text("  Apoyar el proyecto")
        }
        if (failed) InlineNote("No hay ninguna app para abrir el enlace. Dirección: ${ExternalLinks.SUPPORT_PROJECT}", Tone.Warning)
    }
}
