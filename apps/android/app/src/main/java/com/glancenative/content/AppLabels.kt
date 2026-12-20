// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.content

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification

/** Labels are public package metadata. Never infer the sender from notification text. */
private val labelControls = Regex("[\\p{Cc}\\p{Cf}]")
private val labelWhitespace = Regex("[\\p{Z}\\s]+")

internal fun normalizeAppLabel(value: CharSequence): String? = value.take(256).toString()
    .replace(labelWhitespace, " ").replace(labelControls, "").trim()
    .take(64).trimEnd().trimEnd { it.isHighSurrogate() }.takeIf(String::isNotBlank)

/** Local only. Keep notification ownership separate from its posting delegate and contents. */
internal data class AppLabelOwner(val user: UserHandle, val uid: Int?) {
    companion object {
        fun from(sbn: StatusBarNotification): AppLabelOwner {
            val uid = if (Build.VERSION.SDK_INT >= 29) sbn.uid.takeIf { it >= 0 } else null
            return AppLabelOwner(uid?.let(UserHandle::getUserHandleForUid) ?: sbn.user, uid)
        }
    }
}

internal fun chooseAppLabel(source: String, application: CharSequence?, launcher: () -> List<CharSequence>): String? {
    fun clean(value: CharSequence?) = value?.let(::normalizeAppLabel)?.takeUnless { it == source }
    return clean(application) ?: launcher().mapNotNull(::clean).distinct().singleOrNull()
}

@Suppress("DEPRECATION")
internal fun Context.verifiedAppLabel(source: String, owner: AppLabelOwner? = null): String? {
    val pm = packageManager
    val user = owner?.user ?: Process.myUserHandle()
    val ownProfile = user == Process.myUserHandle()
    val launcher = if (ownProfile) null else getSystemService(LauncherApps::class.java)
    fun matches(info: ApplicationInfo) = info.packageName == source && (owner?.uid == null || info.uid == owner.uid)
    val application = labelQuery {
        val info = if (ownProfile) pm.getApplicationInfo(source, 0) else launcher?.getApplicationInfo(source, 0, user)
        info?.takeIf(::matches)?.let(pm::getApplicationLabel)
    }
    return chooseAppLabel(source, application) {
        labelQuery {
            if (ownProfile) {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(source)
                pm.queryIntentActivities(intent, 0).filter { matches(it.activityInfo.applicationInfo) }.map { it.loadLabel(pm) }
            } else launcher?.getActivityList(source, user).orEmpty().filter { matches(it.applicationInfo) }.map { it.label }
        }.orEmpty()
    }
}

private inline fun <T> labelQuery(query: () -> T): T? = try { query() }
catch (_: PackageManager.NameNotFoundException) { null }
catch (_: RuntimeException) { null }
