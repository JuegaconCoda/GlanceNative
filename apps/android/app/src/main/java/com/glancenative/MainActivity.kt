// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import com.glancenative.rules.FilterRulesScreen
import com.glancenative.rules.RuleReviewPrompt
import android.app.NotificationManager
import android.app.UiModeManager
import android.graphics.Color as AndroidColor
import androidx.annotation.StringRes
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.collectAsState
import com.glancenative.durable.PairingAdvanced
import com.glancenative.presentation.HudCustomizationHome
import com.glancenative.presentation.HudEditor
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.glancenative.notifications.IntelligenceNotificationListener
import com.glancenative.kit.NotificationSyncHooks
import com.glancenative.kit.AppHooks
import com.glancenative.kit.appContextDiagnostics
import com.glancenative.kit.appExtendedDiagnostics
import com.glancenative.content.ApplicationsPanel
import com.glancenative.content.AppPolicies
import com.glancenative.content.ExactPackageTool
import com.glancenative.durable.DailyConnectionCard
import com.glancenative.durable.DailyAuthorizationDraft
import com.glancenative.durable.DurableRuntime
import com.glancenative.durable.HabitualOverview
import com.glancenative.notifications.NotificationSession
import com.glancenative.notifications.NotificationState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// 19E.1: AppCompatActivity (was ComponentActivity) so the per-app language also applies below Android 13.
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationSyncHooks.initialize(this)
        ScreenProtection.apply(window)
        // Read the saved theme before the first frame (19A.1). Android 12+ also keeps it as the app night mode, so the
        // window and the system bars already start in the chosen theme.
        val initialTheme = ThemePreference.load(this)
        enableEdgeToEdge()
        setContent {
            val theme by ThemePreference.state.collectAsState()
            IntelligenceTheme(theme ?: initialTheme) {
                val dark = LocalDarkTheme.current
                LaunchedEffect(dark) {
                    val bars = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark }
                    enableEdgeToEdge(bars, bars)
                }
                CompanionScreen()
            }
        }
    }

    private fun chooseTheme(mode: ThemeMode) {
        ThemePreference.set(this, mode)
        if (Build.VERSION.SDK_INT >= 31) getSystemService(UiModeManager::class.java)?.setApplicationNightMode(when (mode) {
            ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
        })
    }

    /** 19E.1: AppCompat (below 13) or Android (13+) recreates this activity; the plugin reads the new language on its next poll. */
    private fun chooseLanguage(language: AppLanguage) {
        if (LanguagePreference.choice(this) != language) LanguagePreference.set(this, language)
    }

    private fun openListenerSettings(store: com.glancenative.notifications.NotificationStore, onError: (String) -> Unit) {
        NotificationSyncHooks.disconnected()
        store.setRecording(false)
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            onError(getString(R.string.access_no_settings_screen))
        }
    }

    private fun hasNotificationAccess(): Boolean = if (Build.VERSION.SDK_INT >= 27) {
        getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(
            ComponentName(this, IntelligenceNotificationListener::class.java),
        )
    } else {
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
    }

    @Composable
    private fun CompanionScreen() {
        val store = NotificationSession.store
        val state by store.state.collectAsStateWithLifecycle()
        val policies by AppPolicies.state.collectAsStateWithLifecycle()
        var protectScreen by remember { mutableStateOf(ScreenProtection.enabled(this)) }
        var livePreview by remember { mutableStateOf(false) }
        var screen by rememberSaveable { mutableStateOf(0) }
        // Ajustes sub-page (19A.1); saved by name so it survives rotation and theme recreation.
        var settingsPage by rememberSaveable { mutableStateOf<String?>(null) }
        val section = SettingsSection.parse(settingsPage)
        // 19B.1A: the pencil button and Personalización open the shared home ("home"), which leads to the editor ("editor").
        var hudScreen by rememberSaveable { mutableStateOf("") }
        val theme = ThemePreference.state.collectAsState().value ?: ThemeMode.SYSTEM
        fun navigate(index: Int) {
            livePreview = false
            screen = index
            settingsPage = null
        }
        BackHandler(enabled = screen == 3 && section != null) { settingsPage = settingsBack(section)?.name }
        var granted by remember { mutableStateOf(hasNotificationAccess()) }
        val channel by DurableRuntime.state.collectAsStateWithLifecycle()
        // Pending choices belong to the current configuration, even if the lazy list disposes its card.
        val authorization = remember(policies, granted, state.connected, channel.paired, channel.observeWanted, channel.storageError) {
            DailyAuthorizationDraft()
        }
        var settingsError by remember { mutableStateOf<String?>(null) }
        val listState = rememberLazyListState()
        LaunchedEffect(screen, settingsPage) { listState.scrollToItem(0) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            granted = hasNotificationAccess()
            if (!granted) { NotificationSyncHooks.disconnected(); store.setConnected(false) }
        }
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { livePreview = false }
        LaunchedEffect(Unit) {
            while (true) { delay(5_000); store.prune() }
        }

        var guideRequested by rememberSaveable { mutableStateOf(false) }
        val guideHidden by SetupGuidePreference.hidden.collectAsState()
        LaunchedEffect(Unit) { SetupGuidePreference.load(this@MainActivity) }
        var receiving by remember { mutableStateOf(false) }
        LaunchedEffect(channel.transmitting, screen) {
            receiving = false
            while (channel.transmitting && screen == 0) { receiving = withContext(Dispatchers.IO) { DurableRuntime.receivingRecently() }; delay(2_000) }
        }
        val setup = setupProgress(SetupInput(granted, policies.values, channel.paired, channel.transmitting, receiving))
        val tabs = listOf(stringResource(R.string.tab_home), stringResource(R.string.tab_apps), stringResource(R.string.tab_session), stringResource(R.string.settings_title))
        Scaffold(containerColor = Visual.background, floatingActionButton = {
            // Pencil button of Sesion (owner decision, 19A.1): opens the existing HUD editor directly.
            if (screen == 2) FloatingActionButton(onClick = { hudScreen = "home" }, containerColor = MaterialTheme.colorScheme.primaryContainer) {
                Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.hud_open_personalization))
            }
        }, bottomBar = {
            // Bottom-bar labels are capped at 1.3x so four tabs keep readable names; the content scales fully.
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = minOf(density.fontScale, 1.3f))) {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp) {
                tabs.forEachIndexed { index, label ->
                    NavigationBarItem(selected = screen == index, onClick = { navigate(index) },
                        icon = { if (index == 3) Icon(Icons.Outlined.Settings, contentDescription = null) else NavigationGlyph(index) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium) })
                }
            }
            }
        }) { insets ->
            Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = listState,
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                // Sesion keeps room at the end so the pencil button never covers its last controls.
                contentPadding = PaddingValues(start = Visual.gutter, end = Visual.gutter, top = Visual.gutter, bottom = if (screen == 2) 96.dp else 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Visual.gap),
            ) {
                item {
                    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                        if (screen == 0) PageHeading("GlanceNative")
                        else if (screen == 3 && section != null) SettingsBack(section) { settingsPage = null }
                        else PageHeading(tabs[screen], when (screen) {
                            1 -> stringResource(R.string.apps_subtitle)
                            2 -> stringResource(R.string.session_subtitle)
                            else -> stringResource(R.string.settings_subtitle)
                        })
                    }
                }
                // One attention banner for the missing Android access: Home shows it first; Diagnostics keeps the manage action.
                if (screen == 0 && !granted) item { AccessPanel(granted, connectionLabel(granted, state), settingsError) { openListenerSettings(store) { settingsError = it } } }
                if (screen == 0) {
                    // 19C: compact first-run guide from real state; hides itself when done or when the user hides it.
                    if ((!setup.complete && guideHidden != true) || guideRequested) item {
                        SetupGuideCard(setup, guideRequested, onAccess = { openListenerSettings(store) { settingsError = it } },
                            onApplications = { navigate(1) }, onSession = { navigate(2) },
                            onHide = { guideRequested = false; SetupGuidePreference.set(this@MainActivity, true) })
                    }
                    item { RuleReviewPrompt { hudScreen = "rule:$it" } }
                    item { HabitualOverview(true, false, {}, { navigate(1) }, { navigate(2) }, accessGranted = granted) }
                }
                if (screen == 1) {
                    item { ApplicationsPanel(policies) }
                    if (!AppHooks.available) item { ExactPackageTool() }
                }
                if (screen == 2) {
                    item { DailyConnectionCard(granted, authorization, onApplications = { navigate(1) }) }
                    item { HabitualOverview(false, livePreview, { livePreview = it }, { navigate(1) }, { navigate(2) },
                        onSettings = { navigate(3); settingsPage = SettingsSection.NOTIFICATIONS.name }) }
                }
                if (screen == 3 && section == null) item { SettingsRoot(theme) { settingsPage = it.name } }
                if (screen == 3 && section == SettingsSection.PERSONALIZATION) item {
                    Column(verticalArrangement = Arrangement.spacedBy(Visual.gap)) {
                        PersonalizationSettings(theme, ::chooseTheme) { hudScreen = "home" }
                    }
                }
                if (screen == 3 && section == SettingsSection.LANGUAGE) item {
                    // Kept as state: «System» may resolve to the language already shown, and then nothing is recreated.
                    var language by remember { mutableStateOf(LanguagePreference.choice(this@MainActivity)) }
                    val system = remember { effectiveLocale(AppLanguage.SYSTEM, LanguagePreference.systemTags(this@MainActivity)) }
                    LanguageSettings(language, effectiveLocale(language, listOf(system)), system) { chooseLanguage(it); language = it }
                }
                if (screen == 3 && section == SettingsSection.NOTIFICATIONS) item {
                    HabitualOverview(false, false, {}, { navigate(1) }, { navigate(2) }, notificationSettings = true)
                }
                if (screen == 3 && section == SettingsSection.DEVICES) {
                    item { DeviceStatus() }
                    item { PairingAdvanced(authorization) }
                }
                if (screen == 3 && section == SettingsSection.PRIVACY) item {
                    Column(verticalArrangement = Arrangement.spacedBy(Visual.gap)) {
                        PrivacySettings(protectScreen, { ScreenProtection.set(window, it); protectScreen = it }, { navigate(1) }) {
                            AccessPanel(granted, connectionLabel(granted, state), settingsError, state.connected) { openListenerSettings(store) { settingsError = it } }
                        }
                    }
                }
                if (screen == 3 && section == SettingsSection.ABOUT) item {
                    Column(verticalArrangement = Arrangement.spacedBy(Visual.gap)) { AboutSettings() }
                }
                // Ajustes -> Diagnostico: the former Diagnostico tab, unchanged.
                if (screen == 3 && section == SettingsSection.DIAGNOSTICS) {
                    item { TroubleshootingPanel { SetupGuidePreference.set(this@MainActivity, false); guideRequested = true; navigate(0) } }
                    item { Disclosure(stringResource(R.string.diagnostics_status_title), stringResource(R.string.diagnostics_status_summary)) {
                        DailyConnectionCard(granted)
                    } }
                    appContextDiagnostics(granted)
                    item { Disclosure(stringResource(R.string.diagnostics_preview_title), stringResource(R.string.diagnostics_preview_summary)) {
                        GlassesPreview(stringResource(R.string.diagnostics_preview_app), stringResource(R.string.diagnostics_preview_category), stringResource(R.string.diagnostics_preview_body), simulated = true,
                            expandedBody = stringResource(R.string.diagnostics_preview_expanded))
                        Text("Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT} · ${BuildConfig.VERSION_NAME}",
                            color = Visual.muted, style = MaterialTheme.typography.bodySmall)
                    } }
                    appExtendedDiagnostics(granted)
                    item { AccessPanel(granted, connectionLabel(granted, state), settingsError, state.connected) { openListenerSettings(store) { settingsError = it } } }
                }
            }
            }
        }
        // One HUD editor for the pencil button and for Ajustes -> Personalizacion (same stored library and state).
        when (hudScreen) {
            "home" -> HudCustomizationHome(close = { hudScreen = "" }, openEditor = { hudScreen = "editor" },
                openFilters = { hudScreen = "filters" })
            "editor" -> HudEditor { hudScreen = "home" }
        }
        // 19B.1B: «Reglas de filtros»; "rule:<id>" opens a rule from the review card, "icon:<glyph>" its pixel art.
        when {
            hudScreen == "filters" || hudScreen.startsWith("rule:") -> FilterRulesScreen(close = { hudScreen = "home" },
                openIconEditor = { hudScreen = "icon:$it" }, startRule = hudScreen.removePrefix("rule:").takeIf { hudScreen.startsWith("rule:") })
            hudScreen.startsWith("icon:") -> HudEditor(startIcon = hudScreen.removePrefix("icon:")) { hudScreen = "filters" }
        }
    }


}

@Composable
private fun AccessPanel(granted: Boolean, label: String, error: String?, connected: Boolean = false, open: () -> Unit) {
    Panel {
        SectionTitle(stringResource(R.string.access_title))
        StatusChip(label, if (granted && connected) Tone.Ok else if (granted) Tone.Info else Tone.Warning)
        if (!granted) InlineNote(stringResource(R.string.access_note), Tone.Info)
        if (granted) OutlinedButton(onClick = open, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.access_manage)) }
        else Button(onClick = open, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.access_open)) }
        error?.let { InlineNote(it, Tone.Error) }
    }
}

@StringRes
internal fun connectionLabelRes(granted: Boolean, state: NotificationState): Int = when {
    !granted -> R.string.access_off
    !state.connected -> R.string.access_waiting
    state.recording -> R.string.access_listener_observing
    else -> R.string.access_listener_connected
}

@Composable
internal fun connectionLabel(granted: Boolean, state: NotificationState): String = stringResource(connectionLabelRes(granted, state))

@Composable
internal fun SettingSwitch(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    SettingToggle(label, checked, enabled, onChange = onChange)
