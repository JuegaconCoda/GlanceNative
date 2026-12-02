package com.glancenative

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.graphics.scale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal enum class PictureFormat(val label: String) { PNG("PNG"), JPEG("JPEG"), GIF("GIF"), WEBP("WebP") }

/** Why a picture was not imported. The text says what happened and what the user can do. */
internal enum class PictureError(val text: String) {
    UNREADABLE("No se pudo leer la imagen. Comprueba que sigue en el teléfono y vuelve a elegirla."),
    TIMEOUT("La imagen tarda demasiado en llegar. Si está en la nube, descárgala primero en el teléfono y vuelve a elegirla."),
    FORMAT("Formato no admitido. Usa una imagen PNG, JPEG, WebP o GIF."),
    DAMAGED("La imagen está dañada o incompleta. Elige otra o vuelve a exportarla."),
    TOO_MANY_BYTES("La imagen supera 32 MB. Elige una más pequeña o redúcela antes."),
    TOO_MANY_PIXELS("La imagen tiene demasiados píxeles (máximo 52 megapíxeles). Redúcela antes de elegirla."),
    TOO_LARGE("No hay memoria suficiente para abrir esta imagen. Redúcela antes de elegirla."),
    ANIMATION("La animación (o el GIF) supera 4 MB o 2048 × 2048 píxeles y no se puede reducir sin perder el movimiento. Elige una más pequeña."),
    STORAGE("No se pudo guardar la imagen. Comprueba que queda espacio libre en el teléfono."),
    NO_PICKER("Este teléfono no ofrece ningún selector de imágenes."),
}

/**
 * Limits of one use of the importer. A new screen or a new limit is another instance: the pipeline does not change.
 * A source within the stored limits is kept byte for byte; a larger still picture is reduced to [reducedSide].
 */
internal data class PictureLimits(
    val sourceBytes: Int = 32 * 1024 * 1024,
    val sourcePixels: Long = 52_000_000,
    val storedBytes: Int = 4 * 1024 * 1024,
    val storedSide: Int = 2048,
    val reducedSide: Int = 1280,
    val stallMillis: Long = 30_000,
    val totalMillis: Long = 180_000,
)

internal sealed interface PicturePlan {
    data object Keep : PicturePlan
    data object Reduce : PicturePlan
    data class Reject(val error: PictureError) : PicturePlan
}

internal sealed interface PictureResult {
    data class Saved(val format: PictureFormat, val reduced: Boolean) : PictureResult
    data class Rejected(val error: PictureError) : PictureResult
}

/** The one way to bring a user's picture into the app. Blocking work never runs on the caller; a failure persists nothing. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
internal object PictureImport {
    private const val TEMPORARY_PREFIX = "import-"
    private const val MIN_SIDE = 64
    // Reads that ignore cancellation are left behind here: an unresponsive provider must never hold the importer.
    // Their own bounded threads, so that they cannot exhaust the ones that the rest of the app uses either.
    private val readers = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(16))
    private val cleaners = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(16))
    private val lock = Mutex()

    /** Format by magic bytes, never by the file name or the MIME type declared by another app. */
    fun format(header: ByteArray): PictureFormat? {
        fun at(index: Int) = header.getOrNull(index)?.toInt()?.and(0xff)
        fun ascii(offset: Int, text: String) = text.indices.all { at(offset + it) == text[it].code }
        return when {
            at(0) == 0x89 && ascii(1, "PNG") -> PictureFormat.PNG
            at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF -> PictureFormat.JPEG
            ascii(0, "GIF87a") || ascii(0, "GIF89a") -> PictureFormat.GIF
            ascii(0, "RIFF") && ascii(8, "WEBP") -> PictureFormat.WEBP
            else -> null
        }
    }

    /** Every GIF is treated as animated; WebP declares it in the VP8X flags. */
    fun animated(format: PictureFormat, header: ByteArray) = when (format) {
        PictureFormat.GIF -> true
        PictureFormat.WEBP -> header.size > 20 && String(header, 12, 4, Charsets.US_ASCII) == "VP8X" && header[20].toInt() and 0x02 != 0
        else -> false
    }

    fun fit(width: Int, height: Int, side: Int): Pair<Int, Int> {
        val scale = minOf(1.0, side.toDouble() / maxOf(width, height))
        return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
    }

    fun plan(bytes: Long, width: Int, height: Int, animated: Boolean, limits: PictureLimits): PicturePlan = when {
        bytes > limits.sourceBytes -> PicturePlan.Reject(PictureError.TOO_MANY_BYTES)
        width <= 0 || height <= 0 -> PicturePlan.Reject(PictureError.DAMAGED)
        width.toLong() * height > limits.sourcePixels -> PicturePlan.Reject(PictureError.TOO_MANY_PIXELS)
        bytes <= limits.storedBytes && width <= limits.storedSide && height <= limits.storedSide -> PicturePlan.Keep
        animated -> PicturePlan.Reject(PictureError.ANIMATION)
        else -> PicturePlan.Reduce
    }

    class StorageFailure(cause: Exception) : Exception(cause)

    /** Copies at most [limit] bytes; false if the source is larger. Write errors are told apart from read errors. */
    fun copy(input: InputStream, output: OutputStream, limit: Int, cancelled: () -> Boolean = { false }): Boolean {
        val chunk = ByteArray(64 * 1024)
        var total = 0L
        while (!cancelled()) {
            val read = input.read(chunk)
            if (read < 0) return true
            total += read
            if (total > limit) return false
            try { output.write(chunk, 0, read) } catch (error: Exception) { throw StorageFailure(error) }
        }
        return false
    }

    /** Imports [uri] into [target] atomically: a failure, a cancellation or a timeout leaves the previous file untouched. */
    suspend fun run(context: Context, uri: Uri, target: File, limits: PictureLimits): PictureResult = lock.withLock { withContext(Dispatchers.IO) {
        val directory = target.parentFile ?: return@withContext PictureResult.Rejected(PictureError.STORAGE)
        val temporary = try {
            directory.mkdirs()
            // Only an interrupted process leaves one behind.
            directory.listFiles { file -> file.name.startsWith(TEMPORARY_PREFIX) }?.forEach { it.delete() }
            File.createTempFile(TEMPORARY_PREFIX, null, directory)
        } catch (_: Exception) { return@withContext PictureResult.Rejected(PictureError.STORAGE) }
        try {
            read(context, uri, temporary, limits)?.let { return@withContext PictureResult.Rejected(it) }
            store(temporary, target, limits) { coroutineContext.ensureActive() }
        } catch (_: OutOfMemoryError) {
            PictureResult.Rejected(PictureError.TOO_LARGE)
        } finally { temporary.delete() }
    } }

    /**
     * Before Android 9 the decoder returns a partial bitmap for a cut file, so PNG and WebP, which declare their own
     * lengths, are followed to their end. JPEG and GIF have no such mark; bytes after the end are always accepted.
     */
    fun hasEnding(format: PictureFormat, file: File): Boolean = when (format) {
        PictureFormat.PNG -> RandomAccessFile(file, "r").use { input ->
            var at = 8L
            var found = false
            while (!found && at + 12 <= input.length()) {
                input.seek(at)
                val length = input.readInt().toLong() and 0xffffffffL
                found = input.readInt() == 0x49454E44 // "IEND"
                at += length + 12
            }
            found
        }
        PictureFormat.WEBP -> RandomAccessFile(file, "r").use { input ->
            input.length() >= 12 && run { input.seek(4); Integer.reverseBytes(input.readInt()).toLong() and 0xffffffffL } + 8 <= input.length()
        }
        PictureFormat.JPEG, PictureFormat.GIF -> true
    }

    /** Null when [temporary] holds the whole source. A slow source may go on while it advances, up to a total limit. */
    private suspend fun read(context: Context, uri: Uri, temporary: File, limits: PictureLimits): PictureError? {
        val output = try { FileOutputStream(temporary) } catch (_: Exception) { return PictureError.STORAGE }
        val signal = CancellationSignal()
        val cancelled = AtomicBoolean()
        val source = AtomicReference<Closeable?>()
        val done = CompletableDeferred<PictureError?>()
        val start = SystemClock.uptimeMillis()
        val progress = AtomicLong(start)
        readers.launch {
            done.complete(try {
                output.use { sink ->
                    val descriptor = context.contentResolver.openAssetFileDescriptor(uri, "r", signal)
                    if (descriptor == null) PictureError.UNREADABLE
                    else descriptor.use {
                        val complete = it.createInputStream().use { input ->
                            source.set(input)
                            copy(input, sink, limits.sourceBytes) { progress.set(SystemClock.uptimeMillis()); cancelled.get() }
                        }
                        try { sink.fd.sync() } catch (failure: Exception) { throw StorageFailure(failure) }
                        if (complete) null else PictureError.TOO_MANY_BYTES
                    }
                }
            } catch (_: StorageFailure) { PictureError.STORAGE
            } catch (_: Throwable) { PictureError.UNREADABLE })
        }
        try {
            while (true) {
                withTimeoutOrNull(100) { done.join() }
                if (done.isCompleted) return done.await()
                val now = SystemClock.uptimeMillis()
                if (now - progress.get() >= limits.stallMillis || now - start >= limits.totalMillis) return PictureError.TIMEOUT
            }
        } finally {
            // Ask the provider and the reader to stop without waiting for them: closing the stream wakes a blocked read.
            if (!done.isCompleted) {
                cancelled.set(true)
                cleaners.launch { runCatching { signal.cancel() }; runCatching { source.get()?.close() } }
            }
        }
    }

    private fun store(source: File, target: File, limits: PictureLimits, proceed: () -> Unit): PictureResult {
        fun rejected(error: PictureError) = PictureResult.Rejected(error)
        val header = ByteArray(32)
        val length = try { source.inputStream().use { it.read(header) } } catch (_: Exception) { return rejected(PictureError.STORAGE) }
        val format = format(header.copyOf(maxOf(0, length))) ?: return rejected(PictureError.FORMAT)
        try { if (Build.VERSION.SDK_INT < 28 && !hasEnding(format, source)) return rejected(PictureError.DAMAGED) }
        catch (_: Exception) { return rejected(PictureError.STORAGE) }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        val plan = plan(source.length(), bounds.outWidth, bounds.outHeight, animated(format, header), limits)
        if (plan is PicturePlan.Reject) return rejected(plan.error)
        // Always decode: a valid header with missing or damaged pixels must not be saved as a picture.
        val bitmap = decode(source, bounds.outWidth, bounds.outHeight, limits.reducedSide) ?: return rejected(PictureError.DAMAGED)
        return try {
            val stored = if (plan == PicturePlan.Reduce) encode(bitmap, source, limits) else format
            proceed() // A cancelled import saves nothing.
            if (stored == null) rejected(PictureError.TOO_LARGE)
            else if (!source.renameTo(target)) rejected(PictureError.STORAGE)
            else PictureResult.Saved(stored, plan == PicturePlan.Reduce)
        } catch (_: Exception) {
            rejected(PictureError.STORAGE)
        } finally { bitmap.recycle() }
    }

    /** Software 8-bit bitmap no larger than [side], sampled while decoding so the full picture is not expanded needlessly. */
    private fun decode(file: File, sourceWidth: Int, sourceHeight: Int, side: Int): Bitmap? = try {
        val decoded = if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            // Dimensions after the EXIF rotation, which ImageDecoder applies.
            val (width, height) = fit(info.size.width, info.size.height, side)
            decoder.setTargetSize(width, height)
        } else {
            val (width, height) = fit(sourceWidth, sourceHeight, side)
            var sample = 1
            while (sourceWidth / (sample * 2) >= width && sourceHeight / (sample * 2) >= height) sample *= 2
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.let { sampled ->
                if (sampled.width <= width && sampled.height <= height) sampled
                else sampled.scale(width, height).also { if (it !== sampled) sampled.recycle() }
            }
        }
        // 16-bit sources decode to half float; every reduced picture is stored as 8-bit.
        if (decoded == null || decoded.config == Bitmap.Config.ARGB_8888) decoded
        else decoded.copy(Bitmap.Config.ARGB_8888, false).also { decoded.recycle() }
    } catch (_: Exception) { null }

    /** Writes [bitmap] over [file] within the stored limits: PNG if it has transparency, JPEG otherwise. */
    private fun encode(bitmap: Bitmap, file: File, limits: PictureLimits): PictureFormat? {
        val format = if (bitmap.hasAlpha()) PictureFormat.PNG else PictureFormat.JPEG
        var side = maxOf(bitmap.width, bitmap.height)
        while (side >= MIN_SIDE) {
            val (width, height) = fit(bitmap.width, bitmap.height, side)
            val scaled = if (width == bitmap.width && height == bitmap.height) bitmap else bitmap.scale(width, height)
            try {
                FileOutputStream(file).use { output ->
                    val type = if (format == PictureFormat.PNG) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    check(scaled.compress(type, 92, output))
                    output.fd.sync()
                }
            } finally { if (scaled !== bitmap) scaled.recycle() }
            if (file.length() <= limits.storedBytes) return format
            side = side * 3 / 4
        }
        return null
    }
}
