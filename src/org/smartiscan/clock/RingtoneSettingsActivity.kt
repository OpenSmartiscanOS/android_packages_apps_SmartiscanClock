/*
 * Copyright (C) 2026 The Smartiscan Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.smartiscan.clock

import android.app.Activity
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import org.smartiscan.clock.ui.ClockHeaderBar
import org.smartiscan.ui.Design
import org.smartiscan.ui.PageBackground
import org.smartiscan.ui.widget.ListItem
import org.smartiscan.ui.widget.ListItemCheck
import org.smartiscan.ui.widget.ListItemText

/**
 * Alarm ringtone picker (ClockSmartisan-05):
 * - Silent ("None")
 * - System default alarm ringtone (includes theme alarm sound)
 * - Choose local audio file via ACTION_OPEN_DOCUMENT
 * - Detected MediaStore audio playlists (random track playback; hidden when none exist)
 * - System alarm ringtones list with live preview playback
 */
class RingtoneSettingsActivity : Activity() {
    private data class ToneItem(val title: String, val summary: String?, val uriValue: String?, val isDefault: Boolean = false)

    private var selectedUri: String? = null
    private var selectedIsDefault: Boolean = true
    private var previewPlayer: MediaPlayer? = null
    private val checkRows = ArrayList<Pair<ToneItem, ListItemCheck>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val hasExtra = intent.hasExtra(EXTRA_CURRENT_URI)
        selectedUri = intent.getStringExtra(EXTRA_CURRENT_URI)
        selectedIsDefault = !hasExtra || selectedUri == null

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = PageBackground.create(this@RingtoneSettingsActivity)
            fitsSystemWindows = true
        }

        val header = ClockHeaderBar(this).apply {
            setTitle(R.string.alarm_ringtone)
            setIconButton(leftBtn, "app.clock.ic.back", "←", 0xFF666666.toInt())
            leftBtn.setOnClickListener { finishWithResult() }
        }
        root.addView(header)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, Design.px(this@RingtoneSettingsActivity, 30f), 0, Design.px(this@RingtoneSettingsActivity, 60f))
        }

        // Section 1: Pick local audio file
        val pickAudio = ListItemText(this).apply {
            groupPosition = ListItem.GroupPosition.SINGLE
            setTitle(R.string.ringtone_pick_audio)
            setArrowVisible(true)
            setOnClickListener {
                stopPreview()
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "audio/*"
                }
                startActivityForResult(i, REQ_PICK_AUDIO)
            }
        }
        content.addView(pickAudio)

        // Section 2: Audio playlists (if any exist on device; hidden otherwise per user decision 4A)
        val playlists = loadPlaylists()
        if (playlists.isNotEmpty()) {
            content.addView(makeSectionTitle(getString(R.string.ringtone_playlist_section)))
            addCheckGroup(content, playlists)
        }

        // Section 3: Silent + Default + System Alarm Ringtones
        val ringtones = ArrayList<ToneItem>()
        ringtones.add(ToneItem(getString(R.string.ringtone_silent), null, "", isDefault = false))
        ringtones.add(ToneItem(getString(R.string.ringtone_default), null, null, isDefault = true))
        // Context constructor, not the Activity one: the Activity variant queries through
        // managedQuery(), and closing that cursor here makes performRestart() crash with a
        // StaleDataException when this activity restarts after the document picker.
        val rm = RingtoneManager(applicationContext).apply { setType(RingtoneManager.TYPE_ALARM) }
        try {
            rm.cursor?.use { c ->
                while (c.moveToNext()) {
                    val title = c.getString(RingtoneManager.TITLE_COLUMN_INDEX) ?: continue
                    val uri = rm.getRingtoneUri(c.position)?.toString() ?: continue
                    ringtones.add(ToneItem(title, null, uri, isDefault = false))
                }
            }
        } catch (_: Exception) {
        }
        // If current selection is a custom audio URI not in the system list, surface it at top
        if (!selectedIsDefault && !selectedUri.isNullOrEmpty() && !selectedUri!!.startsWith("playlist:") &&
            ringtones.none { it.uriValue == selectedUri }
        ) {
            val customTitle = RingtoneTitle.resolve(this, selectedUri!!, getString(R.string.ringtone_custom))
            ringtones.add(2, ToneItem(customTitle, null, selectedUri, isDefault = false))
        }

        val groupContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = Design.px(this@RingtoneSettingsActivity, 30f) }
        }
        addCheckGroup(groupContainer, ringtones)
        content.addView(groupContainer)

        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)
        refreshCheckedStates()

        // targetSdk 36 routes both gesture and key back through OnBackInvokedDispatcher;
        // the deprecated onBackPressed override is never invoked, which would lose the result.
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            finishWithResult()
        }
    }

    override fun onPause() {
        stopPreview()
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_AUDIO && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
            selectedUri = uri.toString()
            selectedIsDefault = false
            finishWithResult()
        }
    }

    private fun makeSectionTitle(text: String): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_PX, Design.textPx(this@RingtoneSettingsActivity, 32f))
        setTextColor(0x66000000)
        setPadding(
            Design.px(this@RingtoneSettingsActivity, 54f),
            Design.px(this@RingtoneSettingsActivity, 32f),
            Design.px(this@RingtoneSettingsActivity, 42f),
            Design.px(this@RingtoneSettingsActivity, 14f),
        )
    }

    private fun addCheckGroup(parent: LinearLayout, items: List<ToneItem>) {
        items.forEachIndexed { idx, item ->
            val pos = when {
                items.size == 1 -> ListItem.GroupPosition.SINGLE
                idx == 0 -> ListItem.GroupPosition.TOP
                idx == items.lastIndex -> ListItem.GroupPosition.BOTTOM
                else -> ListItem.GroupPosition.MIDDLE
            }
            val row = ListItemCheck(this).apply {
                groupPosition = pos
                setTitle(item.title)
                if (!item.summary.isNullOrBlank()) setSummary(item.summary)
                setOnClickListener {
                    selectedUri = item.uriValue
                    selectedIsDefault = item.isDefault
                    refreshCheckedStates()
                    previewTone(item)
                }
            }
            parent.addView(row)
            checkRows.add(item to row)
        }
    }

    private fun refreshCheckedStates() {
        for ((item, row) in checkRows) {
            row.isChecked = if (selectedIsDefault) item.isDefault else (!item.isDefault && item.uriValue == selectedUri)
        }
    }

    private fun previewTone(item: ToneItem) {
        stopPreview()
        if (item.uriValue == "") return
        val uri = when {
            item.isDefault -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            item.uriValue != null && item.uriValue.startsWith("playlist:") -> null
            item.uriValue != null -> Uri.parse(item.uriValue)
            else -> null
        } ?: return
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            previewPlayer = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(this@RingtoneSettingsActivity, uri)
                prepare()
                start()
            }
        } catch (_: Exception) {
        }
    }

    private fun stopPreview() {
        try {
            previewPlayer?.stop()
            previewPlayer?.release()
        } catch (_: Exception) {
        }
        previewPlayer = null
    }

    @Suppress("DEPRECATION")
    private fun loadPlaylists(): List<ToneItem> {
        val out = ArrayList<ToneItem>()
        try {
            contentResolver.query(
                MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Playlists._ID, MediaStore.Audio.Playlists.NAME),
                null,
                null,
                MediaStore.Audio.Playlists.DEFAULT_SORT_ORDER,
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val name = c.getString(1) ?: continue
                    val count = queryPlaylistSize(id)
                    if (count > 0) {
                        out.add(
                            ToneItem(
                                title = name,
                                summary = getString(R.string.ringtone_playlist_summary, count),
                                uriValue = "playlist:$id",
                                isDefault = false,
                            ),
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    @Suppress("DEPRECATION")
    private fun queryPlaylistSize(playlistId: Long): Int {
        return try {
            val uri = MediaStore.Audio.Playlists.Members.getContentUri("external", playlistId)
            contentResolver.query(uri, arrayOf(MediaStore.Audio.Playlists.Members._ID), null, null, null)?.use { it.count } ?: 0
        } catch (_: Exception) {
            0
        }
    }

    private fun finishWithResult() {
        stopPreview()
        setResult(
            RESULT_OK,
            Intent().apply {
                putExtra(EXTRA_IS_DEFAULT, selectedIsDefault)
                putExtra(EXTRA_RESULT_URI, selectedUri)
            },
        )
        finish()
    }

    companion object {
        const val EXTRA_CURRENT_URI = "current_uri"
        const val EXTRA_RESULT_URI = "result_uri"
        const val EXTRA_IS_DEFAULT = "is_default"
        private const val REQ_PICK_AUDIO = 201
    }
}
