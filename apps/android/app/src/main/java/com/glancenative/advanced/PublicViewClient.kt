// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.advanced

import android.content.*
import android.os.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal class PublicViewClient(context: Context) {
    private val context = context.applicationContext
    private val cancelled = AtomicBoolean()
    private val bound = AtomicBoolean()
    private val ready = CountDownLatch(1); private val done = CountDownLatch(1)
    @Volatile private var remote: Messenger? = null
    @Volatile private var result = AdvancedText(status = "NO_RESPONSE")
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) { if (!cancelled.get()) remote = Messenger(binder); ready.countDown() }
        override fun onServiceDisconnected(name: ComponentName) { ready.countDown(); done.countDown() }
        override fun onNullBinding(name: ComponentName) { ready.countDown(); done.countDown() }
        override fun onBindingDied(name: ComponentName) { ready.countDown(); done.countDown() }
    }
    private fun release() { if (bound.compareAndSet(true, false)) try { context.unbindService(connection) } catch (_: IllegalArgumentException) { } }
    fun cancel() { cancelled.set(true); ready.countDown(); done.countDown(); release() }
    fun run(payload: Bundle): AdvancedText {
        check(Looper.myLooper() != Looper.getMainLooper())
        if (cancelled.get()) return AdvancedText(status = "CANCELLED")
        val parcel = Parcel.obtain()
        try { parcel.writeBundle(payload); if (parcel.dataSize() > 196608) return AdvancedText(status = "PAYLOAD_LIMIT") }
        catch (_: RuntimeException) { return AdvancedText(status = "PAYLOAD_FAILED") }
        finally { parcel.recycle() }
        val reply = Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                if (msg.what != 2 || cancelled.get()) return
                try {
                    @Suppress("DEPRECATION") val rows = msg.data.getParcelableArrayList<Bundle>("rows").orEmpty().take(6)
                    result = AdvancedText(rows.map { row -> PublicText(TextOrigin.valueOf(checkNotNull(row.getString("origin"))), TextRole.VISUAL,
                        row.getString("text").orEmpty().take(256)) }, msg.data.getString("status").orEmpty().take(32),
                        msg.data.getLong("wall").coerceIn(0, 2000), msg.data.getLong("cpu").coerceIn(0, 2000), msg.data.getInt("nodes").coerceIn(0, 96), true)
                } catch (_: RuntimeException) { result = AdvancedText(status = "REPLY_FAILED") }
                done.countDown()
            }
        })
        return try {
            val ok = try { context.bindService(Intent(context, PublicViewService::class.java), connection, Context.BIND_AUTO_CREATE) }
                finally { bound.set(true) }
            if (!ok || !ready.await(1000, TimeUnit.MILLISECONDS)) return AdvancedText(status = "BIND_FAILED")
            if (cancelled.get()) return AdvancedText(status = "CANCELLED")
            val target = remote ?: return result
            target.send(Message.obtain().apply { what = 1; data = payload; replyTo = reply })
            if (!done.await(2000, TimeUnit.MILLISECONDS)) AdvancedText(status = "DEADLINE") else result
        } catch (_: RemoteException) { AdvancedText(status = "IPC_FAILED") }
        catch (_: RuntimeException) { AdvancedText(status = "IPC_FAILED") }
        catch (_: InterruptedException) { Thread.currentThread().interrupt(); AdvancedText(status = "CANCELLED") }
        finally { release() }
    }
}
