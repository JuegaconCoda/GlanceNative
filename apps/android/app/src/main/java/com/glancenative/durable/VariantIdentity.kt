// SPDX-License-Identifier: GPL-3.0-only
package com.glancenative.durable

/**
 * The only applicationId that selects the Official (EIO) pairing family. External contract: changing it makes every
 * saved Official pairing unreadable ("Pairing belongs to another environment"). Phase 19B moved Official from
 * com.even.intelligence to com.glancenative as a new install that pairs from scratch, so no saved pairing is lost. It is unrelated to
 * the cryptographic domain string used by DurablePair and must not be derived from Gradle, BuildConfig, AppHooks or
 * any visual/diagnostic indicator.
 */
internal const val OFFICIAL_APPLICATION_ID = "com.glancenative"

/** Pure classification of a real package name. Any other package is not official. */
internal fun isOfficial(packageName: String): Boolean = packageName == OFFICIAL_APPLICATION_ID
