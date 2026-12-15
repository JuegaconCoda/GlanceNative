package com.glancenative.durable

import com.glancenative.rules.UserFilters
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.BatteryManager
import android.os.PersistableBundle
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import com.glancenative.content.*
import com.glancenative.context.ContextDiagnostic
import com.glancenative.context.AndroidContextSignals
import com.glancenative.context.ContextSignals
import com.glancenative.kit.AppHooks
import com.glancenative.notifications.IntelligenceNotificationListener
import com.glancenative.notifications.NotificationSession
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.ref.WeakReference
import com.glancenative.advanced.*
import com.glancenative.BuildConfig

internal data class DurableUiState(
    val paired: Boolean = false, val observeWanted: Boolean = false, val transmitWanted: Boolean = false,
    val observing: Boolean = false, val transmitting: Boolean = false, val events: Long = 0,
    val acknowledged: Long = 0, val responses: Int = 0, val displaced: Long = 0,
    val message: String = "Conexión habitual apagada", val storageError: Boolean = false,
    val localPortChangeEligible: Boolean = false, val allowLocalPortChanges: Boolean = false,
    val mainMode: MainDisplayMode = MainDisplayMode.PINNED_ONLY, val showPhoneBattery: Boolean = false,
    val manualActivation: Boolean = false,
) { override fun toString() = "DurableUiState(content withheld)" }

/** NLS owns transport lifecycle. Development view work uses a private worker, never a transport service or permission grant. */
internal object DurableRuntime {
    val state = MutableStateFlow(DurableUiState())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var app = WeakReference<Context>(null)
    private var store: AndroidDurableStore? = null
    private var session: LocalContentSession? = null
    private var server: DurableServer? = null
    private var lastHttp = DurableHttpStats()
    private var binding: Job? = null
    private var contextCleanup: Job? = null
    private var contextCleanupAt = Long.MAX_VALUE
    private class RestRefresh(val key: String, val occurrence: NoticeOccurrence, val at: Long) {
        var job: Job? = null
        var started = false
    }
    private val restRefreshes = mutableMapOf<String, RestRefresh>()
    private var generation = 0
    private var configured = emptyMap<String, AppContentPolicy>()
    private var gap = false
    private var bubbleSeconds = PinnedPresentation.DEFAULT_SECONDS
    // Phone battery read for the snapshot, reused for 60 s. Only touched under this monitor.
    private val phoneBattery = ExpiringReading<Int>(60_000L) { SystemClock.elapsedRealtime() }
    // Only read and written under this monitor (from snapshot); the cache itself holds no lock.
    private val appLabels = AppLabelCache<Pair<String, AppLabelOwner?>>({ SystemClock.elapsedRealtime() })
    private var initializing = false
    private var listener = WeakReference<NotificationListenerService>(null)
    private var extraction: ExtractionQueue<Reading>? = null
    private var extractor: AdvancedExtractor? = null
    private val policyRevisions = mutableMapOf<String, Long>()
    private var policyRevision = 0L
    private data class Reading(val source: String, val key: String, val posted: Long, val removed: Boolean,
        val policyRevision: Long, val input: ContentInput?, val reconstructed: Boolean,
        val groupSummary: Boolean, val groupKey: String?, val labelOwner: AppLabelOwner?,
        val readContextSignals: () -> ContextSignals, val callbackElapsedMs: Long)
    private fun access(): Boolean { return try {
        val context = app.get() ?: return false
        if (Build.VERSION.SDK_INT >= 27) context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(
            ComponentName(context, IntelligenceNotificationListener::class.java))
        else context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    } catch (_: RuntimeException) { false } }
    private fun saved() = checkNotNull(store).read()
    private fun DurableState.portUi() = state.value.copy(
        localPortChangeEligible = canChooseLocalPortChanges,
        allowLocalPortChanges = allowLocalPortChanges, mainMode = mainMode, showPhoneBattery = showPhoneBattery)
    private fun legacyIdle() = AppHooks.isIdle()

    fun initialize(context: Context) {
        val owned: Int
        val loaded: DurableState
        synchronized(this) {
            if (store != null || initializing) return
            initializing = true; app = WeakReference(context.applicationContext); store = AndroidDurableStore(context.applicationContext)
            UserFilters.load(context.applicationContext)
            UserFilters.onChange = { rulesChanged() }
            owned = ++generation
            loaded = try { saved() } catch (_: Exception) {
                initializing = false; state.value = DurableUiState(message = "No se pudo verificar el almacenamiento. Desvincula para restablecerlo.", storageError = true); return
            }
        }
        // Never acquire the legacy content monitor while holding the runtime monitor.
        AppPolicies.restorePolicies(loaded.policies)
        synchronized(this) {
            initializing = false
            if (generation != owned) return
            state.value = DurableUiState(paired = loaded.pair != null, observeWanted = loaded.observe, transmitWanted = loaded.transmit)
            state.value = loaded.portUi()
            if (loaded.observe && access() && NotificationSession.store.state.value.connected && legacyIdle()) activate(loaded, true)
        }
    }
    fun connected(context: Context) {
        if (context is NotificationListenerService) listener = WeakReference(context)
        initialize(context)
        synchronized(this) {
            if (initializing || state.value.storageError || state.value.observing) return
            try { val current = saved(); if (current.observe && access() && legacyIdle()) activate(current, true) }
            catch (_: Exception) { failStorage() }
        }
    }
    @Synchronized fun disconnected(system: Boolean) {
        listener.clear()
        if (store == null) return
        if (!system || !access()) userStop()
        else { stopRunning(); state.value = state.value.copy(message = "Listener desconectado; se restaurará el modo autorizado cuando Android lo conecte") }
    }
    private fun stopRunning() {
        generation++; binding?.cancel(); binding = null
        AppHooks.stopNavigationTrace()
        contextCleanup?.cancel(); contextCleanup = null; contextCleanupAt = Long.MAX_VALUE
        restRefreshes.values.forEach { it.job?.cancel() }; restRefreshes.clear()
        extraction?.close(); extraction = null; extractor?.close(); extractor = null
        policyRevisions.clear()
        policyRevision = 0L
        state.value = state.value.copy(observing = false, transmitting = false)
        server?.let { lastHttp = it.diagnostics(); it.close() }; server = null; session?.close(); session = null
        phoneBattery.clear()
        AppHooks.stopPublishers(app.get())
    }
    private fun failStorage() {
        stopRunning()
        state.value = state.value.copy(observeWanted = false, transmitWanted = false, storageError = true,
            message = "No se pudo verificar/guardar la configuración. Conexión detenida.")
    }
    @Synchronized fun userStop() {
        stopRunning()
        if (store == null) return
        try {
            // The user's Stop must survive even a transient read/decryption failure below.
            store!!.revokeContinuation()
            val current = saved(); store!!.write(current.copy(observe = false, transmit = false))
            state.value = DurableUiState(paired = current.pair != null, message = "Conexión detenida; vínculo conservado")
            state.value = current.portUi()
        } catch (_: Exception) { failStorage() }
    }
    // AppPolicies owns the policy monitor before entering this one.
    @Synchronized fun configurationChanged(source: String, before: Map<String, AppContentPolicy>, policies: Map<String, AppContentPolicy>,
        apply: () -> Unit) {
        val localStore = store
        if (localStore == null || state.value.storageError) { apply(); return }
        try {
            val next = policies[source]
            val old = before[source]?.takeIf { it.transmit }
            val admitted = next?.takeIf { it.transmit }
            val changed = old != admitted
            val keep = access() && legacyIdle() && (!state.value.observing || configured == before)
            if (!keep) userStop()
            if (state.value.storageError) { apply(); return }
            if (changed) {
                server?.invalidateSnapshots()
                AppHooks.invalidateNavigationSnapshot()
            }
            // Keep the same authenticated endpoint, including when its last source is revoked.
            val observing = synchronized(localStore) {
                val current = saved()
                val observe = current.observe && (current.transmit || policies.values.any { it.level != ContentLevel.DISABLED })
                localStore.write(current.copy(policies = policies, observe = observe))
                observe
            }
            if (!observing && state.value.observing) {
                stopRunning()
                state.value = state.value.copy(observeWanted = false, message = "Conexión habitual apagada")
            }
            apply()
            configured = policies
            if (changed) session?.let { live ->
                if (admitted != null && (admitted.differsOnlyInPresentation(old) || admitted.differsOnlyInRecognition(old))) {
                    live.updatePolicy(source, admitted)
                    scheduleContextCleanup(live, generation)
                    return@let
                }
                if (admitted == null) policyRevisions.remove(source) else policyRevisions[source] = ++policyRevision
                restRefreshes.remove(source)?.job?.cancel()
                extraction?.discardSource(source)
                live.updatePolicy(source, admitted)
                if (admitted != null) refreshActive(setOf(source), generation)
            }
        } catch (_: Exception) {
            userStop()
            failStorage()
        }
    }
    /** 19B.1B: a rule edit applies at once to the notices already on the HUD. */
    @Synchronized fun rulesChanged() {
        session?.rulesChanged()
        server?.invalidateSnapshots()
    }
    @Synchronized fun setMainMode(mode: MainDisplayMode) = updateDisplayPreferences { it.copy(mainMode = mode) }
    @Synchronized fun setPhoneBattery(shown: Boolean) = updateDisplayPreferences { it.copy(showPhoneBattery = shown) }

    private fun updateDisplayPreferences(change: (DurableState) -> DurableState) {
        val localStore = store ?: return
        if (state.value.storageError) return
        try {
            val next = synchronized(localStore) {
                val current = saved()
                val next = change(current)
                if (next == current) return
                localStore.write(next)
                next
            }
            phoneBattery.clear()
            session?.setMainMode(next.mainMode)
            server?.invalidateSnapshots()
            state.value = next.portUi()
        } catch (_: Exception) { failStorage() }
    }
    /** Native explicit trust choice. Always stop first; never grant observation or transmission here. */
    @Synchronized fun setLocalPortChanges(allowed: Boolean) {
        if (store == null || state.value.storageError) return
        if (allowed && !state.value.localPortChangeEligible) return
        userStop()
        if (state.value.storageError) return
        try {
            val current = saved()
            if (allowed && !current.canChooseLocalPortChanges) return
            val next = current.withPortChoice(allowed).copy(observe = false, transmit = false)
            store!!.write(next)
            state.value = next.portUi().copy(message = "Preferencia guardada; canal detenido. Autoriza y activa de nuevo cuando quieras usarlo.")
        } catch (_: Exception) { failStorage() }
    }
    @Synchronized fun createPair() {
        if (store == null || state.value.storageError) return
        try {
            if (saved().pair != null) return
            userStop()
            if (state.value.storageError) return
            // The store fixed this identity from the real package name when it was built; never re-derived here.
            val official = (store ?: return).official
            val next = saved().copy(pair = DurablePair.create(official), origin = null, observe = false, transmit = false).withPortDefault()
            store!!.write(next)
            state.value = next.portUi().copy(paired = true, message = "Vínculo creado. Copia su código una vez al plugin.")
        } catch (_: Exception) { failStorage() }
    }
    @Synchronized fun copyPair(context: Context): Boolean { return try {
        val code = saved().pair?.pairingCode() ?: return false
        val clip = ClipData.newPlainText("GlanceNative · vínculo privado", code)
        clip.description.extras = PersistableBundle().apply { putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true) }
        (context.getSystemService(ClipboardManager::class.java) ?: return false).setPrimaryClip(clip)
        true
    } catch (_: Exception) { false } }
    @Synchronized fun unlink() {
        stopRunning()
        lastHttp = DurableHttpStats()
        try {
            store?.reset()
            val next = DurableState(policies = AppPolicies.snapshot(),
                mainMode = state.value.mainMode, showPhoneBattery = state.value.showPhoneBattery)
            store?.write(next)
            state.value = DurableUiState(mainMode = next.mainMode, showPhoneBattery = next.showPhoneBattery,
                message = "Vínculo revocado. Las claves anteriores ya no autorizan ninguna lectura.")
        } catch (_: Exception) { failStorage() }
    }
    fun enable(context: Context, transmit: Boolean) {
        initialize(context)
        // Explicit mode switch, outside this monitor to avoid a legacy/runtime lock inversion.
        AppHooks.stopModes()
        synchronized(this) {
            val policies = AppPolicies.snapshot()
            val currentState = state.value
            val blocked = when {
                currentState.storageError -> currentState.message
                !access() -> "Falta conceder el acceso a notificaciones de Android a esta app."
                !NotificationSession.store.state.value.connected -> "El servicio de notificaciones de Android todavía no está conectado."
                !legacyIdle() -> "Detén el modo de prueba antes de activar la conexión habitual."
                policies.values.none { it.level != ContentLevel.DISABLED } -> "Elige L1 o superior para una aplicación."
                transmit && policies.values.none { it.level != ContentLevel.DISABLED && it.transmit } -> "Activa «Mostrar en las G2» en una aplicación."
                transmit && !currentState.paired -> "Crea el vínculo privado de esta app."
                else -> null
            }
            if (blocked != null) {
                state.value = currentState.copy(message = blocked)
                return
            }
            try {
                val current = saved()
                val next = current.copy(policies = policies, observe = true, transmit = transmit)
                store!!.write(next); activate(next, false)
            } catch (_: Exception) {
                userStop()
                if (!state.value.storageError) state.value = state.value.copy(message = "No se pudo guardar o iniciar la autorización. Vuelve a intentarlo desde Sesión.")
            }
        }
    }
    private fun activate(configuration: DurableState, restored: Boolean) {
        stopRunning(); configured = configuration.policies; gap = restored
        lastHttp = DurableHttpStats()
        if (!access() || !NotificationSession.store.state.value.connected || !legacyIdle() || configured != AppPolicies.snapshot()) {
            state.value = state.value.copy(paired = configuration.pair != null, observeWanted = configuration.observe,
                transmitWanted = configuration.transmit, message = "Esperando listener y configuración autorizada"); return
        }
        state.value = DurableUiState(paired = configuration.pair != null, observeWanted = configuration.observe, transmitWanted = configuration.transmit,
            observing = true, manualActivation = configuration.transmit && !restored,
            message = if (configuration.transmit) "Preparando conexión habitual local…" else "Observación autorizada; envío apagado. No se extrae contenido hasta activar envío.")
        state.value = configuration.portUi()
        if (!configuration.transmit) return
        val admitted = configuration.policies.filterValues { it.transmit && it.level != ContentLevel.DISABLED }
        session = LocalContentSession(admitted, true, SystemClock::elapsedRealtime, System::currentTimeMillis,
            habitual = true, mainMode = configuration.mainMode,
            rules = { UserFilters.library }, ruleMatched = UserFilters::record)
            .also { it.setBubbleDuration(bubbleSeconds) }
        val pair = checkNotNull(configuration.pair)
        val owned = generation
        if (BuildConfig.ADVANCED_EXTRACTION) {
            val engine = AdvancedExtractor(checkNotNull(app.get()))
            extractor = engine
            extraction = ExtractionQueue { ticket, result -> synchronized(this@DurableRuntime) {
                if (generation != owned || extraction?.current(ticket) != true ||
                    configured[result.source]?.transmit != true ||
                    result.policyRevision != (policyRevisions[result.source] ?: 0L) || !eligibleSynchronized()) return@synchronized
                session?.let { live ->
                    live.receive(result.source, result.removed, true, { result.key }, { checkNotNull(result.input) }, { result.posted },
                        result.reconstructed, result.groupSummary, result.groupKey, result.readContextSignals, result.labelOwner,
                        result.callbackElapsedMs, includeStageTiming = AppHooks.navigationTraceSink() != null)
                    scheduleContextCleanup(live, owned)
                    if (!result.reconstructed) scheduleRestRefresh(live, result.source, result.key, owned)
                    state.value = state.value.copy(events = live.eventRevision().coerceAtLeast(0), displaced = live.displaced)
                }
            } }
        }
        binding = scope.launch {
            val pauses = longArrayOf(0, 1_000, 2_000, 4_000, 8_000, 16_000, 30_000)
            for (pause in pauses) {
                delay(pause)
                val done = synchronized(this@DurableRuntime) {
                    if (generation != owned || !eligible()) true else {
                        var origin = configuration.origin
                        val auth = DurableAuthenticator(pair, SystemClock::elapsedRealtime, { origin }, { candidate ->
                            // This immutable channel policy is already loaded. Stop/config changes close this authenticator;
                            // live access/consent checks remain in eligibleSynchronized before/after serving each request.
                            val ok = DurableOriginPolicy.claimForChannel(candidate, origin, configuration.allowLocalPortChanges) {
                                store?.claimOrigin(pair.id, it) == true
                            }
                            // Bind only the first origin. Optional port flexibility never rewrites that base pin.
                            if (ok && origin == null) {
                                origin = candidate
                                // Do not acquire Runtime's monitor from inside the authenticator monitor.
                                scope.launch { synchronized(this@DurableRuntime) {
                                    if (generation == owned) {
                                        val compatible = DurableOriginPolicy.supportsLocalPortChanges(candidate)
                                        state.value = state.value.copy(localPortChangeEligible = compatible,
                                            allowLocalPortChanges = configuration.allowLocalPortChanges && compatible)
                                    }
                                } }
                            }
                            ok
                        }, allowLocalPortChanges = configuration.allowLocalPortChanges)
                        try {
                            server = DurableServer.openVersioned(auth, { eligibleSynchronized() }, ::snapshot)
                            state.value = state.value.copy(transmitting = true, message = "Conexión habitual activa hasta que la detengas")
                            refreshActive(admitted.keys, owned)
                            true
                        } catch (_: Exception) {
                            auth.close()
                            state.value = state.value.copy(message = "Puerto local ocupado o no disponible. Detén el otro entorno. Reintento limitado…")
                            false
                        }
                    }
                }
                if (done) return@launch
            }
            synchronized(this@DurableRuntime) { if (generation == owned) state.value = state.value.copy(message = "No se pudo abrir el canal. Reintenta desde esta pantalla.") }
        }
    }
    private fun refreshActive(sources: Set<String>, owned: Int) {
        val queue = extraction ?: return
        val engine = extractor ?: return
        val watermark = queue.watermark()
        val revisions = sources.associateWith { policyRevisions[it] ?: 0L }
        scope.launch {
            // Filter exact source before key, ranking, notification or extras.
            val admitted = synchronized(this@DurableRuntime) { generation == owned && eligibleSynchronized() }
            if (!admitted) return@launch
            val service = listener.get() ?: return@launch
            val active = try { service.activeNotifications ?: return@launch } catch (_: RuntimeException) { return@launch }
            active.asSequence().take(128).filter { it.packageName in revisions }
                .sortedByDescending { it.postTime }.take(8).toList().asReversed().forEach {
                enqueue(it, false, null, queue, engine, owned, watermark, revisions.getValue(it.packageName))
            }
        }
    }
    private fun scheduleRestRefresh(live: LocalContentSession, source: String, key: String, owned: Int) {
        val now = SystemClock.elapsedRealtime()
        val previous = restRefreshes[source]
        val state = live.restRefreshAt(source, key, now)
        if (state == null) {
            if (previous != null && previous.key == key) { previous.job?.cancel(); restRefreshes.remove(source) }
            return
        }
        val (occurrence, at) = state
        if (previous?.occurrence == occurrence &&
            (at <= now && (previous.started || previous.at <= now + 1500) ||
                kotlin.math.abs(previous.at - at) <= 1500)) return
        previous?.job?.cancel()
        val refresh = RestRefresh(key, occurrence, at)
        restRefreshes[source] = refresh
        refresh.job = scope.launch {
            delay((at - now).coerceAtLeast(0))
            synchronized(this@DurableRuntime) { runRestRefresh(source, refresh, owned) }
        }
    }
    private fun runRestRefresh(source: String, refresh: RestRefresh, owned: Int) {
        if (generation != owned || restRefreshes[source] !== refresh || refresh.started || !eligibleSynchronized()) return
        refresh.started = true
        refreshActive(setOf(source), owned)
        // One retry covers a publisher that posts shortly after the countdown reaches zero.
        refresh.job = scope.launch {
            delay(2000)
            synchronized(this@DurableRuntime) {
                if (generation == owned && restRefreshes[source] === refresh && eligibleSynchronized())
                    refreshActive(setOf(source), owned)
            }
        }
    }
    private fun eligible() = state.value.observing && state.value.transmitWanted && access() &&
        NotificationSession.store.state.value.connected && legacyIdle() && configured == AppPolicies.snapshot() && session?.running() == true
    @Synchronized private fun eligibleSynchronized(): Boolean {
        if (!access()) { userStop(); return false }
        return state.value.transmitting && eligible()
    }
    @Synchronized fun diagnostics() = DurableChannelDiagnostics(server?.running == true, server?.diagnostics() ?: lastHttp)
    @Synchronized fun contextDiagnostics(includeInput: Boolean = false): List<ContextDiagnostic> =
        if (AppHooks.available && eligibleSynchronized()) session?.contextDiagnostics(includeInput).orEmpty() else emptyList()

    @Synchronized fun canTraceNavigation() = AppHooks.available && eligibleSynchronized()
    private fun scheduleContextCleanup(live: LocalContentSession, owned: Int) {
        val deadline = live.nextContextExpiry() ?: return
        if (contextCleanupAt <= deadline) return
        contextCleanup?.cancel()
        contextCleanupAt = deadline
        contextCleanup = scope.launch {
            delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1))
            synchronized(this@DurableRuntime) {
                if (generation != owned || contextCleanupAt != deadline) return@launch
                contextCleanup = null
                contextCleanupAt = Long.MAX_VALUE
                scheduleContextCleanup(live, owned)
            }
        }
    }
    @Synchronized fun receivingRecently() = server?.receivingRecently() == true
    @Synchronized fun visualOverview(includeNotice: Boolean): LiveOverview {
        if (!state.value.transmitting || !eligibleSynchronized()) return LiveOverview(seconds = bubbleSeconds)
        val current = session ?: return LiveOverview(seconds = bubbleSeconds)
        val presentation = current.presentation()
        val preview = if (includeNotice) current.transmittable().firstOrNull {
            it.occurrence == (presentation.primary ?: presentation.bubble?.notice) && it.kind != "removed"
        }?.content?.toLiveNotice() else null
        return LiveOverview(presentation.pages.size, bubbleSeconds, preview)
    }
    @Synchronized fun setBubbleDuration(seconds: Int) {
        if (seconds !in PinnedPresentation.durations) return
        bubbleSeconds = seconds
        session?.setBubbleDuration(seconds)
    }
    @Synchronized private fun snapshot(epoch: String, ack: Long, protocol: Int): String? {
        if (!eligibleSynchronized()) return null
        val current = session ?: return null
        val now = SystemClock.elapsedRealtime()
        for ((source, refresh) in restRefreshes) {
            if (!refresh.started && now >= refresh.at) {
                refresh.job?.cancel()
                runRestRefresh(source, refresh, generation)
            }
        }
        // Design v1 for protocol 10, v2 with the free-placement anchors for 11 (19B.1A).
        val design = if (protocol >= 10) app.get()?.let { com.glancenative.presentation.HudDesignStore.wire(it, protocol) } else null
        // 19E.1: read on every protocol 13 response, so a language or 12/24 h change reaches the plugin on its next poll.
        val environment = if (protocol >= 13) app.get()?.let { runCatching { com.glancenative.LanguagePreference.environment(it) }.getOrNull() } else null
        val snapshot = projectDurableSnapshot(current, epoch, ack, gap, protocol,
            optedInPhoneBattery(protocol, state.value.showPhoneBattery, ::readPhoneBattery), AppHooks.navigationTraceSink(), ::appLabel,
            design, environment) ?: return null
        // Only a design that really fitted in the signed body counts as delivered to the plugin.
        if (design != null && snapshot.body.contains(""""design":$design""")) com.glancenative.presentation.HudDesignStore.markServed(design, protocol)
        state.value = state.value.copy(acknowledged = maxOf(state.value.acknowledged, ack),
            responses = (server?.served ?: 0) + 1, displaced = snapshot.omitted)
        return snapshot.body
    }
    private fun appLabel(frame: ContentFrame): String? {
        val context = app.get() ?: return null
        val source = frame.content.source
        val key = source to frame.labelOwner
        val locales = context.resources.configuration.locales.toLanguageTags()
        return appLabels.label(key, locales) { context.verifiedAppLabel(source, frame.labelOwner) }
    }
    private fun readPhoneBattery(): Int? = phoneBattery.get {
        runCatching {
            app.get()?.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        }.getOrNull()
    }
    fun event(sbn: StatusBarNotification, removed: Boolean, rankings: NotificationListenerService.RankingMap) {
        if (BuildConfig.ADVANCED_EXTRACTION) {
            val work = synchronized(this) {
                if (!eligibleSynchronized()) return
                Triple(extraction ?: return, extractor ?: return, generation)
            }
            enqueue(sbn, removed, rankings, work.first, work.second, work.third)
        }
    }
    @Synchronized private fun enqueue(sbn: StatusBarNotification, removed: Boolean, rankings: NotificationListenerService.RankingMap?,
        queue: ExtractionQueue<Reading>, engine: AdvancedExtractor, owned: Int, before: Long? = null, expectedPolicyRevision: Long? = null) {
        if (generation != owned || !eligibleSynchronized()) return
        val policy = configured[sbn.packageName]?.takeIf { it.transmit && it.level != ContentLevel.DISABLED } ?: return
        val source = sbn.packageName; val key = sbn.key
        val revision = policyRevisions[source] ?: 0L
        if (expectedPolicyRevision != null && revision != expectedPolicyRevision) return
        if (key.length !in 1..1024) return
        val callbackElapsedMs = SystemClock.elapsedRealtime()
        queue.submit(key, removed, before, sbn.postTime, source) {
            val admitted = synchronized(this) { generation == owned && configured[source]?.transmit == true &&
                revision == (policyRevisions[source] ?: 0L) && eligibleSynchronized() }
            val input = if (removed || !admitted) null else try {
                engine.prepare(source, policy, sbn.notification) {
                    val rank = NotificationListenerService.Ranking()
                    if (rankings?.getRanking(key, rank) == true) rank.importance else null
                }
            } catch (_: RuntimeException) { AndroidContentInput(sbn.notification) { null } }
            val summary = !removed && admitted && sbn.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0
            Reading(source, key, sbn.postTime, removed, revision, input, before != null, summary,
                if (!removed && admitted && sbn.isGroup) sbn.groupKey else null,
                if (!removed && admitted) AppLabelOwner.from(sbn) else null,
                { AndroidContextSignals.read(sbn.notification) }, callbackElapsedMs)
        }
    }
}
