// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import androidx.annotation.StringRes

/**
 * Optional pictures of the user's own glasses (phase 19A, owner's request). The app ships no product image: the Home
 * card shows none until the user chooses their own pictures here. They are copied into the app's private
 * no-backup storage, never leave the phone and are never sent to the glasses or to Even App.
 */
internal enum class GlassesSlot(val fileName: String, @StringRes val title: Int, @StringRes val hint: Int) {
    CLOSED("glasses-closed", R.string.picture_slot_closed, R.string.picture_slot_closed_hint),
    OPEN("glasses-open", R.string.picture_slot_open, R.string.picture_slot_open_hint),
    OPENING("glasses-opening", R.string.picture_slot_opening, R.string.picture_slot_opening_hint),
}

internal object GlassesPictures {
    val limits = PictureLimits()
    private const val DIRECTORY = "glasses-pictures"

    /** Bumped on every change so the Home card and the settings recompose. */
    val revision = MutableStateFlow(0)

    /**
     * Which saved picture represents a connection state. A missing slot falls back to the closest one; the opening
     * animation is optional and otherwise the connected picture is shown at once. Null means "show no picture".
     */
    fun resolve(available: Set<GlassesSlot>, picture: ConnectionPicture): GlassesSlot? = when (picture) {
        ConnectionPicture.CLOSED -> listOf(GlassesSlot.CLOSED, GlassesSlot.OPEN)
        ConnectionPicture.OPENING -> listOf(GlassesSlot.OPENING, GlassesSlot.OPEN, GlassesSlot.CLOSED)
        ConnectionPicture.OPEN -> listOf(GlassesSlot.OPEN, GlassesSlot.CLOSED)
    }.firstOrNull { it in available }

    fun file(context: Context, slot: GlassesSlot) = File(File(context.noBackupFilesDir, DIRECTORY), slot.fileName)
    fun available(context: Context) = GlassesSlot.entries.filter { file(context, it).isFile }.toSet()

    sealed interface ImportState {
        data object Idle : ImportState
        data class Running(val slot: GlassesSlot) : ImportState
        data class Finished(val slot: GlassesSlot, val result: PictureResult) : ImportState
    }

    // The import belongs to the process, not to the screen: a rotation, a theme change or leaving Settings neither
    // loses nor repeats it, and its result is still there when the screen comes back.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val state = MutableStateFlow<ImportState>(ImportState.Idle)
    val importState: StateFlow<ImportState> = state

    /** One import at a time; false (and nothing done) while another one is running. */
    fun start(context: Context, slot: GlassesSlot, uri: Uri): Boolean {
        val previous = state.value
        if (previous is ImportState.Running || !state.compareAndSet(previous, ImportState.Running(slot))) return false
        val application = context.applicationContext
        scope.launch {
            val result = try { import(application, slot, uri) } catch (_: Exception) { PictureResult.Rejected(PictureError.UNREADABLE) }
            state.value = ImportState.Finished(slot, result)
        }
        return true
    }

    fun noPicker(slot: GlassesSlot) {
        val previous = state.value
        if (previous !is ImportState.Running) state.compareAndSet(previous, ImportState.Finished(slot, PictureResult.Rejected(PictureError.NO_PICKER)))
    }

    fun clearResult() {
        val previous = state.value
        if (previous is ImportState.Finished) state.compareAndSet(previous, ImportState.Idle)
    }

    /** Copies a picture chosen with the system photo picker after checking size, format, dimensions and pixels. */
    suspend fun import(context: Context, slot: GlassesSlot, uri: Uri, limits: PictureLimits = this.limits): PictureResult =
        PictureImport.run(context, uri, file(context, slot), limits).also { if (it is PictureResult.Saved) revision.update { n -> n + 1 } }

    fun remove(context: Context, slot: GlassesSlot) {
        file(context, slot).delete()
        revision.update { it + 1 }
    }
}
