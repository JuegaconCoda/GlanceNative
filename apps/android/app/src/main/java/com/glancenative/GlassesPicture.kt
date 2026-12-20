// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative

import android.animation.ValueAnimator
import android.content.ActivityNotFoundException
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.graphics.drawable.toDrawable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.res.stringResource

@RequiresApi(28)
private fun stopAnimation(drawable: Drawable?) { (drawable as? AnimatedImageDrawable)?.stop() }

@RequiresApi(28)
private fun startAnimation(drawable: Drawable?, once: Boolean, motion: Boolean, done: () -> Unit) {
    val animated = drawable as? AnimatedImageDrawable ?: return
    if (once) animated.registerAnimationCallback(object : Animatable2.AnimationCallback() {
        override fun onAnimationEnd(drawable: Drawable?) = done()
    })
    if (motion) animated.start()
}

/** Decodes a saved picture: animated GIF/WebP from Android 9, otherwise its first frame. Null if unreadable. */
private fun decodePicture(file: File, resources: android.content.res.Resources, once: Boolean): Drawable? = try {
    if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)).also { drawable ->
            if (drawable is AnimatedImageDrawable) drawable.repeatCount = if (once) 0 else AnimatedImageDrawable.REPEAT_INFINITE
        }
    } else BitmapFactory.decodeFile(file.absolutePath)?.toDrawable(resources)
} catch (_: Exception) { null }

/**
 * The user's own glasses picture for the Home card (phase 19A). Nothing is drawn while no picture is saved: the app
 * ships no product image. The opening animation plays once and then gives way to the connected picture.
 */
@Composable
internal fun GlassesPicture(picture: ConnectionPicture, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val revision by GlassesPictures.revision.collectAsState()
    val motion = ValueAnimator.areAnimatorsEnabled()
    var openingDone by remember(picture) { mutableStateOf(false) }
    val available by produceState(emptySet<GlassesSlot>(), revision) {
        value = withContext(Dispatchers.IO) { GlassesPictures.available(context) }
    }
    val state = if (picture == ConnectionPicture.OPENING && (openingDone || !motion)) ConnectionPicture.OPEN else picture
    val slot = GlassesPictures.resolve(available, state) ?: return
    val drawable by produceState<Drawable?>(null, slot, revision) {
        value = withContext(Dispatchers.IO) { decodePicture(GlassesPictures.file(context, slot), resources, slot == GlassesSlot.OPENING) }
        if (value == null && slot == GlassesSlot.OPENING) openingDone = true
    }
    Box(modifier.background(Brush.radialGradient(listOf(Color(0x3022C55E), Color.Transparent))), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ImageView(it).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
            } },
            modifier = Modifier.widthIn(max = 300.dp).fillMaxSize(),
            onRelease = { view -> if (Build.VERSION.SDK_INT >= 28) stopAnimation(view.drawable) },
            update = { view ->
                val next = drawable
                if (view.drawable === next) return@AndroidView
                if (Build.VERSION.SDK_INT >= 28) stopAnimation(view.drawable)
                view.setImageDrawable(next)
                if (Build.VERSION.SDK_INT >= 28) startAnimation(next, slot == GlassesSlot.OPENING, motion) { openingDone = true }
            },
        )
    }
    // An animation that never reports its end (or a very long one) still gives way to the connected picture.
    if (slot == GlassesSlot.OPENING) androidx.compose.runtime.LaunchedEffect(drawable) {
        if (drawable != null) { delay(10_000); openingDone = true }
    }
}

/** Settings: choose or remove the optional pictures. Uses the system photo picker; no storage permission. */
@Composable
internal fun GlassesPictureSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val revision by GlassesPictures.revision.collectAsState()
    val available by produceState(emptySet<GlassesSlot>(), revision) {
        value = withContext(Dispatchers.IO) { GlassesPictures.available(context) }
    }
    val state by GlassesPictures.importState.collectAsState()
    val running = (state as? GlassesPictures.ImportState.Running)?.slot
    Panel {
        SectionTitle(stringResource(R.string.picture_title))
        Text(stringResource(R.string.picture_intro),
            color = Visual.muted, style = MaterialTheme.typography.bodyMedium)
        GlassesSlot.entries.forEach { slot ->
            val saved = slot in available
            // One launcher per picture: the destination survives a recreation together with the pending result.
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null) GlassesPictures.start(context, slot, uri)
            }
            // Text first and buttons on their own row, so the title never wraps next to two buttons.
            Column(Modifier.fillMaxWidth()) {
                Text(stringResource(slot.title), style = MaterialTheme.typography.titleSmall)
                Text(if (saved) stringResource(R.string.picture_saved) else stringResource(slot.hint), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (saved) TextButton(enabled = running == null, onClick = {
                    GlassesPictures.clearResult()
                    scope.launch(Dispatchers.IO) { GlassesPictures.remove(context, slot) }
                }) { Text(stringResource(R.string.picture_remove)) }
                OutlinedButton(enabled = running == null, onClick = {
                    GlassesPictures.clearResult()
                    try { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    catch (_: ActivityNotFoundException) { GlassesPictures.noPicker(slot) }
                }) { Text(if (saved) stringResource(R.string.picture_change) else stringResource(R.string.picture_choose)) }
            }
            // Next to its own buttons: at the end of the panel the message was easily outside the screen (GN-001).
            if (running == slot) Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
                Text(stringResource(R.string.picture_importing), color = Visual.muted, style = MaterialTheme.typography.bodySmall)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            (state as? GlassesPictures.ImportState.Finished)?.takeIf { it.slot == slot }?.let { finished ->
                Box(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
                    when (val result = finished.result) {
                        is PictureResult.Saved -> InlineNote(stringResource(if (result.reduced) R.string.picture_saved_format_reduced else R.string.picture_saved_format, result.format.label), Tone.Ok)
                        is PictureResult.Rejected -> InlineNote(stringResource(result.error.text), Tone.Error)
                    }
                }
            }
        }
    }
}
