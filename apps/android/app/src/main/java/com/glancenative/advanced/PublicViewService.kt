// SPDX-License-Identifier: GPL-3.0-only
@file:Suppress("DEPRECATION")
package com.glancenative.advanced

import android.app.Application
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.*
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean

/** Private, bounded resource inflation. Same UID: process containment is NOT permission isolation. */
class PublicViewService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean()
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    override fun onCreate() {
        super.onCreate()
        thread = HandlerThread("EI-public-views").apply { start() }
        handler = object : Handler(thread.looper) {
            override fun handleMessage(msg: Message) {
                if (msg.what != 1 || msg.sendingUid != applicationInfo.uid || msg.replyTo == null || !busy.compareAndSet(false, true)) return
                val reply = msg.replyTo
                val expired = AtomicBoolean()
                val deadline = Runnable { if (expired.compareAndSet(false, true)) terminate() }
                main.postDelayed(deadline, 1500)
                val result = try { extract(msg.data) } catch (_: OutOfMemoryError) { terminate(); return }
                catch (_: RuntimeException) { Bundle().apply { putString("status", "PUBLIC_API_FAILED") } }
                if (expired.compareAndSet(false, true)) {
                    main.removeCallbacks(deadline); busy.set(false)
                    try { reply.send(Message.obtain().apply { what = 2; data = result }) } catch (_: RemoteException) { }
                }
            }
        }
    }
    private fun ownProcess() = Build.VERSION.SDK_INT >= 28 && Application.getProcessName() == "$packageName:public_views"
    private fun terminate() { if (ownProcess()) Process.killProcess(Process.myPid()) }
    override fun onBind(intent: Intent): IBinder = Messenger(handler).binder
    override fun onDestroy() {
        main.removeCallbacksAndMessages(null); handler.removeCallbacksAndMessages(null); thread.quitSafely()
        super.onDestroy(); if (busy.get()) terminate()
    }
    private fun extract(data: Bundle): Bundle {
        check(Looper.myLooper() != Looper.getMainLooper())
        check(ownProcess())
        val started = SystemClock.elapsedRealtime(); val cpu = SystemClock.currentThreadTimeMillis()
        val source = checkNotNull(data.getString("source"))
        require(com.glancenative.content.validContentPackage(source))
        val context = createPackageContext(source, Context.CONTEXT_RESTRICTED)
        val rows = arrayListOf<Bundle>(); val seen = hashSetOf<String>()
        var nodes = 0; var chars = 0; var failures = 0
        fun scan(view: RemoteViews?, origin: TextOrigin) {
            if (view == null || SystemClock.elapsedRealtime() - started >= 900 || rows.size >= 6) return
            if (view.`package` !in setOf(source, "android", packageName)) { failures++; return }
            try {
                val root = view.apply(context, FrameLayout(this))
                val queue = ArrayDeque<Pair<View, Int>>()
                queue.add(root to 0)
                while (queue.isNotEmpty() && nodes < 96 && chars < 1024 && SystemClock.elapsedRealtime() - started < 900) {
                    val (v, depth) = queue.removeFirst(); nodes++
                    // Never leave a local clock ticking or present an unattached clock's text as published time.
                    if (v is android.widget.Chronometer) { v.stop(); continue }
                    // An invisible ancestor hides its whole subtree. Never read action/control labels.
                    if (v.visibility != View.VISIBLE || v is android.widget.Button || depth > 0 && (v.isClickable || v.isLongClickable)) continue
                    if (v is TextView && !v.isClickable && !v.isLongClickable && !v.text.isNullOrBlank() && rows.size < 6) {
                        val value = TextConsolidation.clean(v.text.take(256).toString())
                        if (value.isNotBlank() && chars + value.length <= 1024 && seen.add(value)) {
                            chars += value.length
                            rows.add(Bundle().apply { putString("origin", origin.name); putString("text", value) })
                        }
                    }
                    if (v is ViewGroup && depth < 8) repeat(minOf(v.childCount, (96 - nodes - queue.size).coerceAtLeast(0))) {
                        queue.addLast(v.getChildAt(it) to depth + 1)
                    }
                }
            } catch (_: RuntimeException) { failures++ }
        }
        val compact = data.getParcelable<RemoteViews>("compact")
        val expanded = data.getParcelable<RemoteViews>("expanded")
        scan(compact, TextOrigin.RV_COMPACT); scan(expanded, TextOrigin.RV_EXPANDED)
        // At most two direct variants. Rebuild only when neither yields useful text.
        if (rows.isEmpty() && data.getBoolean("decorated") && (compact != null || expanded != null) && SystemClock.elapsedRealtime() - started < 900) try {
            val seed = Notification.Builder(context, "ei-public-view-only").setSmallIcon(android.R.drawable.ic_dialog_info).build()
            seed.extras.putString(Notification.EXTRA_TEMPLATE, Notification.DecoratedCustomViewStyle::class.java.name)
            seed.contentView = compact; seed.bigContentView = expanded
            val recovered = Notification.Builder.recoverBuilder(context, seed)
            scan(recovered.createContentView(), TextOrigin.BUILDER_COMPACT)
            scan(recovered.createBigContentView(), TextOrigin.BUILDER_EXPANDED)
        } catch (_: RuntimeException) { failures++ }
        return Bundle().apply {
            putString("status", if (rows.isNotEmpty()) "COMPLETE" else if (failures > 0) "PUBLIC_API_FAILED" else "NO_TEXT")
            putParcelableArrayList("rows", rows); putLong("wall", SystemClock.elapsedRealtime() - started)
            putLong("cpu", SystemClock.currentThreadTimeMillis() - cpu); putInt("nodes", nodes)
        }
    }
}
