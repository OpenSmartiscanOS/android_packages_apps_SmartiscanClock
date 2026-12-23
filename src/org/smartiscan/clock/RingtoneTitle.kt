/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns

/**
 * Display title for a ringtone uri shared by AddAlarmActivity and RingtoneSettingsActivity.
 * Document provider uris (ACTION_OPEN_DOCUMENT results) carry no media title column, so
 * RingtoneManager falls back to the raw document id (e.g. "msf:52"); query the provider's
 * display name instead. Media store uris resolve through RingtoneManager as before.
 */
object RingtoneTitle {
    fun resolve(context: Context, uriStr: String, fallback: String): String {
        val uri = try {
            Uri.parse(uriStr)
        } catch (_: Exception) {
            return fallback
        }
        if (uri.authority?.endsWith(".documents") == true) {
            displayName(context, uri)?.let { return it }
        }
        return try {
            RingtoneManager.getRingtone(context, uri)?.getTitle(context)?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        } ?: displayName(context, uri) ?: fallback
    }

    private fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    } catch (_: Exception) {
        null
    }
}
